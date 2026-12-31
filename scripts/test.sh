#!/bin/sh
# Local checks. No connection to a TV is made.
set -eu
cd "$(dirname "$0")/.."
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
platform="${ANDROID_JAR:-$sdk/platforms/android-35/android.jar}"
json="${JSON_JAR:-$PWD/build/json-20240303.jar}"
expected=3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed
[ -f "$platform" ] || { echo 'Set ANDROID_HOME or ANDROID_JAR for API 35' >&2; exit 1; }
mkdir -p build
temp=$(mktemp -d "$PWD/build/check.XXXXXXXX")
trap 'rm -rf "$temp"' EXIT
verify_json() {
  actual=$(python3 -c 'import hashlib,sys; print(hashlib.sha256(open(sys.argv[1],"rb").read()).hexdigest())' "$1")
  [ "$actual" = "$expected" ] || { echo 'Unexpected org.json checksum' >&2; exit 1; }
}
if [ ! -f "$json" ]; then
  [ -z "${JSON_JAR:-}" ] || { echo 'Missing JSON_JAR' >&2; exit 1; }
  curl -fsSL --proto '=https' --proto-redir '=https' --max-time 45 \
    https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar -o "$temp/json.jar"
  verify_json "$temp/json.jar"
  mv "$temp/json.jar" "$json"
fi
verify_json "$json"
mkdir "$temp/classes"
javac --release 8 -Xlint:-options -encoding UTF-8 -cp "$platform" \
  -d "$temp/classes" app/src/main/java/io/github/babakumanda/*.java tests/*.java
for source in tests/*Test.java; do
  name=$(basename "$source" .java)
  java -ea -cp "$temp/classes:$json:$platform" "io.github.babakumanda.$name"
done
python3 tests/check_project.py

node tests/languages.mjs
node tests/receiver.mjs
