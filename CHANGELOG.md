# Changelog

All notable changes to scrIRC. Format based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), versions follow
[Semantic Versioning](https://semver.org/). The public history starts with
0.4.0 — the first public release.

## [0.4.1] - 2027-01-02

Security and robustness release. Pre-release builds may ship only the clearly
named debug APK when release signing secrets are not configured; stable
releases require a real release keystore.

### Security

- **Server passwords**: encrypted at rest with AES-256-GCM via a
  non-exportable Android Keystore key (`PasswordCipher` /
  `AndroidKeystorePasswordCipher`); stored tokens are `host=v1:<ciphertext>`.
  Legacy Base64-url entries are still read and are re-encrypted at startup
  (`migrateLegacyPasswords`); unreadable entries are skipped without breaking
  other settings.
- **Backups disabled**: `android:allowBackup="false"` plus
  `data_extraction_rules.xml` / `backup_rules.xml` excluding all app data from
  cloud backup and device-to-device transfer.
- **Release signing**: release builds no longer fall back to the debug
  keystore and fail fast when `RELEASE_KEYSTORE_*` is missing. The release
  workflow refuses to publish a debug-signed APK as a stable release, verifies
  the certificate with `apksigner`, and supports pre-release tags (`v*-*`).
- **Release workflow injection**: release metadata (tag/version/flags) is
  validated against a strict allowlist and passed to shell steps through `env`
  variables instead of `${{ }}` string interpolation, so a crafted tag cannot
  inject commands into the release job.
- **CharsetProxy DoS**: relayed IRC lines are capped at 16 KiB; an oversized
  line closes the loopback connection instead of buffering without bound.

### Fixed

- **Reconnect consistency**: automatic reconnects after dropped connections
  and stuck handshakes now share one fresh-client path with backoff, stale
  timers cannot resurrect a disconnected session, and repeated drops are
  covered by regression tests.
- **Chat-state races**: conversation mutations from engine events, explicit
  join/open, sending and closing are serialized by a session-manager mutex;
  closing a chat leaves it and removes history atomically; late channel
  messages/JOIN events cannot recreate a closed channel chat, and sending no
  longer auto-creates channel conversations.

### Changed

- `versionName` 0.4.1 (`versionCode` 4); version strings in all five locales
  and project docs updated.

## [0.4.0] - 2027-01-01

First public release: an Android IRC client with a messenger-style Material You
UI, a standalone Kotlin IRC engine, multiple simultaneous servers, local history
and first-run onboarding.

### Added

- **Android app (`:app`)**: Kotlin, Jetpack Compose, Material You; `minSdk 30`,
  `targetSdk 37` (Android 11–17); adaptive layout for phones, tablets and
  GoogleBook OS (keyboard/mouse and freeform windows).
- **IRC engine (`:irc-engine`)**: KICL 9.0.0 behind the high-level `IrcCore`
  facade, pure Kotlin/JVM with no Android dependencies:
  - port-less connection probing TLS 6697 → TCP 6667 with structured
    `NeedsManualEndpoint(attempts)` and localisable `ProbeProblem` reasons;
  - typed domain events (`Message`, `Notice`, `Joined`, `Parted`, `Kicked`,
    `Quit`, `NickChanged`, `TopicChanged`, `Invited`, `MembersUpdated`,
    `NickRejected`, `ServerError`, `JoinFailed`, `Registered`, `ConnectionLost`)
    and `ConnectionState` flow;
  - auto-reconnect with exponential backoff (2 s → 5 min, up to 12 attempts),
    automatic rejoin of desired channels, stop on fatal errors
    (464/465/466) or explicit `disconnect()`;
  - handshake watchdog (15 s dial, 20 s registration) with fresh-client
    redial for stuck KICL connections;
  - high-level helpers: `join("channel")` → `#channel` per `CHANTYPES`,
    `say`, `action`, `leave`, `listChannels`, nick/channel sanitisation and
    long-line splitting (`IrcNames`);
  - legacy encodings via loopback `CharsetProxy` (Windows-1251, KOI8-R, CP866,
    ISO-8859-1) with TLS hostname verification, plus per-line Russian
    auto-detection (`RussianEncodingDetector`).
- **First-run onboarding**:
  - welcome screen with the real system wallpaper behind a translucent window,
    1.2 s cross-window blur (animated dimming on Android 11) and a typewriter
    greeting in five languages (ru, en-US, zh-CN, de, ar-RTL);
  - wizard steps: interface language, nick/real name, server presets
    (`irc.386.su` first, then Libera.Chat, OFTC, Rizon, custom host), theme and
    Material You toggle.
- **Localisation**: five UI languages — Russian (default), English, German,
  Simplified Chinese, Arabic with RTL (`values*`/`strings.xml`).
- **Messenger shell**:
  - top bar with logo, app name, search button (shared search row for Chats and
    Monitoring) and hamburger menu: Settings, About, Licenses;
  - compact layout with bottom navigation (Chats / Servers / Monitoring),
    wide layout (≥ 720dp) with `NavigationRail` and two panes, multi-chat
    experiment on ≥ 1000dp.
- **Chats and chat screen**:
  - chat list with avatars, server connection indicator, last message preview,
    time, unread badges, search and "Join channel" dialog (with optional `LIST`
    channel picker);
  - message bubbles, user avatars (color by nick length), topics, CTCP actions,
    system notices, leave/close confirmation;
  - lava-lamp chat background with slowly floating gradient blobs;
  - long-press message actions: Reply (`@nick`), Pin / Unpin (pinned bar),
    Delete for me; Room migration adds `messages.pinnedAt`;
  - input pill with quick emoji panel, slash commands (`/join`, `/me`,
    `/leave`, `/msg`, `/query`, `/close`, `/help`);
  - scrIRC emoji wire tags: 😂 (U+1F602) → `{[U+1F602]}` per code point,
    decoded back on receive, surviving legacy IRC encodings;
  - message sounds (`click`, `click_2`, `yougotmail`) with "Noisy sounds"
    attenuation (100→99→96→85→67→40→23→12→0 %, reset after 3 s of silence).
- **Multi-server support**:
  - `IrcSessionManager` with one `IrcCore` per configured server, routing engine
    events to Room and UI, passwords per server, manual port/TLS overrides per
    host, reconnect and channel restoration;
  - `IrcService` foreground service (`specialUse`) with persistent notification
    and `POST_NOTIFICATIONS` handling;
  - server whitelist (parental control) experiment.
- **Server monitoring**:
  - bundled catalog of 75 servers (`docs/chats.txt`, `ServerCatalog.kt`) across
    five language categories with descriptions and main channels;
  - live availability probe TLS 6697 → TCP 6667 (up to 10 in parallel, cached
    per host), latency, add-to-servers, refresh and search;
  - Material You "cookie" loader (4→6→7…→12 sides, 0.7 s slow rotation + 0.3 s
    acceleration) used in monitoring, servers, join dialog and chat list.
- **Servers tab**: cards with live state, reconnect/disconnect/delete, adding
  servers with optional password, manual port + TLS dialog after probe failure.
- **Settings**: profile, theme (System / Light / Dark), Material You toggle,
  static accent palette for Android 11 / Material You off (blue, green, orange,
  pink, purple), language switch, Noisy sounds, message encoding, experiments
  (auto-change encoding, auto-add chats, multi-chat, server whitelist), About
  and in-app Markdown licenses viewer.
- **Storage**: Room 2.8.5 + KSP (`scrirc.db`, conversations and messages,
  unread counters, open channels restoration) and DataStore preferences.
- **Design and resources**: Google Sans Flex (OFL-1.1), Material Icons Outlined,
  adaptive "woven channel" launcher icon with monochrome variant, `appCategory="social"`,
  Russian/English/German/Chinese/Arabic strings, R8 keep rules for KICL and
  MBassador.
- **Documentation and source docs**:
  - `README.md`, `CHANGELOG.md`, `docs/FEATURES.md` in English with Russian
    versions (`README.ru.md`, `CHANGELOG.ru.md`, `docs/FEATURES.ru.md`);
  - `docs/GUIDE.md` — code map "what you see on screen → file and symbol";
  - `docs/chats.txt`, `docs/design-notes.md`, `THIRD_PARTY_NOTICES.md`,
    `licenses/`;
  - file headers and KDoc comments across all Kotlin sources (in Russian, with
    an English note at the top of files recommending an LLM with code context
    instead of Google Translate);
  - README disclosure that LLM models were used in the project.
- **Tests**: 48 JVM/Android unit tests covering the engine, emoji tags, sound
  attenuation, Markdown/licenses, chat commands, onboarding and watchdog.
