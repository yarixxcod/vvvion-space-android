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
# The app ships sing-box with the certificate_sha256 backport, so configs are checked by the
# same patched source (pinned commit), not by the stock release binary.
tag="$(jq -er .tag "$lock")"
revision="$(jq -er .commit "$lock")"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
git clone -q --depth 1 --branch "$tag" "$(jq -er .source "$lock")" "$work/sing-box"
test "$(git -C "$work/sing-box" rev-parse HEAD)" = "$revision"
git -C "$work/sing-box" submodule update -q --init --depth 1 submodules/gvisor submodules/sing-quic submodules/sing-tun submodules/utls submodules/wireguard-go
python3 "$root/scripts/sing-box-certificate-sha256.py" "$work/sing-box"
(
    cd "$work/sing-box"
    CGO_ENABLED=0 go build -trimpath -tags with_quic,with_utls,with_gvisor,with_wireguard,with_xhttp,with_awg,with_trusttunnel,badlinkname,tfogo_checklinkname0 -ldflags "-checklinkname=0" -o "$work/sing-box-bin" ./cmd/sing-box
)
# NaiveProxy stands on Cronet, which only the library of the app carries: here its fields are read strictly by "format",
# and everything else of the same config is started by "check".
for config in "$profiles/"*.json; do
    "$work/sing-box-bin" format -c "$config" > /dev/null
    jq '([.outbounds[]? | select(.type == "naive") | .tag]) as $gone
        | .outbounds |= map(select(.type != "naive") | if has("outbounds") then .outbounds -= $gone else . end | if .default as $d | $gone | index([$d]) then del(.default) else . end)' "$config" > "$work/config.json"
    "$work/sing-box-bin" check -c "$work/config.json"
done
