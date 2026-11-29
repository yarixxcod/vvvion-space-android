# VVVion Space Android 3.0.4 (20)

Package: `space.vvvion.app`; Android 7+ (API 24), compile/target SDK 36, Java 17, AGP 8.11.1, Gradle 8.13. The 3.1.0 (25) VPN build uses a pinned libbox toolchain. See [build](docs/BUILD-LIBBOX-RU.md) and [VPN behavior](docs/VPN-ANDROID-RU.md).

## Architecture

A native Java Android host reuses the existing React application over the canonical `https://vvvion.space` origin. Native modules provide Media3 background playback, notification channels/FCM, file capture/selection, Downloads/MediaStore, sharing, clipboard, haptics, widgets, back navigation, keyboard/insets, offline recovery and renderer recovery. Keeping these established modules avoids a Capacitor migration and preserves the site's cookie authentication and same-origin server functions. There is no parallel account, wallet or purchase database.

This is an **online hybrid**, not a fully offline SPA. The SSR HTML and APIs still come from the site. This standalone repository does not package a web-build snapshot; the existing site serves current web resources and the native static cache remains enabled. Shipping an APK does not deploy branch-only backend/UI features. Undeployed registration/gift changes require a separately verified site deployment; APK builds do not use Vercel build quota.

## Reproducible builds

Open `android/` in Android Studio, or from repository root:

```sh
cd android
./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Requires Java 17, Android SDK 36 and Build Tools 35.0.0. No npm, web source, production database credentials, Vercel build or database migrations are needed. Android Studio can create ignored `local.properties` for the SDK path. CI starts from a clean checkout and never reads a developer's generated web assets or private configuration.

Workflow: `.github/workflows/android-hybrid.yml`, limited to `uiux-polish-3.0.1`. Each run validates the Gradle Wrapper, runs native unit tests and Android lint, builds debug, verifies APK signatures and uploads named APKs/checksums and reports. TypeScript/web checks remain in the separate website repository. A second job installs the actual APK on an Android 16 emulator and checks launch, rotation, Home/relaunch and a fresh offline launch; it retains screenshots and crash logs. Without signing credentials it also compiles an unsigned release to exercise R8, but does not distribute that file as an installable release.

## Bundled site files (3.0.4)

`android/app/src/main/assets/www` holds the static files the site serves today: content-hashed build output (`/assets/*.js|css|woff2`), sound effects, persona art, icons and the Google Fonts subsets (cyrillic, cyrillic-ext, latin, latin-ext) the site's `<link>` asks for. They are **downloaded from production** by `tools/bundle_live.py` (never copied from a local build: a build of the web repository does not necessarily reproduce production hashes) and listed with size and SHA-256 in `www/manifest.json`.

* A file is served from the APK only for the **exact URL on `https://vvvion.space`** (no sub-domains, no query), GET only, never with `Authorization`. HTML, `/api` and anything personalised stay on the network. The only cross-origin exception is an exact-URL allow-list of the Google Fonts files.
* The same decision is used for page requests and for the site's service worker (`ServiceWorkerClient`), otherwise the worker would bypass the bundle.
* Content-hashed files are immutable. Non-hashed files (sounds, persona art, icons) are served from the APK and refreshed into the disk cache in the background.
* After a site redeploy new hashes are not in the APK: they come from the network and the disk cache, as before. Run `python3 tools/bundle_live.py` to refresh the bundle and `python3 tools/verify_bundle.py` to compare it byte-for-byte with the live site (exit code 1 = a hashed file is stale).
* `AssetPrefetch` is dormant until the site publishes `/app/assets.json` (see `docs/`), then it caches the listed files on Wi-Fi.

## Signing and push configuration

Configure repository Actions Secrets (never source files):

| Secret | Value |
| --- | --- |
| `VV_KEYSTORE_B64` | Base64 of the **original** release keystore |
| `VV_STORE_PASS` | Keystore password |
| `VV_KEY_ALIAS` | Original signing alias |
| `VV_KEY_PASS` | Key password |
| `VV_FIREBASE_JSON` | Firebase Android client configuration JSON for `space.vvvion.app` |

When all signing secrets exist, CI builds a signed release APK and AAB. Temporary keys/configuration are removed even on failure. Firebase is compiled only when its configuration is supplied; without it **remote push is unavailable**, while local notifications and other modules work. Server-side FCM credentials must also be configured on the existing server. Do not commit either Firebase config or server keys.

Keep the previous release signing key to update installed applications. A new key cannot update an existing installation signed with the old key. Debug builds also cannot update release installations; CI debug certificates may change between runners. Do not uninstall an app with unsynced local chats to work around a signature mismatch. No new release key was generated.

For verified App Links, deploy `/.well-known/assetlinks.json` on the site with package `space.vvvion.app` and the actual release SHA-256 signing certificate fingerprint. The manifest alone cannot verify domain ownership. Do not publish debug fingerprints as release fingerprints.

## Security boundaries

- Only exact canonical HTTPS origin, no userinfo, arbitrary ports or wildcard subdomains.
- Every privileged Java bridge call requires a 256-bit per-navigation capability injected into a top-frame closure. It is never a global JS property, logged or persisted; navigation rotates it. Cross-origin child frames cannot authorize native calls. Same-origin XSS remains a risk and must be prevented by the web application.
- No mixed content, cleartext HTTP, file access, SSL bypass or exported capture provider.
- The site's cookie session stays in the app-private WebView store; backups disabled. The native layer does not copy a bearer token into preferences or source. The existing web preview bearer/sessionStorage fallback is unchanged.
- Native media strips cookie/authorization headers at every redirect, and adds the session cookie only to canonical `/api/` requests. HTTPS downgrades rejected.
- Authenticated downloads use browser fetch/cookie policy, not Cookie headers forwarded through system download redirects. Blob chunks and full size are validated before publishing files; interrupted sinks are cleaned up.
- External links use an explicit scheme allowlist; `intent:` only accepts an HTTPS fallback, never arbitrary intent extras/components.
- Microphone permission is requested only for a trusted audio capture request. Camera capture uses the system camera app without broad camera/storage permissions.

## Device acceptance still required

A compiled APK and unit tests do not replace an Android device run. Test a release-signed build with a non-admin test account: registration → email code → personalization; login/relaunch/logout; model switching and streamed replies; microphone permission denial/grant; attachment/camera selection; file save/open; back closing sheets then navigation; IME in landscape and on a tablet; light/dark theme; airplane mode/reconnect; background playback; FCM notification on a stopped app; App Links verification; purchases, gift inventory/resale and admin wallet grant against an authorized test environment. Do not mutate real user balances for QA.
