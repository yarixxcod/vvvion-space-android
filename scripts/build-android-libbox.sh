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
unset GOBIN
export PATH="$(go env GOPATH)/bin:$PATH"
go install "github.com/sagernet/gomobile/cmd/gomobile@$gomobile" "github.com/sagernet/gomobile/cmd/gobind@$gomobile"
gomobile init

git clone -q --depth 1 --branch "$tag" https://github.com/SagerNet/sing-box.git "$work/sing-box"
test "$(git -C "$work/sing-box" rev-parse HEAD)" = "$revision"
# The stock SDK persists config snapshots and redirects stderr to a crash report.
# VVVion supplies credentials inside the in-memory config and disables both facilities.
python3 - "$work/sing-box/experimental/libbox" <<'PYTHON'
import sys
from pathlib import Path

root = Path(sys.argv[1])
edits = {
    "command_server.go": (
        '\tsaveConfigSnapshot(configContent)\n\tif s.powerManager.Recorder() != nil {\n'
        '\t\tcopyConfigSnapshot(filepath.Join(sWorkingPath, powerreport.DraftDirectoryName))\n\t}\n',
        "",
    ),
    "setup.go": (
        '\terr := redirectStderr(filepath.Join(sWorkingPath, "CrashReport-"+sCrashReportSource+".log"))\n'
        '\tsavePlatformSnapshot()\n\treturn err',
        '\treturn nil',
    ),
}
for name, (old, new) in edits.items():
    file = root / name
    text = file.read_text()
    if text.count(old) != 1:
        raise SystemExit(f"Unexpected libbox source: {name}")
    if name == "setup.go":
        text = text.replace('\t"path/filepath"\n', "")
    file.write_text(text.replace(old, new))
PYTHON
# Hysteria2 pinSHA256 needs tls.certificate_sha256, backported from sing-box 1.15.
python3 "$root/scripts/sing-box-certificate-sha256.py" "$work/sing-box"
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
