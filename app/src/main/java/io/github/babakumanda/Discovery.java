package io.github.babakumanda;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;

/** User-initiated discovery. A result is a candidate, never an authenticated TV. */
final class Discovery {
    private Discovery() {}

    private static final String DIAL = "urn:dial-multiscreen-org:service:dial:1";
    private static final String RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:";
    private static final int MAX_RESULTS = 8;
    private static final int MAX_PACKET = 4096;

    // Parse canonical dotted decimal without DNS. Zero is outside all allowed ranges.
    private static int address(String text) {
        if (text == null || text.length() < 7 || text.length() > 15) return 0;
        String[] octets = text.split("\\.", -1);
        if (octets.length != 4) return 0;
        int result = 0;
        for (String octet : octets) {
            if (octet.isEmpty() || octet.length() > 3 ||
                    (octet.length() > 1 && octet.charAt(0) == '0')) return 0;
            int value = 0;
            for (int i = 0; i < octet.length(); ++i) {
                int digit = octet.charAt(i) - '0';
                if (digit < 0 || digit > 9) return 0;
                value = value * 10 + digit;
            }
            if (value > 255) return 0;
            result = (result << 8) | value;
        }
        return result;
    }

    private static int minimumPrefix(int ip) {
        if ((ip & 0xff000000) == 0x0a000000) return 8;
        if ((ip & 0xfff00000) == 0xac100000) return 12;
        if ((ip & 0xffff0000) == 0xc0a80000) return 16;
        return 33;
    }

    static boolean isPrivate(String ip) {
        return minimumPrefix(address(ip)) <= 32;
    }

    private static boolean usable(int ip, int prefix) {
        if (prefix < minimumPrefix(ip) || prefix > 30) return false;
        int hostMask = -1 >>> prefix;
        int host = ip & hostMask;
        return host != 0 && host != hostMask;
    }

    static boolean eligible(String localIp, int prefixLength, String candidateIp) {
        int local = address(localIp);
        int peer = address(candidateIp);
        return local != peer && usable(local, prefixLength) && usable(peer, prefixLength)
                && ((local ^ peer) >>> (32 - prefixLength)) == 0;
    }

    // Treat discovery replies as untrusted. Never fetch LOCATION or use it as a target.
    static boolean matches(String response, String sender) {
        if (!isPrivate(sender) || response == null || response.length() > MAX_PACKET
                || !response.endsWith("\r\n\r\n")) return false;
        String[] lines = response.substring(0, response.length() - 4).split("\r\n", -1);
        if (!"HTTP/1.1 200 OK".equalsIgnoreCase(lines[0].trim())) return false;
        String type = null, location = null;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            int colon = line.indexOf(':');
            if (colon <= 0 || line.charAt(0) <= ' ' || line.indexOf('\r') >= 0
                    || line.indexOf('\n') >= 0 || line.indexOf(0) >= 0) return false;
            String field = line.substring(0, colon).trim();
            if ("ST".equalsIgnoreCase(field)) {
                if (type != null) return false;
                type = line.substring(colon + 1).trim();
            } else if ("LOCATION".equalsIgnoreCase(field)) {
                if (location != null) return false;
                location = line.substring(colon + 1).trim();
            }
        }
        if (location == null || !(DIAL.equalsIgnoreCase(type)
                || (RENDERER + "1").equalsIgnoreCase(type)
                || (RENDERER + "2").equalsIgnoreCase(type)
                || (RENDERER + "3").equalsIgnoreCase(type))) return false;
        try {
            URI uri = URI.create(location);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && sender.equals(uri.getHost()) && uri.getRawUserInfo() == null
                    && uri.getPort() != 0 && uri.getPort() <= 65535;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private static Network wifi(ConnectivityManager manager, String localIp, int prefix)
            throws IOException {
        if (manager != null && usable(address(localIp), prefix)) {
            Network network = manager.getActiveNetwork();
            NetworkCapabilities caps = network == null ? null : manager.getNetworkCapabilities(network);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                LinkProperties link = manager.getLinkProperties(network);
                if (link != null) {
                    for (LinkAddress entry : link.getLinkAddresses()) {
                        if (entry.getPrefixLength() == prefix
                                && localIp.equals(entry.getAddress().getHostAddress())) return network;
                    }
                }
            }
        }
        throw new IOException("Wi-Fi unavailable or changed");
    }

    /** Call on a worker only after a user request. Replies are unicast to an ephemeral port. */
    static JSONArray find(Context context, String localIp, int prefixLength) throws IOException {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        Network network = wifi(manager, localIp, prefixLength);
        InetAddress local = InetAddress.getByName(localIp); // Validated numeric IPv4 only.
        NetworkInterface nic = NetworkInterface.getByInetAddress(local);
        if (nic == null) throw new IOException("Wi-Fi interface unavailable");
        Set<String> results = new LinkedHashSet<>();
        try (MulticastSocket socket = new MulticastSocket(null)) {
            socket.setReuseAddress(false);
            socket.bind(new InetSocketAddress(local, 0));
            network.bindSocket(socket);
            socket.setNetworkInterface(nic);
            socket.setTimeToLive(1);
            InetAddress group = InetAddress.getByName("239.255.255.250");
            for (String type : new String[]{DIAL, RENDERER + "1"}) {
                if (Thread.currentThread().isInterrupted()) return new JSONArray();
                byte[] request = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n"
                        + "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: " + type + "\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII);
                socket.send(new DatagramPacket(request, request.length, group, 1900));
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            byte[] buffer = new byte[MAX_PACKET + 1];
            while (results.size() < MAX_RESULTS) {
                if (Thread.currentThread().isInterrupted()) return new JSONArray();
                long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remaining <= 0) break;
                socket.setSoTimeout((int) Math.min(250, remaining));
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException timeout) {
                    continue;
                }
                if (packet.getLength() > MAX_PACKET || !(packet.getAddress() instanceof Inet4Address)) continue;
                String sender = packet.getAddress().getHostAddress();
                if (!eligible(localIp, prefixLength, sender) || results.contains(sender)) continue;
                String response = new String(buffer, 0, packet.getLength(), StandardCharsets.ISO_8859_1);
                if (matches(response, sender)) results.add(sender);
            }
        }
        if (!network.equals(wifi(manager, localIp, prefixLength))) throw new IOException("Wi-Fi changed");
        return new JSONArray(results);
    }
}
