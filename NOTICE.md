# Android distribution notices

VVVion Space Android uses GPL-3.0-or-later. The website and server are separate programs. The VVVion name and logo are trademarks and their inclusion does not grant trademark rights. Separately licensed assets retain their terms.

## sing-box

Copyright (C) 2022 by nekohasekai <contact-sagernet@sekai.icu>. GPL-3.0-or-later.
The pinned source and build inputs are in `android/libbox.lock.json` and `scripts/build-android-libbox.sh`.
The build uses [sing-box-lx](https://github.com/Leadaxe/sing-box-lx), a fork of sing-box under the same licence, which adds XHTTP, VLESS encryption, AmneziaWG 3 and TrustTunnel. Its submodules (sing-tun, gvisor, utls, wireguard-go, sing-quic) keep their own licences: GPL-3.0-or-later, Apache-2.0, BSD-3-Clause and MIT.
The Android build removes the default configuration-snapshot and stderr-to-report behavior.

Full additional term from the pinned upstream LICENSE:

> In addition, no derivative work may use the name or imply association
> with this application without prior consent.

The VPN shipped in this app is branded VVVion Connect. The upstream name is used for attribution.

## Other components

- Routing rules derived from [russia-v2ray-rules-dat](https://github.com/runetfreedom/russia-v2ray-rules-dat), GPL-3.0. Pinned binary-data revision and checksums appear in `android/rules.lock.json`. Review corresponding inputs and generation scripts against the publisher's source before release.
- OkHttp and Okio, [Apache-2.0](https://github.com/square/okhttp).
- AndroidX, including Media3 and WebKit, [Apache-2.0](https://github.com/androidx/media).
- Bundled web assets retain upstream notices. Review asset provenance and distribution rights before opening the repository.
- Optional Firebase dependencies and their terms need review for the combined signed distribution. The VPN development workflow builds without Firebase.
