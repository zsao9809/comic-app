#!/usr/bin/env bash
set -euo pipefail

repo="${GITHUB_REPOSITORY:-zsao9809/comic-app}"
tag="${PREVIEW_TAG:-v1.0.0-preview}"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
out_dir="${OUT_DIR:-$root/builds}"

if [[ -z "${GH_TOKEN:-}" ]]; then
  echo "GH_TOKEN is required" >&2
  exit 1
fi

api="https://api.github.com/repos/$repo/releases/tags/$tag"
headers=(-H "Authorization: Bearer $GH_TOKEN" -H "Accept: application/vnd.github+json")
asset_headers=(-H "Authorization: Bearer $GH_TOKEN" -H "Accept: application/octet-stream")

mkdir -p "$out_dir"
release_json="$out_dir/.release.json"
curl -fsSL "${headers[@]}" "$api" -o "$release_json"

asset_id() {
  python3 - "$release_json" "$1" <<'PY'
import json, sys
with open(sys.argv[1], encoding="utf-8") as fh:
    release = json.load(fh)
for asset in release.get("assets", []):
    if asset["name"] == sys.argv[2]:
        print(asset["id"])
        break
else:
    raise SystemExit(1)
PY
}

version_id="$(asset_id VERSION.txt)"
version_file="$out_dir/.version.txt"
curl -fsSL "${asset_headers[@]}" \
  "https://api.github.com/repos/$repo/releases/assets/$version_id" -o "$version_file"
version_name="$(sed -n 's/^versionName=//p' "$version_file" | head -1)"
version_code="$(sed -n 's/^versionCode=//p' "$version_file" | head -1)"
if [[ -z "$version_name" || -z "$version_code" ]]; then
  echo "VERSION.txt is missing versionName/versionCode" >&2
  exit 1
fi

apk_id="$(asset_id baimiao-1.0.0-preview.apk)"
apk_name="baimiao-${version_name}-c${version_code}.apk"
apk_path="$out_dir/$apk_name"
curl -fsSL "${asset_headers[@]}" \
  "https://api.github.com/repos/$repo/releases/assets/$apk_id" -o "$apk_path"

cp "$apk_path" "$out_dir/latest.apk"
sha256sum "$apk_path" | tee "$apk_path.sha256"

share_dir="${SHARE_DIR:-/var/www/baimiao-share}"
base_url="${PUBLIC_BASE_URL:-https://files.47.115.207.69.sslip.io/s/cbd679d8d46133e2b4f4384c823563e7}"
share_url=""
if [[ -d "$share_dir" && -w "$share_dir" ]]; then
  cp -f "$apk_path" "$share_dir/latest.apk"
  cp -f "$apk_path" "$share_dir/baimiao-1.0.0-preview.$version_code.apk"
  chmod 0644 "$share_dir/latest.apk" "$share_dir/baimiao-1.0.0-preview.$version_code.apk"
  share_url="$base_url/latest.apk"
fi

rm -f "$release_json" "$version_file"
echo "$apk_path"
if [[ -n "$share_url" ]]; then
  echo "$share_url"
fi