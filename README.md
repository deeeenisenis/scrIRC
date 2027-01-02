<p align="center">
  <img src="irc-weave-icon.svg" alt="scrIRC logo" width="160">
</p>

<h1 align="center">scrIRC (simIRC)</h1>

LLM models were used in this project.

By sim(ple)IRC we mean an internal fork of an earlier version of scrIRC that was later rebranded back to scrIRC. Some contributors left when this happened, but they still did their part. And no, sim(ple)IRC doesn't mean https://github.com/jhuckaby/simpleirc.

An IRC messenger client for Android: Kotlin, Jetpack Compose, Material You.
Runs on phones, tablets and GoogleBook OS (adaptive layout, keyboard/mouse and
freeform window support), API 30–37 (Android 11–17).

Project license: MIT (© 2026 scrIRC and SimpleIRC contributors, see `LICENSE`).
Third-party components are listed in `THIRD_PARTY_NOTICES.md`; full license texts
live in `licenses/` (`google-sans/`, `material-icons/`, `kicl/`).

Other languages: [Русский](README.ru.md)

## Structure

| Module | Purpose |
|---|---|
| `:app` | Android app: Compose UI, themes, storage, foreground service |
| `:irc-engine` | Pure Kotlin/JVM IRC engine (KICL 9.0.0) behind the `IrcCore` facade |

The engine has no Android dependencies and is tested on the JVM with plain JUnit
tests against a fake local IRC server.

## Engine (`:irc-engine`)

```kotlin
val core: IrcCore = KiclIrcCore()
core.connect(ServerProfile(host = "irc.example.org", nick = "denis"))
// no port: first TLS 6697, then plain TCP 6667;
// if both fail — ConnectResult.NeedsManualEndpoint(attempts)

// Or connect to an IRC-over-WebSocket endpoint:
core.connect(
  ServerProfile(host = "irc.example.org", nick = "denis"),
  Endpoint("irc.example.org", 443, tls = true, webSocketUrl = "wss://irc.example.org/irc"),
)

core.join("channel")               // → "#channel" (or "&..." per CHANTYPES from 005)
core.say("#channel", "hello")      // CR/LF sanitisation, long-line splitting
core.action("#channel", "waves")   // CTCP ACTION (/me)
core.leave("#channel", "bye")
core.disconnect()
```

- `state: StateFlow<ConnectionState>` — `Idle`, `Probing`, `Connecting`,
  `Connected`, `Reconnecting`, `Failed` (with structured probe attempts),
  `Disconnected`.
- `events: Flow<IrcEvent>` — domain events: `Message`, `Notice`, `Joined`,
  `Parted`, `Kicked`, `Quit`, `NickChanged`, `TopicChanged`, `Invited`,
  `MembersUpdated`, `NickRejected`, `ServerError`, `JoinFailed`, `Registered`,
  `ConnectionLost`. KICL types never leak out of the engine.
- Auto-reconnect with exponential backoff (2 s → … → 5 min, up to 12 attempts)
  and automatic rejoin of desired channels after reconnecting. Fatal registration
  errors (464/465/466) and `disconnect()` disable reconnecting.
- Probe errors are structured (`ProbeProblem`) so the UI can localise them via
  `strings.xml`.
- Add a full `ws://` or `wss://` URL, including its path and query, to connect
  to an IRC-over-WebSocket endpoint. `wss://` validates the TLS certificate
  and hostname; IRC lines are carried as UTF-8 WebSocket text messages (legacy
  wire encodings apply only to raw TCP/TLS connections).
- Message encoding is set in `ServerProfile.charset` (UTF-8 by default). KICL
  only speaks UTF-8, so for legacy encodings (Windows-1251, KOI8-R, CP866,
  ISO-8859-1) the engine starts a local `CharsetProxy`: KICL connects to a
  loopback port and the proxy transcodes lines both ways while keeping TLS to
  the real server (with hostname verification). Unrepresentable characters are
  replaced with `?` when sending.

## Building

Requires JDK 17+ (Android Studio's bundled JBR 25 works) and Android SDK with
platform API 37.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :irc-engine:test          # JVM engine tests
.\gradlew.bat :app:assembleDebug        # debug APK
```

Full check (engine tests, app unit tests, debug APK):

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :irc-engine:test --console=plain
```

## First launch (onboarding)

Implemented in `:app` (`ui/onboarding`, `MainActivity`):

1. **Welcome screen** — the user's real wallpaper. Starting with Android 14,
   apps cannot read the wallpaper bitmap (`WallpaperManager.getDrawable()` throws
   `SecurityException`), so the `MainActivity` window is translucent with
   `windowShowWallpaper`: the wallpaper (static or live) is drawn behind it by
   the system itself. It blurs over 1.2 s with system cross-window blur
   (`FLAG_BLUR_BEHIND` + `blurBehindRadius`, Android 12+; animated dimming on
   Android 11). On top, a typewriter types `Hello!`, erases it, then cycles
   through `Привет!`, `你好！`, `Hallo!`, `مرحبا!` (Arabic is RTL, with a blinking
   cursor on pauses). A round arrow button starts onboarding.
2. **Interface language** — Русский, English (US), 简体中文, Deutsch, العربية.
   Applied immediately (Activity recreation with the chosen locale, RTL for
   Arabic); stored in SharedPreferences and read in `attachBaseContext`.
3. **Who are you** — nick (validated via `IrcNames.sanitizeNick`) and optional
   real name.
4. **Servers** — presets: `irc.386.su` (works in Russia), Libera.Chat, OFTC,
   Rizon, plus a custom host or full `ws://` / `wss://` URL (with path and query).
5. **Appearance** — theme (system / light / dark) and Material You wallpaper
   colors toggle (unavailable on Android 11).
6. **Done** — opens the messenger (see below).

Settings are stored in DataStore (`SettingsRepository`: profile, servers,
WebSocket URLs, manual port/TLS, server passwords, theme, dynamic colors, message encoding);
UI strings live in `res/values` (Russian, default), `values-en`,
`values-zh-rCN`, `values-de`, `values-ar`. Icons come from Material Icons
Outlined (`material-design-icons-4.0.0`).

## Messenger

After onboarding, `IrcSessionManager` (`app/irc/IrcSessionManager.kt`) keeps one
`IrcCore` per configured server:

- `Registered` marks a server as connected; channels open before a restart are
  rejoined automatically (`ChatRepository.joinedChannels`).
- Engine events (`Message`, `Notice`, `Joined`, `Parted`, `Kicked`,
  `TopicChanged`, `NickChanged`, `ServerError`, `JoinFailed`) are stored in Room
  (`conversations` + `messages`); unread counters only count chats that are not
  currently open on screen. Own private messages are stored optimistically
  (KICL does not echo outgoing PMs).
- `IrcService` is a foreground service with type `specialUse` and a persistent
  notification (number of connected servers / "connecting…" / "no active
  connections"). It starts once onboarding is complete and servers exist; stops
  when the server list is empty. On Android 13+ `POST_NOTIFICATIONS` is
  requested.

UI (`app/ui/messenger`):

- **Adaptive layout**: compact windows use a bottom `NavigationBar`
  (Chats / Servers / Monitoring) and a single pane (an open chat takes the whole
  screen); wide windows (≥ 720dp) use a `NavigationRail` and two panes in Chats
  (list + conversation).
- **Top bar and menu**: app logo and "scrIRC" on the left; on the right a search
  button (opens a search row below the bar, shared between Chats and Monitoring)
  and a hamburger menu with "Settings", "About", "Licenses". Settings open as a
  separate page with a Back button rather than a tab.
- **Chats**: list with avatars, server connection dot, last message preview,
  time and unread badge; search by title, server and last message; extended
  "Join channel" FAB.
- **Join channel**: dialog with server picker, channel/nick field and "Private
  chat" toggle. A bare channel name becomes `#name` (or another prefix from
  `CHANTYPES` in 005) inside the engine.
- **Chat**: message bubbles (own — `primaryContainer` on the right, others —
  `surfaceContainerHigh` on the left with nick in channels), round avatar with
  the nick's first letter at every message (background by nick length: 1 — red,
  2 — orange, 3 — yellow, 4 — green, 5 — blue, 6 — indigo, 7 — purple, then
  cycles), CTCP actions in italics, system notices centered, topic in the
  subtitle, leave/close confirmation. Chat background is a darkened surface with
  slow floating, colliding gradient blobs ("lava lamp", `ChatBackground.kt`).
  Long-pressing a message opens an actions sheet: "Reply" (inserts `@nick` into
  the input), "Pin / Unpin" (pinned bar above the timeline), "Delete for me".
  The input is a pill with an emoji button (quick emoji panel) and send button;
  slash commands `/join #channel`, `/me text`, `/leave`, `/msg nick text`,
  `/query nick`, `/close`, `/help` are supported. Emoji travel over IRC as
  scrIRC ASCII wire tags: 😂 (U+1F602) → `{[U+1F602]}` (`ScrircEmoji`; outgoing
  text is encoded, incoming tags decoded into real emoji), so they survive legacy
  encodings like CP1251. Sounds (`res/raw/`): `click.mp3` — sending your own
  message, `click_2.mp3` — incoming channel message, `yougotmail.mp3` — private
  message; with "Noisy sounds" enabled, volume attenuates during message floods.
- **Server monitoring**: a catalog of 75 servers (`docs/chats.txt`,
  `ServerCatalog.kt`) across five language categories (Russian, English US,
  Arabic, Chinese, German) with descriptions and a main channel; live
  availability check TLS 6697 → TCP 6667 (up to 10 in parallel, cached per host),
  status/latency, "Add" button for the server list, refresh and search. While
  checking, a Material You "cookie" loader spins (`CookieLoader`: 4 → 6 → 7 … →
  12 sides; 0.7 s slow rotation, then 0.3 s fast acceleration and the next
  shape). The same loader is used in server cards, the join dialog and the chat
  list.
- **Engine and manual port**: KICL has no handshake timeout, so `KiclIrcCore`
  runs a dial/registration watchdog (15 s for TCP/TLS, 20 s for registration),
  shuts down a stuck client and redials with a fresh instance; KICL transport
  exceptions are included in the timeout reason.
- **Servers**: one card per server with live state (`Probing`, `Connecting`,
  `Connected as nick`, `Reconnecting in N s`, `Failed`) and reconnect /
  disconnect / delete actions. When automatic port selection fails, per-attempt
  reasons (localised `ProbeProblem`) and a "Port and TLS" button are shown —
  manual port + TLS is remembered per host. Adding a server takes an address
  (normalised by `HostFormat`) and an optional password.
- **Settings**: profile (nick + real name), theme (System / Light / Dark),
  Material You toggle and a static accent color for Android 11 / Material You
  off (blue default, green, orange, pink, purple), interface language switch
  (Activity recreation), "Noisy sounds" (`Make them stop!` — attenuates message
  sound during floods: 100, 99, 96, 85, 67, 40, 23, 12, 0 % resetting after 3 s
  of silence), message encoding (UTF-8, Windows-1251, KOI8-R, CP866,
  ISO-8859-1; changing it reconnects active sessions), experimental features
  (TEST): "Auto-change encoding" (per-line UTF-8 / CP1251 / KOI8-R / CP866
  detection for Russian), "Auto-add chats" (server channel list via `LIST` in
  the join dialog), "Multi-chat" (two chats side by side on wide screens
  ≥ 1000dp), "Server whitelist" (parental control: connect only to listed
  hosts), "About" and "Licenses" (in-app viewer for bundled license texts from
  `assets/licenses/`).
- **Icon and category**: adaptive "woven channel" launcher icon
  (`drawable/ic_launcher_*`, monochrome version for Android 13+ themed icons,
  source `irc-weave-icon.svg`), raster PNGs for older launchers;
  `android:appCategory="social"` in the manifest so launchers (including
  LineageOS PC) group scrIRC under "Social & communication" instead of "Other".
- **Keyboard**: screens use `Scaffold(contentWindowInsets = WindowInsets.safeDrawing)`
  without extra `imePadding()`/`navigationBarsPadding()` — the IME inset is
  applied exactly once.
- **R8**: `app/proguard-rules.pro` keeps KICL, MBassador and `@Handler` methods
  (currently `isMinifyEnabled = false`; rules are ready to enable).

## Documentation

- `README.ru.md` — this README in Russian.
- `docs/FEATURES.md` — screen and panel anatomy: what each screen consists of
  and where to change what ([Russian version](docs/FEATURES.ru.md)).
- `docs/GUIDE.md` — detailed code map "what you see on screen → file and symbol",
  features, storage, engine, tests and build (currently in Russian).
- `CHANGELOG.md` — release notes, starting with 0.4.0 ([Russian version](CHANGELOG.ru.md)).
- `docs/chats.txt` — source server catalog for the Monitoring tab (synchronised
  with `ServerCatalog.kt`).
- `docs/design-notes.md` — original first-launch design notes (Russian).

Source code notes:

- Every Kotlin file starts with a header describing its purpose, key symbols and
  callers; functions and composable screens have KDoc comments.
- Comments in the source code are in Russian. Files containing Russian comments
  start with an English note suggesting an LLM with code context for translation
  instead of Google Translate.
