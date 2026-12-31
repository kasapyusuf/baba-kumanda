# Contributing

We welcome compatibility reports, translation corrections and small patches. Use English, Turkish or Simplified Chinese. Please open a private [security report](SECURITY.md) for sensitive issues.

## Build locally

Use macOS or Linux with a JDK (17+), Python 3.9+, Node.js 20+, curl, zip and Android SDK command-line tools. No Gradle wrapper, API tokens or developer signing files are needed. Install the SDK packages through Android Studio or run

```sh
sdkmanager "platforms;android-35" "build-tools;35.0.0"
scripts/test.sh
scripts/build.sh
```

Set `ANDROID_HOME` or `ANDROID_SDK_ROOT` to the installed SDK directory. Alternatively set `ANDROID_BUILD_TOOLS` and `ANDROID_JAR` to absolute paths for the tool directory and platform jar.

- The build uses a development key in `$XDG_DATA_HOME/baba-kumanda/debug` or `~/.local/share/baba-kumanda/debug`. It is for local use only. A local APK cannot upgrade an official APK because the signing identities differ. Switching between them may require removing the app and its preferences.
- `scripts/build.sh --unsigned` creates an aligned unsigned APK without creating a development key. Release signing is separate and never runs on pull requests.
- Only the desktop tests use [org.json 20240303](https://repo.maven.apache.org/maven2/org/json/json/20240303/). The test script checks the jar’s SHA-256 before using it. Set `JSON_JAR` to a local copy for a fully offline run. Android supplies its own JSON implementation.
- Use a current Android System WebView. The UI depends on ES2020 features and modern DOM APIs.

## Test changes

```sh
scripts/test.sh
scripts/build.sh --unsigned
python3 tests/check_project.py build/baba-kumanda-unsigned.apk
python3 tests/ui/preview.py
```

Open the generated HTML files in a browser using a fresh profile. They exercise the phone UI through a simulated bridge. After two seconds inspect `document.body.dataset.outcome` for `ok`. To run all three checks automatically, add `--chrome /path/to/chrome` to the preview command. Test addresses and station names are fictional.

For a physical test use only a TV you own or have permission to control. Verify the IP before pairing. Check volume, input selection, channel numbers, favorites, switching TVs, opening and cancelling Send, and language persistence. Test power only with the viewer’s consent. Never attach real channel exports, secrets, signed URLs or private network captures to a patch.

## Code map

- `app/src/main/java/io/github/babakumanda` contains the activity, Wi-Fi checks, discovery, TV client and short-lived receiver.
- `app/src/main/assets/Kumanda.html` is the phone interface. The translation table uses Turkish, English and Simplified Chinese in that order.
- `app/src/main/assets/Receiver.html` is the limited TV browser page. Keep it compatible with legacy JavaScript engines.

Please include a regression test for changed behavior. Keep remote traffic restricted to the selected TV, avoid new permissions, and do not package third-party logos without distribution rights.
