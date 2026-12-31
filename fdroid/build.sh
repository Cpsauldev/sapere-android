#!/usr/bin/env bash
# Makes the F-Droid repository of Sapere, still without a signature, with the APKs that are already in GitHub Releases.
# Usage: build.sh <folder with the APKs> <output folder>
# It's apart from sign.sh so that fdroidserver and the libraries it uses never run where the key is.
set -euo pipefail

apks="$(realpath "$1")"
mkdir -p "$2"
output="$(realpath "$2")"
source="$(realpath "$(dirname "$0")/..")"
site="${FDROID_SITE:-https://cpsauldev.github.io/sapere-android/fdroid}"
app=com.cpsauldev.sapere

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cd "$work"
mkdir -p repo metadata
cp "$apks"/*.apk repo/
cp "$source/fdroid/$app.yml" metadata/
# Without these, it doesn't show what's new
name="$(sed -nE 's/^ *versionName = "([0-9.]+)"$/\1/p' "$source/sapere-android/app/build.gradle.kts")"
number="$(sed -nE 's/^ *versionCode = ([0-9]+)$/\1/p' "$source/sapere-android/app/build.gradle.kts")"
test -n "$name" && test -n "$number"
cat >> "metadata/$app.yml" <<EOF
Builds:
  - versionName: $name
    versionCode: $number
    commit: v$name
CurrentVersion: $name
CurrentVersionCode: $number
EOF
# The texts and screenshots are the same ones as for the other stores
cp -r "$source/metadata" "metadata/$app"
cp "$source/metadata/en-US/images/icon.png" icon.png
# So that each version keeps the date when it was added
curl -fsS --retry 3 -o repo/index-v2.json "$site/repo/index-v2.json" || rm -f repo/index-v2.json

# The certificate, which is public. fdroidserver doesn't make an unsigned index without it.
python="$(dirname "$(command -v fdroid)")/python3"
certificate="$("$python" -c 'import sys; from fdroidserver import common
print(common.get_first_signer_certificate(sys.argv[1]).hex())' "$(ls -d "$PWD"/repo/*.apk | tail -1)")"

cat > config.yml <<EOF
repo_pubkey: "$certificate"
repo_url: $site/repo
repo_name: Sapere
repo_description: The versions of Sapere, an app for handwritten notes, signed by its developer.
repo_icon: icon.png
archive_older: 0
sdk_path: ${ANDROID_HOME:?}
EOF

fdroid update --nosign --rename-apks
# Only for versions of the F-Droid app older than the Android that Sapere needs
rm -f repo/index.jar repo/index_unsigned.jar repo/index.xml
mkdir -p "$output/fdroid"
rm -rf "$output/fdroid/repo"
cp -r repo "$output/fdroid/repo"
chmod -R a+rX "$output"
