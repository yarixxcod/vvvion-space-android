#!/usr/bin/env bash
# GitHub's runner can ship an SDK manager too old to recognize minor API levels.
set -euo pipefail
: "${ANDROID_HOME:?Use an Android runner with an SDK and accepted licenses}"
test -s "$ANDROID_HOME/licenses/android-sdk-license"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
base=https://dl.google.com/android/repository
download() { curl --fail --silent --show-error --retry 3 --max-time 120 --proto '=https' -o "$1" "$base/$1"; }
download platform-37.1_r01.zip
download build-tools_r37_linux.zip
sha256sum --check <<'HASHES'
cadf0a541847820ea3d8ffc5c192562a18376cf9ba510bf9659c772f9a442184  platform-37.1_r01.zip
01af179347cbcd9c208b7f8171f7b21f6dd1d2f85bcd15e88caa51d5d7b86060  build-tools_r37_linux.zip
HASHES
download repository2-3.xml
mkdir -p "$ANDROID_HOME/platforms/android-37.1" "$ANDROID_HOME/build-tools/37.0.0"
unzip -q platform-37.1_r01.zip
unzip -q build-tools_r37_linux.zip
cp -a android-37.1/. "$ANDROID_HOME/platforms/android-37.1/"
cp -a android-37.0/. "$ANDROID_HOME/build-tools/37.0.0/"
python3 - <<'PY'
from pathlib import Path
import copy
import os
import xml.etree.ElementTree as ET

sdk = Path(os.environ["ANDROID_HOME"])
upstream = ET.parse("repository2-3.xml").getroot()
license_entry = upstream.find("license[@id='android-sdk-license']")
assert license_entry is not None
for name, revision in (("platforms;android-37.1", ("1",)), ("build-tools;37.0.0", ("37", "0", "0"))):
    package = upstream.find(f"remotePackage[@path='{name}']")
    assert package is not None and tuple(x.text for x in package.find("revision")) == revision
    root = ET.Element("repo:repository", {
        "xmlns:repo": "http://schemas.android.com/repository/android/common/02",
        "xmlns:sdk": "http://schemas.android.com/sdk/android/repo/repository2/03",
        "xmlns:generic": "http://schemas.android.com/repository/android/generic/02",
    })
    root.append(copy.deepcopy(license_entry))
    local = ET.SubElement(root, "localPackage", path=name)
    for tag in ("type-details", "revision", "display-name", "uses-license"):
        node = package.find(tag)
        assert node is not None
        local.append(copy.deepcopy(node))
    dest = sdk.joinpath(*name.split(";"), "package.xml")
    ET.ElementTree(root).write(dest, encoding="utf-8", xml_declaration=True)
PY
