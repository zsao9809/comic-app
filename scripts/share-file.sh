#!/usr/bin/env bash
set -euo pipefail

if [[ $# -lt 1 || $# -gt 2 ]]; then
  echo "usage: $0 <file> [public-name]" >&2
  exit 2
fi

source_file="$1"
public_name="${2:-$(basename "$source_file")}"
share_dir="${SHARE_DIR:-/var/www/baimiao-share}"
base_url="${PUBLIC_BASE_URL:-https://files.47.115.207.69.sslip.io/s/cbd679d8d46133e2b4f4384c823563e7}"

[[ -f "$source_file" ]] || { echo "not a file: $source_file" >&2; exit 1; }
mkdir -p "$share_dir"
cp -f -- "$source_file" "$share_dir/$public_name"
chmod 0644 "$share_dir/$public_name"

encoded="$(python3 -c 'import sys, urllib.parse; print(urllib.parse.quote(sys.argv[1]))' "$public_name")"
echo "$base_url/$encoded"
