#!/bin/sh
# Android 8+ APK. No package manager, download or signing credentials required.
set -eu
cd "$(dirname "$0")/.."
root="$PWD"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
bt="${ANDROID_BUILD_TOOLS:-$sdk/build-tools/35.0.0}"
platform="${ANDROID_JAR:-$sdk/platforms/android-35/android.jar}"
[ -f "$platform" ] && [ -x "$bt/aapt2" ] && [ -x "$bt/d8" ] || {
  echo 'Install platform 35 and Build Tools 35.0.0. Set ANDROID_HOME or ANDROID_BUILD_TOOLS and ANDROID_JAR.' >&2
  exit 1
}
case "${1:-}" in
  ""|--unsigned) ;;
  *) echo 'Usage: scripts/build.sh [--unsigned]' >&2; exit 2 ;;
esac
mkdir -p build
temp=$(mktemp -d "$root/build/apk.XXXXXXXX")
trap 'rm -rf "$temp"' EXIT
mkdir "$temp/classes" "$temp/dex"
src=app/src/main
"$bt/aapt2" compile --dir "$src/res" -o "$temp/res.zip"
"$bt/aapt2" link -o "$temp/raw.apk" -I "$platform" --manifest "$src/AndroidManifest.xml" \
  -A "$src/assets" "$temp/res.zip"
javac --release 8 -encoding UTF-8 -Xlint:-options -classpath "$platform" \
  -d "$temp/classes" "$src"/java/io/github/babakumanda/*.java
"$bt/d8" --release --min-api 26 --lib "$platform" --output "$temp/dex" \
  "$temp"/classes/io/github/babakumanda/*.class
(cd "$temp/dex" && zip -q -X -0 ../raw.apk classes.dex)
"$bt/zipalign" -f 4 "$temp/raw.apk" "$temp/aligned.apk"
if [ "${1:-}" = '--unsigned' ]; then
  mv "$temp/aligned.apk" build/baba-kumanda-unsigned.apk
  echo 'Created build/baba-kumanda-unsigned.apk. Sign before installing.'
  exit 0
fi
# Development-only signing identity. A local build cannot update a public release.
umask 077
keys="${XDG_DATA_HOME:-$HOME/.local/share}/baba-kumanda/debug"
mkdir -p "$keys"
if [ ! -e "$keys/development.p12" ]; then
  keytool -genkeypair -alias local -dname 'CN=Baba Kumanda Development' \
    -storetype PKCS12 -keyalg RSA -keysize 3072 -validity 10950 \
    -keystore "$keys/development.p12" -storepass android
fi
"$bt/apksigner" sign --ks "$keys/development.p12" --ks-pass pass:android \
  --ks-key-alias local --v4-signing-enabled false \
  --out "$temp/local.apk" "$temp/aligned.apk"
"$bt/apksigner" verify --verbose "$temp/local.apk"
mv "$temp/local.apk" build/baba-kumanda-local.apk
echo 'Created build/baba-kumanda-local.apk (development signature)'
