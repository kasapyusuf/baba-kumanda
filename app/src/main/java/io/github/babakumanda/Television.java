package io.github.babakumanda;

import static io.github.babakumanda.Replies.error;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.IDN;
import java.net.InetAddress;
import java.util.function.BooleanSupplier;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

/** Blocking calls for the app's worker thread. Construction never contacts the TV. */
final class Television {
    interface Transport {
        HttpURLConnection open(URL endpoint) throws IOException;
        InetAddress[] resolve(String host) throws IOException;
    }

    private final Transport transport;
    private final BooleanSupplier selected;
    private String version;
    private long checkedAt;
    private static final long RECHECK = TimeUnit.SECONDS.toNanos(15);

    private static final String SERVICE = "urn:schemas-upnp-org:service:AVTransport:3";
    private static final String SOAP = "http://schemas.xmlsoap.org/soap/envelope/";
    private static final Set<String> PATHS = new HashSet<>(Arrays.asList(
            "channels", "channels/current", "channellists",
            "system/softwareversion", "audio/volume", "sources/current"));
    private static final Set<String> KEYS = new HashSet<>(Arrays.asList((
            "Standby Back Find RedColour GreenColour YellowColour BlueColour Home VolumeUp " +
            "VolumeDown Mute Options Dot Digit0 Digit1 Digit2 Digit3 Digit4 Digit5 Digit6 Digit7 " +
            "Digit8 Digit9 Info CursorUp CursorDown CursorLeft CursorRight Confirm Next Previous " +
            "Adjust WatchTV Viewmode Teletext Subtitle ChannelStepUp ChannelStepDown Source " +
            "AmbilightOnOff PlayPause Pause FastForward Stop Rewind Record Online").split(" ")));
    private static final ReentrantLock SENDING = new ReentrantLock();
    private final String tv;
    private volatile byte[] sentMedia;
    private static byte[] mediaMark(String url) throws Exception {
        return java.security.MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
    }
    // AVTransport photos on this firmware can outlive a normal Stop key.
    // Only address the renderer directly if it still has our most recent URI.
    private boolean stopOurMedia() throws Exception {
        if (sentMedia == null) return false;
        if (!SENDING.tryLock()) throw new IOException();
        try {
            Element reply = exchange("GetMediaInfo", "");
            if (reply == null) throw new IOException();
            org.w3c.dom.NodeList fields = reply.getElementsByTagNameNS("*", "CurrentURI");
            if (fields.getLength() != 1) throw new IOException();
            byte[] mark = mediaMark(fields.item(0).getTextContent());
            if (!java.util.Arrays.equals(mark,sentMedia)) {
                sentMedia=null;
                return false;
            }
            if (!soap("Stop","")) throw new IOException();
            sentMedia=null;
            return true;
        } finally { SENDING.unlock(); }
    }

    private static Element parseDocument(String response) throws Exception {
        // Always enforce the protocol restriction before parsing, including on
        // Android providers that lack Xerces-specific feature switches.
        if (response.length() > 65536 || response.contains("<!DOCTYPE") ||
                response.contains("<!ENTITY") || response.indexOf('\0') >= 0) throw new IOException();
        // A DIAL service description and a SOAP reply both have a small tag count.
        int tags = 0;
        for (int i = 0; i < response.length(); i++)
            if (response.charAt(i) == '<' && ++tags > 256) throw new IOException();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setValidating(false);
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (ParserConfigurationException | UnsupportedOperationException unsupported) {
            // Some Android providers only implement namespace/validation features.
            // The DTD ban above and deny-all resolver below are still mandatory.
        }
        factory.setExpandEntityReferences(false);
        DocumentBuilder parser = factory.newDocumentBuilder();
        parser.setEntityResolver((publicId, systemId) -> { throw new IOException(); });
        parser.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
        return parser.parse(new InputSource(new StringReader(response))).getDocumentElement();
    }

    // DIAL endpoint advertised by this specific Philips. No client-controlled
    // host, application name, video, account, launch arguments or redirects.
    private static final int DIAL_PORT=56789;
    private static final String YOUTUBE="/apps/YouTube";
    private static final String DIAL_NS="urn:dial-multiscreen-org:schemas:dial";
    private final ReentrantLock launching=new ReentrantLock();

    private String youtubeState() throws Exception {
        String xml=request(DIAL_PORT,YOUTUBE,null,null);
        // TPN141E sometimes emits an anonymous <></> field inside YouTube's
        // optional additionalData. Drop just that field. No session data is logged.
        String marker="<additionalData xmlns=\"http://www.youtube.com/dial\">";
        int pos=xml.indexOf(marker);
        if(pos>=0){
            int content=pos+marker.length(),end=xml.indexOf("</additionalData>",content);
            if(end>content){
                String extra=xml.substring(content,end).replaceAll("<>[^<]*</>","");
                xml=xml.substring(0,content)+extra+xml.substring(end);
            }
        }
        Element service=parseDocument(xml);
        if(!"service".equals(service.getLocalName()) || !DIAL_NS.equals(service.getNamespaceURI())) throw new IOException();
        String name=null, state=null;
        for(Node ch=service.getFirstChild();ch!=null;ch=ch.getNextSibling()){
            if(ch.getNodeType()!=Node.ELEMENT_NODE || !DIAL_NS.equals(ch.getNamespaceURI()))continue;
            if("name".equals(ch.getLocalName())){
                if(name!=null)throw new IOException();
                name=ch.getTextContent().trim();
            }else if("state".equals(ch.getLocalName())){
                if(state!=null)throw new IOException();
                state=ch.getTextContent().trim();
            }
        }
        if(!"YouTube".equals(name)||!("running".equals(state)||"stopped".equals(state)||"starting".equals(state)))throw new IOException();
        return state;
    }

    private JSONObject openYouTube() throws Exception {
        if(!launching.tryLock())return error("busy");
        try {
            String state=youtubeState();
            JSONObject result=new JSONObject().put("ok",true);
            // Running indicates process state, not the foreground. A single
            // empty launch on explicit tap also returns from live TV to YouTube.
            if(!"starting".equals(state)){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                request(DIAL_PORT,YOUTUBE,"",null);
            }
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(7);
            for(int delay:new int[]{450,850,1300,1900,2200}){
                if(System.nanoTime()>=end)break;
                Thread.sleep(delay);
                try{
                    if("running".equals(youtubeState()))return result.put("state","running");
                }catch(IOException | org.xml.sax.SAXException transientRead){
                    // A slow app launch can interrupt a status read. Never replay a launch.
                }
            }
            return result.put("state","pending");
        } catch(InterruptedException e){
            Thread.currentThread().interrupt();
            return error("failed");
        } catch(Exception unavailable){
            return error(unavailable instanceof java.net.SocketTimeoutException ? "offline" : "unsupported");
        } finally { launching.unlock(); }
    }

    Television(String tv, Transport transport, BooleanSupplier selected) {
        if (!Discovery.isPrivate(tv)) throw new IllegalArgumentException();
        this.tv = tv;
        this.transport = transport;
        this.selected = selected;
    }

    /** A compatibility check on an unencrypted LAN. It does not authenticate identity. */
    String verify() throws Exception {
        String device = softwareVersion();
        JSONObject volume = asObject(read("audio/volume"));
        int low = level(volume, "min"), high = level(volume, "max"), current = level(volume, "current");
        if (low >= high || current < low || current > high || !(volume.opt("muted") instanceof Boolean))
            throw new UnsupportedOperationException();
        version = device;
        checkedAt = System.nanoTime();
        return device;
    }

    void checkSession() throws Exception {
        if (version == null || !selected.getAsBoolean()) throw new IOException();
        if (System.nanoTime() - checkedAt >= RECHECK) softwareVersion();
    }

    private static JSONObject asObject(Object value) {
        if (!(value instanceof JSONObject)) throw new UnsupportedOperationException();
        return (JSONObject) value;
    }

    private String softwareVersion() throws Exception {
        String value = field(asObject(read("system/softwareversion")), "softwareversion").trim();
        boolean hasDigit = false;
        if (value.length() > 128) throw new UnsupportedOperationException();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= '0' && c <= '9') { hasDigit = true; break; }
        }
        if (!hasDigit || !value.matches("[A-Za-z0-9][A-Za-z0-9_ ./+:()-]{0,127}")
                || (version != null && !version.equals(value)))
            throw new UnsupportedOperationException();
        if (version != null) checkedAt = System.nanoTime();
        return value;
    }

    private static String field(JSONObject obj, String key) {
        Object value = obj == null ? null : obj.opt(key);
        return value instanceof String ? (String) value : "";
    }

    JSONObject action(JSONObject msg) throws Exception {
        String action = field(msg, "action");
        JSONObject ok = new JSONObject().put("ok", true);
        try {
            checkSession();
            if ("check".equals(action)) return ok;
            if ("youtube".equals(action)) return openYouTube();
            if ("read".equals(action)) {
                String path = field(msg, "path");
                if (!PATHS.contains(path) && !path.matches("channellists/(0|[1-9][0-9]{0,3})"))
                    return error("unsupported");
                if ("system/softwareversion".equals(path))
                    return ok.put("data", new JSONObject().put("softwareversion", softwareVersion()));
                return ok.put("data", read(path));
            }
            if ("key".equals(action)) {
                String key = field(msg, "key");
                if (!KEYS.contains(key)) return error("unsupported");
                if ("Stop".equals(key) && stopOurMedia()) return ok;
                if ("VolumeDown".equals(key) || "VolumeUp".equals(key)) {
                    stepVolume("VolumeUp".equals(key));
                    return ok;
                }
                request(1925, "/1/input/key", new JSONObject().put("key", key).toString(), null);
                return ok;
            }
            if ("media".equals(action)) {
                String kind = field(msg, "kind");
                if (!"image".equals(kind) && !"video".equals(kind)) return error("url");
                if (!SENDING.tryLock()) return error("busy");
                try {
                    String url = publicUrl(field(msg, "url"), kind);
                    return play(url, "image".equals(kind));
                } finally {
                    SENDING.unlock();
                }
            }
            return error("unsupported");
        } catch (IllegalArgumentException invalid) {
            return error("url");
        } catch (UnsupportedOperationException unsupported) {
            return error("unsupported");
        } catch (Exception failure) {
            checkedAt = System.nanoTime() - RECHECK;
            return error("offline");
        }
    }

    private Object read(String path) throws Exception {
        String text = request(1925, "/1/" + path, null, null);
        // These replies are shallow maps or flat lists. Cap nesting before invoking
        // Android's recursive parser on data that came from the local network.
        int depth = 0;
        boolean inString = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString && c == '\\') { i++; continue; }
            if (c == '"') inString = !inString;
            if (inString) continue;
            if (c == '{' || c == '[') depth++;
            if (c == '}' || c == ']') depth--;
            if (depth < 0 || depth > 12 || c == 0 || c == 39 || c == '/' || c == '#')
                throw new UnsupportedOperationException();
        }
        if (depth != 0 || inString) throw new UnsupportedOperationException();
        JSONTokener parser = new JSONTokener(text);
        Object obj = parser.nextValue();
        if (!(obj instanceof JSONObject || obj instanceof JSONArray) || parser.nextClean() != 0)
            throw new UnsupportedOperationException();
        return obj;
    }

    private static int level(JSONObject volume, String name) throws IOException {
        Object value = volume.opt(name);
        if (!(value instanceof Integer || value instanceof Long)) throw new UnsupportedOperationException();
        long number = ((Number) value).longValue();
        if (number < 0 || number > Integer.MAX_VALUE) throw new IOException();
        return (int) number;
    }

    // This TV acknowledges volume keys even when the level stays unchanged.
    // Serialize each read/modify/write and leave the separate mute state untouched.
    private synchronized void stepVolume(boolean up) throws Exception {
        JSONObject volume = asObject(read("audio/volume"));
        int min = level(volume, "min"), max = level(volume, "max"), current = level(volume, "current");
        if (min >= max || current < min || current > max) throw new IOException();
        if (up ? current == max : current == min) return;
        String body = new JSONObject().put("current", up ? current + 1 : current - 1).toString();
        request(1925, "/1/audio/volume", body, null);
    }

    // The phone only sends HTTP requests to the chosen TV. Never fetch a submitted URL.
    private String request(int port, String path, String body, String soapAction) throws IOException {
        if (!selected.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new IOException();
        if (body != null && version == null) throw new IOException();
        HttpURLConnection conn = transport.open(new URL("http", tv, port, path));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
        try {
            conn.setConnectTimeout(port==DIAL_PORT?1400:2500);
            conn.setReadTimeout(port==DIAL_PORT?3100:4000);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setRequestProperty("Connection", "close");
            conn.setRequestProperty("Cache-Control", "no-store");
            conn.setRequestProperty("Accept-Encoding", "identity");
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(bytes.length);
                conn.setRequestProperty("Content-Type", port==DIAL_PORT ? "text/plain; charset=UTF-8" : soapAction == null ? "application/json" : "text/xml; charset=\"utf-8\"");
                if (soapAction != null) conn.setRequestProperty("SOAPACTION", "\"" + SERVICE + "#" + soapAction + "\"");
                if (!selected.getAsBoolean()) throw new IOException();
                try (OutputStream out = conn.getOutputStream()) {
                    if (!selected.getAsBoolean()) throw new IOException();
                    out.write(bytes);
                }
            }
            if (!selected.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new IOException();
            int status=conn.getResponseCode();
            if (status < 200 || status >= 300 || !selected.getAsBoolean() ||
                    System.nanoTime() >= deadline) throw new IOException();
            if (body != null && soapAction == null) return "";
            int limit = port==DIAL_PORT ? 32768 : soapAction == null ? 1048576 : 65536;
            String encoding = conn.getContentEncoding();
            if ((encoding != null && !"identity".equalsIgnoreCase(encoding)) ||
                    conn.getContentLengthLong() > limit) throw new IOException();
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                for (int n; (n = in.read(chunk)) != -1;) {
                    if (buf.size() + n > limit || System.nanoTime() >= deadline || !selected.getAsBoolean()
                            || Thread.currentThread().isInterrupted()) throw new IOException();
                    buf.write(chunk, 0, n);
                }
                return new String(buf.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }
    }

    String publicUrl(String input, String kind) throws Exception {
        try {
            return validate(input, kind);
        } catch (Exception bad) {
            if (bad instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalArgumentException();
        }
    }

    // Known credential fields must not cross the cleartext TV link. Check names
    // before DNS and leave ordinary query values and playback timestamps intact.
    private static boolean containsCredentials(String fields) throws IOException {
        if (fields == null) return false;
        boolean code = false, state = false;
        for (String field : fields.split("[?&;]")) {
            int equals = field.indexOf('=');
            if (equals <= 0) continue;
            String name = URLDecoder.decode(field.substring(0, equals), "UTF-8")
                    .trim().toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
            switch (name) {
                case "token": case "accesstoken": case "idtoken": case "refreshtoken":
                case "authtoken": case "oauthtoken": case "resettoken": case "sessionid":
                case "apikey": case "clientsecret": case "authorization":
                case "password": case "passwd": case "signature": case "sig":
                case "xamzsignature": case "xamzcredential": case "xamzsecuritytoken":
                case "xgoogsignature": case "xgoogcredential":
                    return true;
                case "code": code = true; break;
                case "state": state = true; break;
                default: break;
            }
        }
        return code && state;
    }

    private String validate(String input, String kind) throws Exception {
        if (input == null || input.isEmpty() || input.length() > 1600 ||
                !("web".equals(kind) || "image".equals(kind) || "video".equals(kind))) throw new IOException();
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (Character.isWhitespace(ch) || Character.isSpaceChar(ch) || Character.isISOControl(ch) ||
                    Character.getType(ch) == Character.FORMAT || ch == '\\') throw new IOException();
        }
        URI uri = new URI(input);
        if (containsCredentials(uri.getRawQuery()) || containsCredentials(uri.getRawFragment()))
            throw new IOException();
        String authority = uri.getRawAuthority();
        String scheme = uri.getScheme();
        if ((! "http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) || authority == null
                || authority.contains("@") || authority.contains("%") || authority.contains("[")
                || authority.contains("]")) throw new IOException();
        int colon = authority.indexOf(':');

        if (colon != -1) {
            String number = authority.substring(colon + 1);
            if (!number.matches("[0-9]{1,5}")) throw new IOException();
            int p = Integer.parseInt(number);
            if (p != ("https".equalsIgnoreCase(scheme) ? 443 : 80)) throw new IOException();
            // Drop the default port so the browser and TV see the same authority.
            authority = authority.substring(0, colon);
        }
        final String host = IDN.toASCII(authority, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
        int dot = host.lastIndexOf('.');
        if (host.length() > 253 || dot < 1) throw new IOException();
        for (String label : host.split("\\.", -1)) {
            if (!label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?") ||
                    (label.startsWith("xn--") && IDN.toUnicode(label).equals(label))) throw new IOException();
        }
        String tld = host.substring(dot + 1);
        if (!tld.matches("[a-z]{2,63}|xn--[a-z0-9-]+") ||
                tld.matches("localhost|local|localdomain|lan|home|internal|intranet|arpa|onion|invalid|test|corp|private"))
            throw new IOException();
        String path = uri.getRawPath();
        String lower = path.toLowerCase(Locale.ROOT);
        if (("image".equals(kind) && !lower.endsWith(".jpg") && !lower.endsWith(".jpeg")) ||
                ("video".equals(kind) && !lower.endsWith(".mp4"))) throw new IOException();
        String safe = new URI(scheme.toLowerCase(Locale.ROOT) + "://" + host + path +
                (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()) +
                (uri.getRawFragment() == null ? "" : "#" + uri.getRawFragment())).toASCIIString();
        if (safe.length() > 1600) throw new IOException();
        if (!selected.getAsBoolean()) throw new IOException();
        FutureTask<InetAddress[]> lookup = new FutureTask<>(() -> transport.resolve(host + "."));
        Thread resolver = new Thread(lookup, "Remote-DNS");
        resolver.setDaemon(true);
        resolver.start();
        InetAddress[] answers;
        try { answers = lookup.get(3, TimeUnit.SECONDS); }
        finally { lookup.cancel(true); }
        if (answers.length == 0) throw new IOException();
        for (InetAddress addr : answers) if (!isPublic(addr)) throw new IOException();
        return safe;
    }

    private static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        byte[] x = address.getAddress();
        int a = x[0] & 255, b = x[1] & 255, c = x[2] & 255, d = x[3] & 255;
        if (x.length == 4) {
            return a != 0 && a < 224 && !(a == 100 && b >= 64 && b <= 127)
                    && !(a == 192 && ((b == 0 && (c == 0 || c == 2)) || (b == 88 && c == 99)))
                    && !(a == 198 && (b == 18 || b == 19 || (b == 51 && c == 100)))
                    && !(a == 203 && b == 0 && c == 113);
        }
        // Accept IPv6 global unicast, excluding transition and documentation ranges.
        return x.length == 16 && (a & 224) == 32 && !(a == 32 && b == 2)
                && !(a == 32 && b == 1 && (c < 2 || (c == 13 && d == 184)))
                && !(a == 63 && b == 255 && c < 16);
    }

    private static String xml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private JSONObject play(String url, boolean image) throws Exception {
        String mime = image ? "image/jpeg" : "video/mp4";
        String item = image ? "object.item.imageItem.photo" : "object.item.videoItem";
        String meta = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
                "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
                "<item id=\"1\" parentID=\"0\" restricted=\"1\"><dc:title>Baba Kumanda</dc:title>" +
                "<upnp:class>" + item + "</upnp:class><res protocolInfo=\"http-get:*:" + mime + ":*\">" +
                xml(url) + "</res></item></DIDL-Lite>";
        if (!soap("SetAVTransportURI", "<CurrentURI>" + xml(url) + "</CurrentURI><CurrentURIMetaData>" +
                xml(meta) + "</CurrentURIMetaData>")) return error("unsupported");
        sentMedia=mediaMark(url);
        if (!soap("Play", "<Speed>1</Speed>")) return error("unsupported");
        return new JSONObject().put("ok", true).put("state", "ACCEPTED");
    }

    private boolean soap(String command, String args) throws Exception {
        return exchange(command,args)!=null;
    }

    private Element exchange(String command, String args) throws Exception {
        String body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"" + SOAP + "\" " +
                "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:" + command +
                " xmlns:u=\"" + SERVICE + "\"><InstanceID>0</InstanceID>" + args +
                "</u:" + command + "></s:Body></s:Envelope>";
        String response = request(2870, "/control/AVTransport", body, command);
        Element root = parseDocument(response);
        if (!SOAP.equals(root.getNamespaceURI()) || !"Envelope".equals(root.getLocalName())) return null;
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!SOAP.equals(n.getNamespaceURI()) || !"Body".equals(n.getLocalName())) continue;
            Element found = null;
            for (Node child = n.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child.getNodeType() != Node.ELEMENT_NODE) continue;
                if (!SERVICE.equals(child.getNamespaceURI()) || !(command + "Response").equals(child.getLocalName())) return null;
                if (found != null) return null;
                found=(Element)child;
            }
            return found;
        }
        return null;
    }
}
