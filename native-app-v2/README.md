# VVVion Native 2.0.1 Connect Preview

A standalone Android app for `mobile/1`. It reuses the audited Connect
core and brand assets from the hybrid app without changing `android/`,
the hybrid package/signing or the website.

## Build and identity

- JDK 21 for Gradle/Lint (app bytecode remains Java 17), Gradle 9.5.0, Android SDK packages `platforms;android-37.1` and
  `build-tools;37.0.0`.
- Kotlin is pinned to 2.4.21 for the R8 bundled with AGP 9.3.1.
- Core versions are in `gradle/libs.versions.toml`: Kotlin 2.4.21, AGP 9.3.1,
  Compose BOM 2026.11.01, Material 3 1.5.0, Activity Compose 1.13.0.
- Compile SDK 37.1, target 37, min 26. ARM64 and ARMv7 only.
  Asset and code shrinking are enabled for preview and release.
- `./make-apk.sh --preview` creates a separately installable
  `space.vvvion.shell.preview.connect`. It is independently installable next to
  the earlier preview and Hybrid. It uses a test signature, not the original
  Native 1.0 release certificate.
- Production package is `space.vvvion.shell`, version 3 / 2.0.1. To install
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

## Design references

All six were reviewed as references, not executed or vendor-copied:

- [Androidify](https://android-developers.googleblog.com/2025/05/androidify-building-delightful-ui-with-compose.html): official Material 3 Expressive motion tokens; transition fallback when Android disables motion.
- [ExpressiveComposeUI](https://github.com/namhoangdev31/ExpressiveComposeUI): shaped active destinations and a floating dock concept; implemented with official Compose, no alpha dependency.
- [Android Ninja](https://github.com/Drjacky/claude-android-ninja): separated shell, presentation and testable chat parsing. Existing navigation stays simple; no dependency swap just for architecture.
- [Find Skill](https://raw.githubusercontent.com/analystacademy/claude-skills/main/find-skill/SKILL.md): used as a discovery/checklist reference; no marketplace scripts installed.
- [SSComposeCookBook](https://github.com/SimformSolutionsPvtLtd/SSComposeCookBook): sheet, entry, scrolling and screen state patterns; native components, not copied screenshot styling.
- [BaseAIProject](https://github.com/ImChabs/BaseAIProject): explicit verification, remaining gaps and handoff checklist.

The adaptive/round/themed launcher artwork is the original VVVion icon
from the Android app. Phone uses a floating dock, larger windows use a rail;
light, dark and AMOLED themes share typography and component geometry.

## Android screens

- Chat: typed Compose transcript, live delta-only SSE, model selector, stop,
  manual retry and one resumable transport retry. Local session draft/history
  is in memory; no token/response logs. The signed API uses host-scoped cookies.
  Finished messages support headings, lists, quotes, emphasis, links,
  scrollable tables, code, and copy. No generated HTML executes. Markdown
  image links open on demand; unsupported HTML/math is shown as source with
  a generic web-chat entry (not migration of the in-memory conversation).
- Connect: same pinned libbox and rules as Hybrid; native profile list and
  search, canonical subscription import, Android VPN consent, connect/stop,
  foreground notification and Quick Settings tile. The current mobile API
  does not send Connect credentials; open the subscription cabinet and import
  your VVVion link. Existing profiles are not moved between app packages.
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

## Build and verification

The Connect core and routing data are not bundled in Git. From the repository
root, use the toolchain pinned in `android/libbox.lock.json`, then build and
verify the core before packaging Native:

```bash
bash scripts/build-android-libbox.sh
(cd android/app/build/vpn && sha256sum --check libbox.sha256)
bash scripts/prepare-android-vpn-rules.sh
bash scripts/check-android-vpn-build.sh elf
cd native-app-v2
./make-apk.sh --preview
```

On a physical ARM device, install the preview next to the old APK. Open Connect,
import your own VVVion subscription, test consent and cancel, then connect to a
known node and check status, quick tile, stop, and airplane-mode recovery.
Test guest and signed-in chat on both origins, keyboard, copy, large font and
formatted output. Check home-screen icon in light, dark and themed modes.

## Deliberate limits

This is a native preview, not full parity with Hybrid. The mobile
server doesn't offer native image/file chat events, bank payments, SMS/push,
discussion thread reads, or virtual-stakes games. WorkManager offline
mutation queue, Room private offline snapshots, adaptive/Expressive motion
extras, full math/HTML rendering and native media attachments, Media3 audiobook controls, full locale coverage,
baseline profile, screenshots, and measured Macrobenchmark targets are not
claimed. Only chat strings are localized in EN/RU/KK in this preview.

Do not claim phone login/streaming or performance until testing an installed
APK on device. Try both hosts under the same-origin account flow, guest chat,
secure downloads, font scaling, TalkBack, and background/resume. Validate
`./gradlew :app:testDebugUnitTest :app:lintPreview :app:assemblePreview`
before shipping. Never replace a user's working app by uninstalling it merely
to test a differently signed APK.

GitHub Actions publishes the checked APK under **VVVion Native 2 preview**.
