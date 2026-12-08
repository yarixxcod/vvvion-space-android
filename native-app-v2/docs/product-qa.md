# VVVion Native: chat, Connect and files

- Separate preview package `space.vvvion.shell.preview.product`; the production application ID, signing configuration and version remain unchanged. Install alongside earlier previews instead of deleting them.
- The app shell uses four tabs (Chat, Feed, Connect, More). Services remains under More. The phone dock goes away when typing. Keep `fontScale=2`, cutouts and reduced motion in user testing.
- The canonical account page is native. Actual password/CAPTCHA continuation opens in the embedded same-origin secure page. `/login?region=main` uses the website's documented region opt-out: the former URL could redirect to the official mirror, which the app's strict origin policy blocked. Loading, error and retry states make such failures visible. No credentials or session cookies are forwarded to the mirror.
- [Canonical Connect API contract](https://github.com/yarixxcod/vvvion-space/blob/b2d1682442c68b57b1bb466890e12fc06dcd9af6/docs/mobile-connect-v1.md). Verify the actual site deploy and Caddy TLS trust before reporting automatic account import live. New Android API transport keeps canonical cookies scoped, never follows redirects for Connect, and does not auto-start the VPN.
- The React/Tailwind design prototype is a separate offline/demo deliverable. It does not call production or replace the Compose app.

## Device smoke to run

1. Dark and light theme: model picker, neutral user bubble, real loading→streaming status. Open keyboard in portrait and landscape; confirm tabs hide and the 48dp target is tappable.
2. While a long answer is streaming, scroll up and ensure it stays put. Press the down button; then rotate during a long reply and again with a draft.
3. Main login from a region that normally uses the mirror: embedded login stays on canonical host, expected CAPTCHA appears. Sign in, reopen Account, sign out; last owner's transcript and Connect state must not return. Network errors should display Retry.
4. Confirm Connect manual import remains available. With an active canonical subscription verify plan, servers and quota, consent then connect. Check fresh config, account switch/log-out, expiration and manual disconnection.
5. Disk/MEGA: text, images, PDFs, video/audio, unknown MIME, over-size docs, permissions and repeated open/close. Confirm playback stops or releases cleanly and saving still goes to the selected location.

Do not count emulator/real device or live VPN/credential sign-in as verified until exercised on those surfaces.

## Media scope

- Disk: native preview for safe raster images, PDF and bounded UTF-8 excerpts (including Markdown as text); open or save other types through Android. No in-app Office editing.
- MegaDisk: native preview/save when opened with an authenticated owned-file link on the selected origin; folder listing remains on the site until a stable mobile list endpoint exists.
- Player: foreground playback of known Disk audio and explicitly selected local audio, not the web music catalog or a background music service.
