package io.github.babakumanda;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/** Only the one script in the installed, immutable UI can use the Java bridge. */
final class PagePolicy {
    private PagePolicy() {}

    static String forAsset(byte[] html) throws IOException {
        // Match the browser's line ending normalization before hashing.
        String page = new String(html, StandardCharsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n');
        int open = page.indexOf("<script>");
        int close = page.indexOf("</script>");
        if (open < 0 || close <= open + 8 || open != page.lastIndexOf("<script>")
                || close != page.lastIndexOf("</script>")) throw new IOException("Invalid remote page");
        byte[] source = page.substring(open + 8, close).getBytes(StandardCharsets.UTF_8);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(source);
            return "default-src 'none'; script-src 'sha256-" + Base64.getEncoder().encodeToString(digest)
                    + "'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IOException("Cannot initialize remote page", unavailable);
        }
    }
}
