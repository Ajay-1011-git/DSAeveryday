#!/bin/sh
# Packs the extension into the download at the top of the project, and tells installed ones about it in latest-browser.txt.
# For a new version: raise it in manifest.json and say what's new in extension/whats-new.txt.
set -e
cd "$(dirname "$0")"
tmp=$(mktemp -d)
cp -R extension "$tmp/DSA Everyday Browser"
# Same Firebase project as the app. Not a secret once it's in there: firebase/database.rules.json is what protects the data.
if [ -f ../.env ]; then
  . ../.env
  printf '{"key":"%s","db":"%s"}\n' "$FIREBASE_KEY" "$FIREBASE_DB" > "$tmp/DSA Everyday Browser/config.json"
else echo "No .env, so partners and linking a phone won't work in this zip"; fi
find "$tmp" -name .DS_Store -delete
find "$tmp" -exec touch -t 202701010000 {} +
rm -f ../DSA-Everyday-Browser.zip
(cd "$tmp" && find "DSA Everyday Browser" -type f | sort | zip -qX9 - -@) > ../DSA-Everyday-Browser.zip
rm -r "$tmp"
{
  sed -n 's/.*"version": "\(.*\)".*/\1/p' extension/manifest.json
  shasum -a 256 ../DSA-Everyday-Browser.zip | cut -d' ' -f1
  cat extension/whats-new.txt
} > ../latest-browser.txt
