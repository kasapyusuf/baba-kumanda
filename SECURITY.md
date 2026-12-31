# Security

## Report a problem privately

Use [GitHub private vulnerability reporting](https://github.com/kasapyusuf/baba-kumanda/security/advisories/new) for issues affecting the current public beta. Include the version, expected behavior and a minimal description. Please remove private URLs, network addresses, serial numbers, logs and credentials. Do not publish sensitive reproductions in issues or pull requests.

## Using the app

- Use a trusted private Wi-Fi network. JointSPACE v1 sends commands over **unencrypted HTTP** and does not authenticate the TV. Discovery and the compatibility check cannot establish ownership. Verify the TV address on its network settings screen. Forget or change the selection when changing networks.
- Do not forward TV or receiver ports to the internet. Other devices on the same network may be able to observe or interfere with traffic. A VPN, guest network or client isolation may prevent the app from working.
- Only send links you trust and are comfortable disclosing to your TV and local network. Never send account, password-reset, signed download or private file links. Media playback can interrupt the current program.
- Install a signed APK from this repository’s Releases page. Compare the published file hash and signing certificate before installing. There is no built-in APK updater.

## Boundaries for contributors

The app uses a bundled WebView with a small Java bridge. Keep bridge methods unavailable to external content. Never interpolate network data into HTML, scripts or command paths. The app can contact the selected TV through fixed local services and validate the host of a link with DNS. IP filtering is a guardrail. A TV may resolve a hostname differently or follow redirects after receiving the link.

The temporary web-link page only accepts the selected peer and uses a random ticket when polling. The ticket travels over HTTP and does not protect against someone who controls the local network. Stop the listener on cancellation, expiry, a changed TV or when the activity stops.

The verification workflow has read-only repository access. No signing material goes into Git, build logs or CI. Do not submit captures from a personal TV. Use synthetic fixtures.
