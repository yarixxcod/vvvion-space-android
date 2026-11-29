#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
lock="$root/android/libbox.lock.json"
if [[ "${1:-}" == elf ]]; then
    aar="$root/android/app/build/vpn/libbox.aar"
    unzip_dir="$(mktemp -d)"
    trap 'rm -rf "$unzip_dir"' EXIT
    unzip -q "$aar" 'jni/*/*.so' -d "$unzip_dir"
    readelf="$ANDROID_HOME/ndk/$(jq -er .ndk "$lock")/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
    if [[ ! -x "$readelf" ]]; then readelf="$(command -v readelf)"; fi
    test -f "$unzip_dir/jni/armeabi-v7a/libbox.so"
    for abi in arm64-v8a x86_64; do
        for library in "$unzip_dir/jni/$abi/"*.so; do
            test -f "$library"
            "$readelf" -lW "$library" | python3 -c '
import sys
segments = [line.split()[-1] for line in sys.stdin if line.strip().startswith("LOAD ")]
if not segments or any(int(alignment, 16) < 16384 for alignment in segments):
    raise SystemExit("ELF segments are not aligned to 16 KiB")
'
        done
    done
    exit
fi

profiles="${1:?pass generated config directory}"
version="$(jq -er .tag "$lock")"
version="${version#v}"
archive="sing-box-$version-linux-amd64.tar.gz"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
curl --fail --silent --show-error --location --retry 3 \
    "https://github.com/SagerNet/sing-box/releases/download/v$version/$archive" -o "$work/$archive"
printf '%s  %s\n' "$(jq -er .linux_amd64_sha256 "$lock")" "$work/$archive" | sha256sum --check
tar -xzf "$work/$archive" -C "$work"
for config in "$profiles/"*.json; do
    "$work/sing-box-$version-linux-amd64/sing-box" check -c "$config"
done
