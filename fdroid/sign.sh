#!/usr/bin/env bash
# Checks the F-Droid repository that build.sh made, and signs it. It only uses Python's own library, Java and the
# Android tools, because the key of the app is here.
# Usage: sign.sh <folder that build.sh made> <keystore>
# It reads SAPERE_KEYSTORE_PASSWORD, SAPERE_KEY_PASSWORD, SAPERE_KEY_ALIAS, CERTIFICATE (SHA-256 of the one that has
# signed the APKs) and ANDROID_HOME.
set -euo pipefail

keystore="$(realpath "$2")"
cd "$1/fdroid/repo"
tools="$(find "${ANDROID_HOME:?}/build-tools" -mindepth 1 -maxdepth 1 -name '[0-9]*' | sort -V | tail -1)"

for apk in *.apk; do
  "$tools/apksigner" verify --min-sdk-version 26 --print-certs "$apk" | grep -q "SHA-256 digest: ${CERTIFICATE:?}"
done

rm -f ./*.jar
python3 -I - <<'EOF'
import hashlib, json, zipfile
from pathlib import Path

app = "com.cpsauldev.sapere"
digest = lambda name: hashlib.sha256(Path(name.lstrip("/")).read_bytes()).hexdigest()
entry = json.loads(Path("entry.json").read_text())
index = json.loads(Path("index-v2.json").read_text())
old = json.loads(Path("index-v1.json").read_text())
assert entry["index"]["name"] == "/index-v2.json" and entry["index"]["sha256"] == digest("index-v2.json")
assert not entry.get("diffs")
assert list(index["packages"]) == [app] and list(old["packages"]) == [app]
listed = {v["file"]["name"].lstrip("/"): v["file"]["sha256"] for v in index["packages"][app]["versions"].values()}
assert listed and listed == {v["apkName"]: v["hash"] for v in old["packages"][app]}
assert set(listed) == {p.name for p in Path().glob("*.apk")}
for name, sha256 in listed.items():
    assert "/" not in name and digest(name) == sha256, name
for name in ("entry", "index-v1"):
    with zipfile.ZipFile(f"{name}.jar", "w", zipfile.ZIP_DEFLATED) as jar:
        jar.write(f"{name}.json")
EOF

# The same options as `fdroid signindex`. The F-Droid app expects SHA-1 in the old index.
jarsigner -keystore "$keystore" -storepass:env SAPERE_KEYSTORE_PASSWORD -keypass:env SAPERE_KEY_PASSWORD \
  -digestalg SHA1 -sigalg SHA1withRSA index-v1.jar "${SAPERE_KEY_ALIAS:?}" > /dev/null
"$tools/apksigner" sign --min-sdk-version 23 --max-sdk-version 24 --v1-signing-enabled true \
  --v2-signing-enabled false --v3-signing-enabled false --v4-signing-enabled false \
  --ks "$keystore" --ks-key-alias "$SAPERE_KEY_ALIAS" --ks-pass env:SAPERE_KEYSTORE_PASSWORD \
  --key-pass env:SAPERE_KEY_PASSWORD entry.jar

for jar in entry.jar index-v1.jar; do
  fingerprint="$(keytool -printcert -jarfile "$jar" | tr -d ': ' | tr '[:upper:]' '[:lower:]')"
  # The link that people add has this fingerprint. With another key, the F-Droid app would reject the repository.
  grep -q "${REPO_CERTIFICATE:-$CERTIFICATE}" <<< "$fingerprint"
done
