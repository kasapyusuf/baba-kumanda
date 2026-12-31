package io.github.babakumanda;

import java.util.function.BooleanSupplier;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One TV, one pending link. No filesystem routes, outbound connections or remote writes. */
final class LinkServer implements Closeable {
    private static final long TTL = TimeUnit.SECONDS.toNanos(120);
    private static final int TIMEOUT_MS = 2500;
    private static final byte[] EMPTY = new byte[0];
    private final String host, tv, authority;
    private final int port;
    private final byte[] html;
    private final String ticket = UUID.randomUUID().toString();
    private final BooleanSupplier allowed;
    private ScheduledFuture<?> expiry;
    private long deadline;
    private ServerSocket listener;
    private Socket active;
    private ScheduledThreadPoolExecutor timer;
    private boolean closed;
    private String id;
    private long created;
    private byte[] pending;

    LinkServer(String host, String tv, int port, String template, String language,
               BooleanSupplier allowed) {
        if (port < 1 || port > 65535 || template == null || !template.contains("__TICKET__")
                || !Discovery.isPrivate(host) || !Discovery.isPrivate(tv) || tv.equals(host))
            throw new IllegalArgumentException("Invalid listener or page");
        this.host = host;
        this.tv = tv;
        this.port = port;
        this.authority = host + ":" + port;
        this.allowed = allowed;
        String lang = "tr".equals(language) ? "tr" : "zh".equals(language) || "zh-Hans".equals(language)
                ? "zh" : "en";
        html = template.replace("__TICKET__", ticket).replace("__LANG__", lang)
                .getBytes(StandardCharsets.UTF_8);
    }

    // The activity supplies numeric IPv4 addresses. Never fall back to DNS or a wildcard bind.
    private static InetAddress numeric(String address) throws IOException {
        String[] parts = address == null ? new String[0] : address.split("[.]", -1);
        if (parts.length != 4) throw new IOException("IPv4 required");
        byte[] bytes = new byte[4];
        for (int i = 0; i < 4; i++) {
            if (!parts[i].matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(parts[i]) > 255)
                throw new IOException("Invalid IPv4");
            bytes[i] = (byte) Integer.parseInt(parts[i]);
        }
        if (bytes[0] == 0 || (bytes[0] & 255) >= 224) throw new IOException("Unicast IPv4 required");
        return InetAddress.getByAddress(bytes);
    }

    public synchronized void start() throws IOException {
        if (closed) throw new IOException("Server closed");
        if (listener != null) return;
        InetAddress local = numeric(host), peer = numeric(tv);
        final ServerSocket server = new ServerSocket();
        try {
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(local, port), 4);
            timer = new ScheduledThreadPoolExecutor(1, r -> {
                Thread t = new Thread(r, "Remote-timeout");
                t.setDaemon(true);
                return t;
            });
            timer.setRemoveOnCancelPolicy(true);
            listener = server;
            extend();
            Thread t = new Thread(() -> serve(server, peer), "Remote-receiver");
            t.setDaemon(true);
            t.start();
        } catch (IOException | RuntimeException e) {
            quiet(server);
            if (timer != null) timer.shutdownNow();
            listener = null;
            throw e;
        }
    }

    // Never extend the listener lifetime on a request from a network peer.
    private synchronized void extend() {
        if (expiry != null) expiry.cancel(false);
        deadline = System.nanoTime() + TTL;
        expiry = timer.schedule(() -> {
            synchronized (this) {
                if (System.nanoTime() - deadline >= 0) close();
            }
        }, TTL, TimeUnit.NANOSECONDS);
    }

    synchronized boolean isListening() {
        return !closed && listener != null && !listener.isClosed();
    }

    public synchronized String enqueue(String url, String hostName) {
        if (!isListening()) throw new IllegalStateException("Server closed");
        if (url == null || url.isEmpty() || url.length() > 8192 ||
                hostName == null || hostName.isEmpty() || hostName.length() > 260)
            throw new IllegalArgumentException("Invalid link size");
        id = UUID.randomUUID().toString();
        created = System.nanoTime();
        extend();
        pending = ("{\"id\":\"" + id + "\",\"host\":" + quote(hostName)
                + ",\"url\":" + quote(url) + "}").getBytes(StandardCharsets.UTF_8);
        return id;
    }

    private static String quote(String s) {
        final String hex = "0123456789abcdef";
        StringBuilder b = new StringBuilder().append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 32 || c > 126) {
                b.append("\\u");
                for (int j = 12; j >= 0; j -= 4) b.append(hex.charAt((c >> j) & 15));
            } else b.append(c);
        }
        return b.append('"').toString();
    }

    private synchronized byte[] current() {
        // Expire only unsent links. A successful delivery can be polled just
        // after the deadline. Keep only its receipt ID until replacement or close.
        if (pending != null && System.nanoTime() - created >= TTL) {
            id = null;
            pending = null;
        }
        return pending;
    }

    public synchronized String status(String key) {
        current();
        if (id == null || !id.equals(key)) return "expired";
        return pending == null ? "delivered" : "waiting";
    }

    private void serve(ServerSocket server, InetAddress peer) {
        try {
            while (!server.isClosed()) {
                final Socket socket = server.accept();
                try (Socket s = socket) {
                    if (!peer.equals(s.getInetAddress()) || !allowed.getAsBoolean()) continue;
                    ScheduledFuture<?> deadline;
                    synchronized (this) {
                        if (closed) return;
                        active = s;
                        // Bound the entire exchange, including a client that stops reading.
                        deadline = timer.schedule(() -> quiet(socket), TIMEOUT_MS, TimeUnit.MILLISECONDS);
                    }
                    try {
                        s.setSoTimeout(TIMEOUT_MS);
                        handle(s);
                    } finally {
                        deadline.cancel(false);
                        synchronized (this) { active = null; }
                    }
                } catch (IOException ignored) {
                    // A timeout or disconnect must not consume a waiting message.
                }
            }
        } catch (IOException ignored) {
            // Closing the listener unblocks accept().
        } finally {
            close();
        }
    }

    private void handle(Socket s) throws IOException {
        InputStream in = new BufferedInputStream(s.getInputStream());
        OutputStream out = s.getOutputStream();
        respond(in, out);
    }

    // A stream-level entry point makes the parser testable without a socket.
    void respond(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        int count = 0;
        for (;;) {
            if (count == buf.length) {
                reply(out, "431 Request Header Fields Too Large", null, EMPTY);
                return;
            }
            int b = in.read();
            if (b < 0) return;
            if ((b < 32 && b != 13 && b != 10 && b != 9) || b > 126) {
                reply(out, "400 Bad Request", null, EMPTY);
                return;
            }
            buf[count++] = (byte)b;
            if (count >= 4 && b == 10 && buf[count-2] == 13 && buf[count-3] == 10 && buf[count-4] == 13) break;
        }
        String[] lines = new String(buf, 0, count - 4, StandardCharsets.US_ASCII).split("\r\n", -1);
        String[] request = lines[0].split(" ", -1);
        if (request.length != 3 || !("HTTP/1.1".equals(request[2]) || "HTTP/1.0".equals(request[2]))) {
            reply(out, "400 Bad Request", null, EMPTY);
            return;
        }
        if (!"GET".equals(request[0])) {
            reply(out, "405 Method Not Allowed", null, EMPTY);
            return;
        }
        boolean hostSeen = false, ticketSeen = false;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            int colon = line.indexOf(':');
            if (colon < 1 || line.indexOf('\r') >= 0 || line.indexOf('\n') >= 0
                    || !line.substring(0, colon).matches("[A-Za-z0-9_-]+")) {
                reply(out, "400 Bad Request", null, EMPTY);
                return;
            }
            String name = line.substring(0, colon), value = line.substring(colon+1).trim();
            if (name.equalsIgnoreCase("Host")) {
                if (hostSeen || !authority.equals(value)) {
                    reply(out, "403 Forbidden", null, EMPTY);
                    return;
                }
                hostSeen = true;
            }
            if (name.equalsIgnoreCase("X-Remote-Ticket")) {
                if (ticketSeen || !ticket.equals(value)) {
                    reply(out, "403 Forbidden", null, EMPTY);
                    return;
                }
                ticketSeen = true;
            }
            if (name.equalsIgnoreCase("Origin") && !("http://" + authority).equals(value)) {
                reply(out, "403 Forbidden", null, EMPTY);
                return;
            }
            if (name.equalsIgnoreCase("Transfer-Encoding") ||
                    (name.equalsIgnoreCase("Content-Length") && !value.equals("0"))) {
                reply(out, "400 Bad Request", null, EMPTY);
                return;
            }
        }
        if (!hostSeen || !allowed.getAsBoolean()) {
            reply(out, "403 Forbidden", null, EMPTY);
        } else if ("/".equals(request[1])) {
            reply(out, "200 OK", "text/html", html);
        } else if ("/poll".equals(request[1])) {
            if (!ticketSeen) {
                reply(out, "403 Forbidden", null, EMPTY);
                return;
            }
            byte[] body = current();
            if (body == null) {
                reply(out, "204 No Content", null, EMPTY);
            } else {
                reply(out, "200 OK", "application/json", body);
                // A new enqueue may have arrived during the write. Keep that newer link.
                synchronized (this) { if (pending == body) pending = null; }
            }
        } else {
            reply(out, "404 Not Found", null, EMPTY);
        }
    }

    private static void reply(OutputStream out, String status, String type, byte[] body) throws IOException {
        String h = "HTTP/1.1 " + status + "\r\nConnection: close\r\n"
                + "Cache-Control: no-store, no-cache, must-revalidate\r\nPragma: no-cache\r\n"
                + "X-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\n"
                + "Referrer-Policy: no-referrer\r\n"
                + "Content-Security-Policy: default-src 'none'; connect-src 'self'; "
                + "style-src 'unsafe-inline'; script-src 'unsafe-inline'; frame-ancestors 'none'; "
                + "base-uri 'none'; form-action 'none'\r\n"
                + (status.startsWith("405") ? "Allow: GET\r\n" : "")
                + (type == null ? "" : "Content-Type: " + type + "; charset=utf-8\r\n")
                + (status.startsWith("204") ? "" : "Content-Length: " + body.length + "\r\n")
                + "\r\n";
        out.write(h.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static void quiet(Closeable c) {
        if (c != null) try { c.close(); } catch (IOException ignored) {}
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        // Retain only the receipt ID of a completed transfer.
        if (pending != null) id = null;
        pending = null;
        quiet(listener);
        quiet(active);
        if (timer != null) timer.shutdownNow();
    }
}
