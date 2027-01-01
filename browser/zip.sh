#!/bin/sh
# Packs the extension into the download at the top of the project.
set -e
cd "$(dirname "$0")"
tmp=$(mktemp -d)
cp -R extension "$tmp/DSA Everyday Browser"
find "$tmp" -name .DS_Store -delete
find "$tmp" -exec touch -t 202701010000 {} +
rm -f ../DSA-Everyday-Browser.zip
(cd "$tmp" && find "DSA Everyday Browser" -type f | sort | zip -qX9 - -@) > ../DSA-Everyday-Browser.zip
rm -r "$tmp"
