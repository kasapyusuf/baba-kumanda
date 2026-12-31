# Baba Kumanda

**An Android remote for older Philips TVs.** Use the Wi-Fi you already have to change channels, adjust the volume and keep your favorite stations within reach. No IR emitter, always-on computer or account required.

[Download the signed beta](https://github.com/kasapyusuf/baba-kumanda/releases) · [Türkçe](docs/README.tr.md) · [简体中文](docs/README.zh-CN.md) · [Privacy](docs/PRIVACY.md) · [Security](SECURITY.md)

<p>
  <img src="docs/screens/remote.png" alt="Remote control with a row of draggable shortcuts" width="30%">
  <img src="docs/screens/channels.png" alt="Two-column channel picker with search and favorites" width="30%">
  <img src="docs/screens/setup.png" alt="Simplified Chinese first-run TV finder" width="30%">
</p>

*WebView previews with fictional channels. The app reads your own TV’s channel list.*

## First connection

1. Install the APK from [Releases](https://github.com/kasapyusuf/baba-kumanda/releases). Use Android 8.0 or later with an updated Android System WebView.
2. Turn the TV on. Connect it and the phone to the same trusted, private Wi-Fi network. Disconnect a VPN for this session if it routes your phone’s traffic.
3. Choose **English**, **Türkçe** or **简体中文**. Tap **Find TVs** and check the address on the TV before connecting. If discovery finds nothing, type the TV’s local IPv4 address. On the 6309 series it is in Setup → Network settings → View network settings.
4. Start with a volume key. Open **Channels** to read the available stations. Long-press and drag a shortcut to move it, or use the edit control. Language and TV selection are available from the connection indicator.

### Keyboard controls in the source build

Use **Tab** to reach the section bar. **Left** and **Right** move focus, and **Home** and **End** jump to the first or last section. Press **Enter** or **Space** to open the focused section. Moving focus alone keeps an active transfer running. In **Numbers**, type a channel number and press **Enter** to tune. **Escape** closes an open dialog and returns focus to its opener.

## What works where?

| Feature | Requirements and limits |
| --- | --- |
| Remote, number pad, volume and standby | A compatible [JointSPACE v1 HTTP API](https://jointspace.sourceforge.net/projectdata/documentation/jasonApi/1/doc/API.html) on port 1925. Connection checks the software and volume responses. Newer TVs requiring HTTPS/PIN pairing are outside this beta. |
| TV, radio and favorites | Availability depends on the current input and the lists exposed by your TV. Stars and shortcut order stay on the phone. If the wrong station opens, select **List → All** on the TV. |
| YouTube | Optional DIAL endpoint on port 56789. A running app may still be in the background. |
| Web links | Review and send a public link from Android. Keep the app open, visit the phone address displayed in **Send** using the TV browser, and confirm the destination on the TV. The temporary page expires in two minutes. |
| JPEG and MP4 links | A compatible DLNA media renderer on port 2870 with media playback enabled. Sending a link can interrupt playback. Codecs and HTTPS support depend on the TV. |

**Power** puts a TV into standby after confirmation. The app does not promise Wi-Fi wake-up. **Smart TV** opens Home so you can choose the correct tile for your model.

The original remote was used with a **Philips 47PFK6309/12, TPN141E**. This public beta has automated protocol tests and simulated UI coverage. It still needs physical-device validation. [Share a compatibility report](https://github.com/kasapyusuf/baba-kumanda/issues/new?template=compatibility.md) with your model and Android version.

## Trust boundary

Older Philips TVs use **unencrypted local HTTP**. Only connect on a network you trust. Discovery cannot authenticate the TV. Never forward the TV’s ports to the internet or send private, token-bearing links. The app has no telemetry or built-in APK updater. See [security](SECURITY.md) and [privacy](docs/PRIVACY.md).

## Build and contribute

The app is plain Java with a bundled HTML/CSS/JavaScript interface. It builds directly with the Android SDK. Install JDK 17+, Android SDK Platform 35, Build Tools 35.0.0, Python 3.9+, Node.js 20+, curl and zip. On Linux or macOS, set `ANDROID_HOME` to your SDK directory, then run

```sh
scripts/test.sh
scripts/build.sh
```

The local APK is written to `build/baba-kumanda-local.apk`. The tests download a checksum-pinned JSON library once. The app itself has no third-party runtime libraries. [Build, testing and signing notes](CONTRIBUTING.md) explain offline use and signing identity.

[MIT license](LICENSE). Independent community project. Philips and YouTube are trademarks of their respective owners.
