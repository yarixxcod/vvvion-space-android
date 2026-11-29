#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
lock="$root/android/libbox.lock.json"
tag="$(jq -er .tag "$lock")"
revision="$(jq -er .commit "$lock")"
ndk="$(jq -er .ndk "$lock")"
gomobile="$(jq -er .gomobile "$lock")"
platforms="$(jq -er .platforms "$lock")"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
test "$(go env GOVERSION)" = "go$(jq -er .go "$lock")"
export ANDROID_NDK_HOME="${ANDROID_HOME:?}/ndk/$ndk"
test -f "$ANDROID_NDK_HOME/source.properties"
export GOBIN="$work/bin"
export PATH="$GOBIN:$PATH"
go install "github.com/sagernet/gomobile/cmd/gomobile@$gomobile" "github.com/sagernet/gomobile/cmd/gobind@$gomobile"
gomobile init

git clone -q --depth 1 --branch "$tag" https://github.com/SagerNet/sing-box.git "$work/sing-box"
test "$(git -C "$work/sing-box" rev-parse HEAD)" = "$revision"
(
    cd "$work/sing-box"
    go run ./cmd/internal/build_libbox -target android -platform "$platforms"
)
target="$root/android/app/build/vpn"
mkdir -p "$target"
cp "$work/sing-box/libbox.aar" "$target/libbox.aar"
(
    cd "$target"
    sha256sum libbox.aar > libbox.sha256
)
cp "$lock" "$target/libbox.lock.json"
