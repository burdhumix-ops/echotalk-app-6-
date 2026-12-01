#!/usr/bin/env bash
set -euo pipefail

# EchoTalks Zero-Redesign APK Release Updater for Cloudflare Pages + R2
# Usage:
#   ./website/scripts/publish-release.sh <path-to-apk> <version> <version_code> "<release_note>"

if [ "$#" -lt 3 ]; then
  echo "Usage: $0 <path-to-apk> <version> <version_code> [\"release note\"]"
  exit 1
fi

APK_PATH="$1"
VERSION="$2"
VERSION_CODE="$3"
RELEASE_NOTE="${4:-Bug fixes, performance enhancements, and stability improvements}"

if [ ! -f "$APK_PATH" ]; then
  echo "Error: APK file not found at $APK_PATH"
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WEBSITE_DIR="$(dirname "$SCRIPT_DIR")"
FILE_NAME="EchoTalks-v${VERSION}.apk"
SIZE_BYTES=$(wc -c < "$APK_PATH")
SIZE_MB=$(awk "BEGIN { printf \"%.1f MB\", $SIZE_BYTES / 1048576 }")
SHA256=$(sha256sum "$APK_PATH" | awk '{print $1}')
RELEASE_DATE=$(date -u +%Y-%m-%d)
MAX_PAGES_BYTES=$((25 * 1024 * 1024))

echo "Preparing EchoTalks v${VERSION} (${SIZE_MB}, SHA-256: ${SHA256})"

if [ "$SIZE_BYTES" -le "$MAX_PAGES_BYTES" ]; then
  cp "$APK_PATH" "${WEBSITE_DIR}/downloads/${FILE_NAME}"
  echo "Copied ${FILE_NAME} directly into website/downloads/ (under Cloudflare Pages 25 MiB limit)."
else
  echo "APK exceeds Cloudflare Pages 25 MiB static limit (${SIZE_MB})."
  echo "Upload to Cloudflare R2 bucket 'echotalks-releases' by running:"
  echo "  npx wrangler r2 object put echotalks-releases/${FILE_NAME} --file \"${APK_PATH}\""
fi

python3 - "${WEBSITE_DIR}/data/release.json" "$VERSION" "$VERSION_CODE" "$RELEASE_DATE" "$FILE_NAME" "$SIZE_MB" "$SHA256" "$RELEASE_NOTE" <<'PY'
import json, sys

manifest_path, version, code, date, file_name, size_mb, sha256, note = sys.argv[1:9]
with open(manifest_path, "r", encoding="utf-8") as f:
    data = json.load(f)

dl_url = f"/downloads/{file_name}"
notes_list = [n.strip() for n in note.split(";") if n.strip()]

data["latest"]["version"] = version
data["latest"]["versionCode"] = int(code)
data["latest"]["releaseDate"] = date
data["latest"]["fileName"] = file_name
data["latest"]["downloadUrl"] = dl_url
data["latest"]["fileSize"] = size_mb
data["latest"]["sha256"] = sha256
data["latest"]["highlights"] = notes_list

new_entry = {
    "version": version,
    "versionCode": int(code),
    "channel": "Release",
    "releaseDate": date,
    "fileSize": size_mb,
    "downloadUrl": dl_url,
    "sha256": sha256,
    "notes": notes_list
}
data["history"] = [h for h in data.get("history", []) if h.get("version") != version]
data["history"].insert(0, new_entry)

with open(manifest_path, "w", encoding="utf-8") as f:
    json.dump(data, f, indent=2)
    f.write("\n")

print(f"Updated {manifest_path} to v{version} cleanly.")
PY
