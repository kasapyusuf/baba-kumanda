package io.github.babakumanda;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Synthetic local sessions. HTTP, DNS, rendering and the phone listener use no live sockets. */
public final class NativeTest {
    private static final String DEVICE = "10.42.1.11";
    private static int checks;

    private static void expect(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }

    private interface Job { void run() throws Exception; }
    private static void rejects(Job job, String message) throws Exception {
        try { job.run(); }
        catch (IOException | IllegalArgumentException | UnsupportedOperationException e) {
            checks++;
            return;
        }
        throw new AssertionError(message);
    }

    private static final class Fake implements Television.Transport {
        final List<String> paths = new ArrayList<>();
        final List<String> posted = new ArrayList<>();
        String version = "{\"softwareversion\":\"demo:TV_2.5\"}";
        String volume = "{\"current\":3,\"min\":0,\"max\":20,\"muted\":false}";
        String youtube = "<service xmlns=\"urn:dial-multiscreen-org:schemas:dial\">"
                + "<name>YouTube</name><state>running</state></service>";
        boolean privateAnswer;
        int status = 200;
        String encoding;
        long length = -1;
        boolean selected = true;
        int lookups;

        Television tv() { return new Television(DEVICE, this, () -> selected); }

        @Override public InetAddress[] resolve(String host) throws IOException {
            expect("example.org.".equals(host), "Only validated hosts may reach DNS");
            lookups++;
            InetAddress global = InetAddress.getByAddress(new byte[]{1, 1, 1, 1});
            if (privateAnswer) return new InetAddress[]{
                    global, InetAddress.getByAddress(new byte[]{10, 30, 40, 50})};
            return new InetAddress[]{global};
        }

        @Override public HttpURLConnection open(URL u) {
            expect(DEVICE.equals(u.getHost()) && "http".equals(u.getProtocol()), "Target confined to TV");
            expect(u.getPort() == 1925 || u.getPort() == 56789 || u.getPort() == 2870, "Fixed ports");
            return new HttpURLConnection(u) {
                final ByteArrayOutputStream out = new ByteArrayOutputStream();
                @Override public void disconnect() {}
                @Override public boolean usingProxy() { return false; }
                @Override public void connect() {}
                @Override public OutputStream getOutputStream() { return out; }
                @Override public int getResponseCode() {
                    expect(!getInstanceFollowRedirects() && getConnectTimeout() > 0
                            && getReadTimeout() > 0, "Redirect and timeout policy");
                    expect(!getUseCaches() && "no-store".equals(getRequestProperty("Cache-Control"))
                            && "identity".equals(getRequestProperty("Accept-Encoding")), "Uncached, bounded transport");
                    paths.add(method + " " + url.getPath());
                    if ("POST".equals(method)) posted.add(new String(out.toByteArray(), StandardCharsets.UTF_8));
                    return status;
                }
                @Override public String getContentEncoding() { return encoding; }
                @Override public long getContentLengthLong() { return length; }
                @Override public InputStream getInputStream() {
                    String value;
                    switch (url.getPath()) {
                        case "/1/system/softwareversion": value = version; break;
                        case "/1/audio/volume": value = volume; break;
                        case "/1/channellists/7": value = "[\"7_20\"]"; break;
                        case "/apps/YouTube": value = youtube; break;
                        case "/control/AVTransport":
                            String op = getRequestProperty("SOAPACTION").contains("#Play")
                                    ? "Play" : "SetAVTransportURI";
                            value = "<Envelope xmlns=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                                    + "<Body><" + op + "Response xmlns=\"urn:schemas-upnp-org:service:AVTransport:3\"/>"
                                    + "</Body></Envelope>";
                            break;
                        default: throw new AssertionError("Unexpected GET");
                    }
                    return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
                }
            };
        }
    }

    private static JSONObject op(String action) throws Exception {
        return new JSONObject().put("action", action);
    }

    private static void compatibleDevice() throws Exception {
        Fake fake = new Fake();
        Television tv = fake.tv();
        JSONObject up = op("key").put("key", "VolumeUp");
        expect(!tv.action(up).getBoolean("ok") && fake.paths.isEmpty(), "No unverified command");
        expect("demo:TV_2.5".equals(tv.verify()), "Compatible software without a firmware lock");
        int reads = fake.paths.size();
        for (String path : new String[]{"system", "../", "channellists/10000", "channellists/-1",
                "channellists/a", "channellists/0?more", "/1/channels", "channels/current#x"}) {
            JSONObject result = tv.action(op("read").put("path", path));
            expect(!result.getBoolean("ok") && "unsupported".equals(result.getString("code")),
                    "Rejected path");
        }
        expect(!tv.action(op("key").put("key", "Unknown")).getBoolean("ok"), "Unknown key");
        expect(fake.paths.size() == reads, "No outbound HTTP for rejected actions");
        expect(tv.action(op("read").put("path", "channellists/7")).getJSONArray("data").length() == 1,
                "Dynamic favourite list ID");
        expect(tv.action(up).getBoolean("ok"), "Volume up");
        expect(new JSONObject(fake.posted.get(0)).getInt("current") == 4, "One increment");
        fake.volume = "{\"current\":20,\"min\":0,\"max\":20,\"muted\":true}";
        expect(tv.action(up).getBoolean("ok") && fake.posted.size() == 1, "Upper volume bound");
        expect(tv.action(op("key").put("key", "Info")).getBoolean("ok"), "Allowed key");
        expect("Info".equals(new JSONObject(fake.posted.get(1)).getString("key")), "Exact key");
        expect("running".equals(tv.action(op("youtube")).getString("state")), "YouTube state");
        String dial = fake.youtube;
        fake.youtube = "<!DOCTYPE service>" + dial;
        int writes = fake.posted.size();
        expect(!tv.action(op("youtube")).getBoolean("ok") && fake.posted.size() == writes, "Reject DTD");
        fake.youtube = "<!ENTITY label 'demo'>" + dial;
        expect(!tv.action(op("youtube")).getBoolean("ok") && fake.posted.size() == writes, "Reject entity");
        fake.youtube = dial;
        fake.length = 32769;
        expect(!tv.action(op("youtube")).getBoolean("ok") && fake.posted.size() == writes, "DIAL size bound");
        fake.selected = false;
        expect(!tv.action(up).getBoolean("ok") && fake.posted.size() == writes, "Revoked selection");
    }

    private static void rejectIncompatible() throws Exception {
        Fake fake = new Fake();
        rejects(() -> new Television("example.org", fake, () -> true), "No DNS target for control");
        rejects(() -> new Television("127.0.0.1", fake, () -> true), "No loopback control");
        fake.status = 302;
        rejects(() -> fake.tv().verify(), "No redirected control endpoint");
        fake.status = 200;
        fake.encoding = "gzip";
        rejects(() -> fake.tv().verify(), "No unexpected content encodings");
        fake.encoding = "identity";
        fake.length = 1048577;
        rejects(() -> fake.tv().verify(), "Reject oversized body before reading it");
        fake.length = -1;
        String ok = fake.version;
        for (String s : new String[]{"{}", "[]", ok + "x", "{\"softwareversion\":\"demo\"}",
                "{\"softwareversion\":\"" + new String(new char[128]).replace('\0', 'a') + "1\"}", "{\"softwareversion\":\" \"}",
                "[[[[[[[[[[[[[[]]]]]]]]]]]]]]"}) {
            fake.version = s;
            rejects(() -> fake.tv().verify(), "Malformed or unrecognized device");
        }
        fake.version = ok;
        fake.volume = "{\"current\":90,\"min\":0,\"max\":20,\"muted\":false}";
        rejects(() -> fake.tv().verify(), "Incompatible volume schema");
        expect(fake.posted.isEmpty(), "Compatibility reads are read-only");
    }

    private static void sharing() throws Exception {
        Fake fake = new Fake();
        Television tv = fake.tv();
        tv.verify();
        String host = "https://example.org";
        for (String value : new String[]{"https://127.0.0.1/", "file:///tmp/x", "https://user@example.org",
                "javascript:alert(1)", "https://[::1]/", "https://test.local/", "https://example.org:81/",
                host + "/a b", host + "/\\", "https://ex%61mple.org/", "https://localhost/"})
            rejects(() -> tv.publicUrl(value, "web"), "Invalid URL must fail");
        rejects(() -> tv.publicUrl(host + "/movie.jpg", "video"), "Wrong media type");
        for (String fields : new String[]{"?api_key=demo", "?API-Key=demo", "?%61ccess_token=demo",
                "#id_token=demo", "#/login?password=demo", "?state=demo&code=demo",
                "?X-Amz-Signature=demo", "?session_id=demo"}) {
            rejects(() -> tv.publicUrl(host + fields, "web"), "Private URL blocked");
            JSONObject denied = tv.action(op("media").put("kind", "image")
                    .put("url", host + "/photo.jpg" + fields));
            expect(!denied.getBoolean("ok") && "url".equals(denied.getString("code")),
                    "Private media URL blocked");
        }
        expect(fake.posted.isEmpty(), "No transfers for rejected URLs");
        expect(fake.lookups == 0, "No hostname queries for invalid input");
        fake.privateAnswer = true;
        rejects(() -> tv.publicUrl(host, "web"), "Mixed private and public DNS answers");
        fake.privateAnswer = false;
        expect(host.equals(tv.publicUrl(host + ":443", "web")), "Normalize default port");
        String publicLink = host + "/watch?v=demo&lang=tr#t=90";
        expect(publicLink.equals(tv.publicUrl(publicLink, "web")), "Preserve public links");
        JSONObject result = tv.action(op("media").put("kind", "image")
                .put("url", host + "/photo.jpg?x=1&y=2"));
        expect(result.getBoolean("ok") && fake.posted.size() == 2, "AVTransport set URI and play");
        expect(fake.posted.get(0).contains("x=1&amp;y=2"), "Escape URL inside XML");
    }

    private static String exchange(LinkServer receiver, String request) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        receiver.respond(new ByteArrayInputStream((request + "\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII)), out);
        return out.toString("UTF-8");
    }

    private static void receiver() throws Exception {
        String home = "GET / HTTP/1.1\r\nHost: 10.42.1.10:8787";
        String poll = home.replace("GET / ", "GET /poll ");
        try (LinkServer r = new LinkServer("10.42.1.10", DEVICE, 8787, "__LANG__:__TICKET__",
                "zh-Hans", () -> true)) {
            String response = exchange(r, home);
            expect(response.contains("no-store") && response.contains("zh:"), "No-cache localized receiver");
            String ticket = response.substring(response.lastIndexOf("zh:") + 3);
            expect(ticket.length() == 36, "Session-specific ticket");
            String request = poll + "\r\nX-Remote-Ticket: " + ticket;
            expect(exchange(r, poll).contains("403 Forbidden"), "Missing ticket");
            expect(exchange(r, request).contains("204 No Content"), "Valid empty poll");
            expect(exchange(r, request + "\r\nOrigin: https://example.org").contains("403 Forbidden"),
                    "Cross-origin request");
            expect(exchange(r, home.replace("10.42.1.10", "example.org")).contains("403 Forbidden"),
                    "Strict Host");
            expect(exchange(r, home.replace("GET", "POST")).contains("405 Method"), "No writes");
            expect(exchange(r, home.replace("GET / ", "GET /other ")).contains("404 Not"), "No other pages");
            expect(exchange(r, home + "\r\nTransfer-Encoding: chunked").contains("400 Bad"), "No bodies");
        }
    }

    private static void bundledPage() throws Exception {
        byte[] page = java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get("app/src/main/assets/Kumanda.html"));
        String policy = PagePolicy.forAsset(page);
        String source = new String(page, StandardCharsets.UTF_8).split("<script>")[1].split("</script>")[0];
        String digest = java.util.Base64.getEncoder().encodeToString(
                java.security.MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));
        expect(policy.contains("script-src 'sha256-" + digest + "';"), "Allow packaged script only");
        expect(!policy.contains("script-src 'unsafe-inline'") && policy.contains("default-src 'none'"),
                "Strict remote policy");
        String test = "<script>one()</script>";
        rejects(() -> PagePolicy.forAsset(new byte[0]), "Reject missing script");
        rejects(() -> PagePolicy.forAsset((test + test).getBytes(StandardCharsets.UTF_8)),
                "Reject another script");
    }

    public static void main(String[] args) throws Exception {
        bundledPage();
        compatibleDevice();
        rejectIncompatible();
        sharing();
        receiver();
        System.out.println("Native protocol and receiver checks passed: " + checks);
    }
}
