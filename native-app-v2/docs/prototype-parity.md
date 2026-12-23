# VVVion Space Native: prototype design parity

Reference: owner-provided `VVVion-chat-prototype-v2.zip`, source CSS and all three 390×844 reference images. This ports the layout to Android Compose rather than changing the existing chat transport or loading the React demo at runtime.

- Dark state uses the exact prototype canvas, panel, user bubble, text, and accent tokens. The same assets supply the three model logos. Existing launcher drawable and package production identity are unchanged.
- Match the reference structure: compact intrinsic-width model pill with anchored chooser, centered orbit and four suggestions in two columns, bordered 82%-max user bubble, assistant provider line and full-width interactive progress card, transcript and copyable code, compact bordered composer, and three tabs. Feed, disk, player and settings remain reachable via Services → More.
- Actual clock and protocol state replace demo progress; no hidden reasoning or fake server actions are shown. Answer ratings currently mark UI state only. Attachments retain the existing web fallback. Markdown and the pre-existing privacy model remain intact.
- Read-only material/geometry verification against reference, Kotlin compilation, tests and signed preview build can be performed separately from screenshot/device testing. Expect system insets, text wrapping, and font scaling to differ by phone; verify those on a device.
- Fixture glyphs for DeepSeek, OpenAI and Anthropic are derived from the included LobeHub logos (MIT). The interface bundles Latin/Cyrillic subsets of Inter from Google Fonts (SIL OFL 1.1); copied notices are in application assets.
