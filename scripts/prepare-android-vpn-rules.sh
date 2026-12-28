#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
target="$root/android/app/build/vpn/assets/vpn-rules"
mkdir -p "$target"
while IFS=$'\t' read -r name url checksum; do
    curl --fail --silent --show-error --retry 8 --retry-delay 6 --retry-all-errors --location "$url" --output "$target/$name"
    printf '%s  %s\n' "$checksum" "$target/$name" | sha256sum --check
done < <(jq -er '.[] | [.name, .url, .sha256] | @tsv' "$root/android/rules.lock.json")
