# VVVion Native 2.0

A standalone Android app for `mobile/1`. It does not replace or change the
existing `android/` app, its VPN, package, signing key, or website.

## Build and identity

- JDK 17+, Gradle 9.5.0, Android SDK packages `platforms;android-37.1` and
  `build-tools;37.0.0`.
- Kotlin is pinned to 2.4.21 for the R8 bundled with AGP 9.3.1.
- Core versions are in `gradle/libs.versions.toml`: Kotlin 2.4.21, AGP 9.3.1,
  Compose BOM 2026.11.01, Material 3 1.5.0, Activity Compose 1.13.0.
- Compile SDK 37.1, target 37, min 26. No bundled native code.
  Asset and code shrinking are enabled for preview and release.
- `./make-apk.sh --preview` creates a separately installable
  `space.vvvion.shell.preview`. It is deliberately *not* an upgrade to 1.0.
- Production package is `space.vvvion.shell`, version 2 / 2.0.0. To install
  over Native 1.0, sign with **that app's original certificate**, not the
  Hybrid/Connect `space.vvvion.app` key. Provide `VV_NATIVE_KEYSTORE`,
  `VV_NATIVE_ALIAS`, `VV_NATIVE_STORE_PASSWORD`, `VV_NATIVE_KEY_PASSWORD`
  and independently verified `VV_NATIVE_SIGNER_SHA256` in a local secret
  environment, then run `./make-apk.sh`. Do not commit any signing files.
  The script refuses to deliver an APK with a different certificate.

The toolchain versions match the
[official AGP compatibility table](https://developer.android.com/build/releases/about-agp)
and [Compose requirements](https://developer.android.com/build/releases/compose).
No analytics, ads, payments, crypto integration, or external image tracking.

## Android screens

- Chat: typed Compose transcript, live delta-only SSE, model selector, stop,
  manual retry and one resumable transport retry. Local session draft/history
  is in memory; no token/response logs. The signed API uses host-scoped cookies.
- Feed: keyset pagination, actual counts, like and comment submission. Full
  discussion view remains a clearly labeled web fallback.
- Services: weather, exchange rates, calendar; use actual nullable API data.
- More: native Shop, Bank, Disk, Books and Connection/API, plus native Widgets
  in Apps. Bank and Shop are read-only; there are no purchase flows.
- Disk: read Directory/File API, bounded same-origin raster previews, Android
  system file picker for saving. Books display shelf/progress; the full reader
  uses the website because the mobile API only supplies shelf metadata.
- Main and mirror are explicit choices. WebView is opened only for login or an
  explicit unsupported-flow transition. HTTPS remains on the selected host.
- Public configuration and model data use disk ETag snapshots. Personal API
  data is not persisted; the session uses an in-memory sync bootstrap and
  server-provided cursor. Account/host changes clear scoped transient UI.
- Large-screen rail, phone bottom bar, three appearance modes plus system,
  app glyphs, native skeleton/empty/error states, limited spring transitions.

## Deliberate limits

This is a native preview, not completion of every roadmap item. The mobile
server doesn't offer native image/file chat events, bank payments, SMS/push,
discussion thread reads, or virtual-stakes games. WorkManager offline
mutation queue, Room private offline snapshots, adaptive/Expressive motion
extras, full Markdown engine, Media3 audiobook controls, full locale coverage,
baseline profile, screenshots, and measured Macrobenchmark targets are not
claimed. Only chat strings are localized in EN/RU/KK in this preview.

Do not claim phone login/streaming or performance until testing an installed
APK on device. Try both hosts under the same-origin account flow, guest chat,
secure downloads, font scaling, TalkBack, and background/resume. Validate
`./gradlew :app:testDebugUnitTest :app:lintPreview :app:assemblePreview`
before shipping. Never replace a user's working app by uninstalling it merely
to test a differently signed APK.
