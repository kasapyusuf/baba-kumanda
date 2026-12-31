package io.github.babakumanda;

/** Offline tests with synthetic addresses. No sockets, device access or DNS. */
public final class DiscoveryTest {
    private static final String LOCAL = "10.23.45.50";
    private static final String PEER = "10.23.45.60";
    private static final String DIAL = "urn:dial-multiscreen-org:service:dial:1";
    private static final String MEDIA = "urn:schemas-upnp-org:device:MediaRenderer:";
    private static final String LOCATION = "http://" + PEER + ":8008/description.xml";
    private static int checks;

    private static void expect(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        ++checks;
    }

    private static void ipv4() {
        for (String address : new String[]{
                "10.0.0.1", "10.255.255.254", "172.16.0.1", "172.31.255.254",
                "192.168.0.1", "192.168.255.254"}) {
            expect(Discovery.isPrivate(address), "RFC 1918 address " + address);
        }
        for (String address : new String[]{
                null, "", " ", "10", "10.0.1", "010.0.0.1", "10.000.0.1", "10.0.0.01",
                "10.0.0.256", "10.0.0.-1", "10.0.0.+1", "10.0.0.１", "10.0.0.1 ",
                "10.0.0.1\n", "10..0.1", "10.0.0.1.", ".10.0.0.1", "10.0.0.1:80",
                "0x0a.0.0.1", "10.0.0.1.example.org", "localhost", "::1", "::ffff:10.0.0.1",
                "0.0.0.0", "127.0.0.1", "169.254.1.2", "100.64.1.2", "172.15.255.1",
                "172.32.0.1", "192.0.2.42", "198.51.100.1", "239.255.255.250", "255.255.255.255"}) {
            expect(!Discovery.isPrivate(address), "non-private or malformed address " + address);
            expect(!Discovery.eligible(LOCAL, 24, address), "invalid peer " + address);
            expect(!Discovery.eligible(address, 24, PEER), "invalid local address " + address);
        }
        expect(Discovery.eligible(LOCAL, 24, PEER), "ordinary peer");
        expect(!Discovery.eligible(LOCAL, 24, LOCAL), "local interface");
        expect(!Discovery.eligible(LOCAL, 24, "10.23.46.50"), "sibling subnet");
        expect(!Discovery.eligible(LOCAL, 24, "10.23.45.0"), "network");
        expect(!Discovery.eligible(LOCAL, 24, "10.23.45.255"), "broadcast");
        expect(Discovery.eligible(LOCAL, 23, "10.23.44.255"), "host on /23");
        expect(Discovery.eligible(LOCAL, 23, "10.23.45.0"), "second host on /23");
        expect(Discovery.eligible(LOCAL, 30, "10.23.45.49"), "smallest allowed subnet");
        expect(!Discovery.eligible(LOCAL, 30, "10.23.45.51"), "/30 broadcast");
        expect(!Discovery.eligible(LOCAL, 30, "10.23.45.48"), "/30 network");
        expect(!Discovery.eligible("10.23.45.48", 30, LOCAL), "unusable phone IP");
        expect(Discovery.eligible("172.16.0.1", 12, "172.31.0.1"), "private /12");
        expect(!Discovery.eligible("172.16.0.1", 11, "172.31.0.1"), "/11 overlaps public");
        expect(Discovery.eligible("192.168.1.1", 16, "192.168.2.1"), "private /16");
        expect(!Discovery.eligible("192.168.1.1", 15, "192.168.2.1"), "/15 overlaps public");
        for (int prefix : new int[]{Integer.MIN_VALUE, -1, 0, 7, 31, 32, 33, Integer.MAX_VALUE}) {
            expect(!Discovery.eligible(LOCAL, prefix, PEER), "invalid prefix " + prefix);
        }
    }

    private static String reply(String type, String location) {
        return "HTTP/1.1 200 OK\r\nEXT:\r\nSt: " + type + "\r\nLOCATION: " + location + "\r\n\r\n";
    }

    private static void responses() {
        String valid = reply(DIAL, LOCATION);
        expect(Discovery.matches(valid, PEER), "standard DIAL reply");
        for (int version = 1; version <= 3; version++) {
            expect(Discovery.matches(reply(MEDIA + version, "https://" + PEER + "/dd.xml"), PEER),
                    "MediaRenderer version " + version);
        }
        for (String location : new String[]{
                "", "/dd.xml", "http://10.23.45.61/", "http://example.org/", "http://127.0.0.1/",
                "http://user@" + PEER + "/", "http://" + PEER + "@example.org/",
                "ftp://" + PEER + "/", "http://" + PEER + ":0/", "http://" + PEER + ":65536/",
                "http://" + PEER + "/bad escape", "http://" + PEER + "%2Fother"}) {
            expect(!Discovery.matches(reply(DIAL, location), PEER), "untrusted LOCATION " + location);
        }
        for (String response : new String[]{
                null, "", "\r\n\r\n", valid.trim(), valid + "unexpected body", valid.replace("200", "500"),
                reply("ssdp:all", LOCATION), reply(MEDIA + "10", LOCATION), reply(DIAL + ":1", LOCATION),
                valid.replace("EXT:", "ST: " + DIAL), valid.replace("EXT:", "Location: " + LOCATION),
                valid.replace("EXT:", "broken"), valid.replace("EXT:", " folded: bad"),
                valid.replace("EXT:", "X: \u0000"), valid.replace("St:", "Other:"),
                valid.replace("EXT:", "X: " + new String(new char[4097]).replace('\0', 'a'))}) {
            expect(!Discovery.matches(response, PEER), "malformed response");
        }
        expect(!Discovery.matches(valid, LOCAL), "sender and LOCATION must agree");
    }

    public static void main(String[] args) {
        ipv4();
        responses();
        System.out.println("DiscoveryTest passed " + checks + " offline checks");
    }
}
