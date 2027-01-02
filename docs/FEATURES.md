# scrIRC 0.4.1 — Screens and panels: what the UI consists of

This document is for people who see a screen but do not know where it lives in
the code: "I don't like this panel" → here is what it is made of and which
files/symbols are responsible. Paths are relative to the repository root; app
sources live in `app/src/main/kotlin/com/scrirc/app/`, engine sources in
`irc-engine/src/main/kotlin/com/scrirc/engine/`.

Every Kotlin file starts with a header describing its purpose, key symbols and
callers. A detailed "what you see on screen → file and symbol" map and string
tables are in [GUIDE.md](GUIDE.md) (currently in Russian). Russian version of
this document: [FEATURES.ru.md](FEATURES.ru.md).

---

## 1. First launch

### 1.1. Welcome screen
`ui/onboarding/WelcomeScreen.kt` → `WelcomeScreen`, `AnimateBlurBehind`, `TypewriterGreeting`.

- **Background** — the real system wallpaper: the `MainActivity` window is
  translucent with `windowShowWallpaper`, so the system draws the wallpaper
  (static or live) behind it.
- **Blur** — system cross-window blur over ~1.2 s (`FLAG_BLUR_BEHIND` +
  `blurBehindRadius`, Android 12+); animated dimming on Android 11.
- **Text** — typewriter: `Hello!` is erased, then `Привет!`, `你好！`, `Hallo!`,
  `مرحبا!` in sequence (Arabic is RTL with a blinking cursor).
- **Button** — round arrow button at the bottom; calls `onStart()`.

### 1.2. Onboarding wizard
`ui/onboarding/OnboardingFlow.kt` + `OnboardingViewModel.kt`; steps and state in
`OnboardingViewModel` (`OnboardingStep`: `WELCOME → LANGUAGE → IDENTITY → SERVERS → THEME`).

Shared step shell — `SetupPage`: title, progress "step N of M" (`step_of`),
content, bottom Back / Next buttons; system Back handled with `BackHandler`.

| Step | What is on screen | Where to change |
|---|---|---|
| LANGUAGE | 5 languages (ru, en-US, zh-CN, de, ar) as cards | `LanguagePage`, `AppLanguage` (`i18n/AppLanguage.kt`) |
| IDENTITY | nick field and optional real name | `IdentityPage`; validation `IrcNames.sanitizeNick` |
| SERVERS | presets (`irc.386.su` first, then Libera.Chat, OFTC, Rizon) + custom host | `ServersPage`, `SERVER_PRESETS` |
| THEME | theme "System / Light / Dark" + Material You toggle | `ThemePage`, `ui/theme/Theme.kt` |

When finished, `MainActivity` shows the messenger and starts `IrcService`.

---

## 2. Messenger shell

`ui/messenger/MessengerScreen.kt` → `MessengerScreen`; state —
`MessengerViewModel.kt`; shared elements — `Components.kt`.

### 2.1. Top bar (`MessengerTopBar`)
- left — app logo and the name `scrIRC`;
- right — **search** button (opens `TopSearchRow` below the bar with a close
  icon; the search is shared by Chats and Monitoring);
- right — **hamburger** menu: "Settings", "About", "Licenses".

### 2.2. Navigation
- **Compact layout (< 720dp)**: bottom `NavigationBar`, one screen at a time —
  Chats, Servers, Monitoring (`MessengerTab`), with an unread badge on Chats
  (`totalUnread`). An open chat replaces the whole `Scaffold`.
- **Wide layout (≥ 720dp)**: `NavigationRail` on the left, two panes in Chats
  (list + conversation); at ≥ 1000dp with the "Multi-chat" experiment — two chat
  panes side by side (`secondChat`, `openInMulti`).
- System Back (`BackHandler`) closes the keyboard first, then the chat/settings.

---

## 3. Chats tab

`ui/messenger/ChatListPane.kt` → `ChatListPane`, `ConversationRow`.

- **Chat row**: round avatar (`Avatar.kt` → `UserAvatar`), title
  (`conversation.title` or `target`), server/last message preview, time
  (`ui/common/Format.kt` → `formatTime`), server connection dot, unread badge.
- **Search** filters by title, server and last message; empty states —
  `EmptyState` (`chats_empty_*`, `chats_no_results`).
- **"Join channel" FAB** opens `JoinDialog`: server picker, channel or nick
  field, "Private chat" toggle. With the "Auto-add chats" experiment enabled,
  the dialog lists server channels (`LIST` via
  `MessengerViewModel.listChannels` → `IrcSessionManager.listChannels`).
- Chat removal (PART/KICK/JOIN refused) is handled via
  `IrcSessionManager.closedChats` and closes the pane.

---

## 4. Chat screen

`ui/messenger/ChatScreen.kt` → `ChatScreen` (`ChatDetail` in `MessengerScreen`),
`MessageItem`, `ChatInputRow`, `MessageActionsSheet`, `PinnedBar`; background —
`ChatBackground.kt` → `ChatBackground`, `LavaBlob`.

### 4.1. Header
Chat title, subtitle (channel topic / server / status), Back button (on compact
screens) and leave/close button (`confirmClose` → `AlertDialog` →
`MessengerViewModel.closeConversation`).

### 4.2. Message list
- `LazyColumn` from Room (`messagesFlow`), auto-scroll to the last message and
  when the keyboard opens (`imeBottom`).
- Own bubbles — `primaryContainer` on the right; others —
  `surfaceContainerHigh` on the left with nick in channels; every message has
  `UserAvatar` (background color by nick length), time, `MessageKind.ACTION` in
  italics, `MessageKind.NOTICE` centered.
- **Background** — a darkened surface with slow floating, colliding gradient
  blobs ("lava lamp"), animated in `ChatBackground.kt`.
- Above the timeline — `PinnedBar` with pinned messages (tap to jump).

### 4.3. Message actions
Long press → haptic → `MessageActionsSheet`:
- "Reply" (`canReply`) → `pendingReply`, inserts `@nick` into the input;
- "Pin / Unpin" → `MessengerViewModel.setPinned` →
  `ChatRepository.setPinned` (Room `pinnedAt`);
- "Delete for me" → confirmation → `MessengerViewModel.deleteMessage`.

### 4.4. Input
`ChatInputRow`: pill field, emoji button (`EmojiPickerPanel`, `QUICK_EMOJI`) and
send button. Slash commands are parsed by `ChatCommands.kt` →
`ChatCommands.parse` (`/join`, `/me`, `/leave`, `/msg`, `/query`, `/close`,
`/help`). Emoji are encoded by `ScrircEmoji.encode` into ASCII tags
`{[U+1F602]}` (`irc/ScrircEmoji.kt`) before sending and decoded back on receive.

### 4.5. Sounds
`irc/SoundPlayer.kt` → `SoundPlayer`, `SoundAttenuation`: `click.mp3` — sending,
`click_2.mp3` — incoming channel message, `yougotmail.mp3` — private message.
With "Noisy sounds" enabled, volume drops across a burst
100→99→96→85→67→40→23→12→0 % and resets after 3 s of silence.

---

## 5. Servers tab

`ui/messenger/ServersPane.kt` → `ServersPane`, `ServerCard`, `AddServerDialog`,
`EndpointDialog`.

- **Server card**: address, live state (`Probing`, `Connecting`,
  `Connected as nick`, `Reconnecting in N s`, `Failed`), reconnect / disconnect /
  delete actions.
- **Port probe failure**: per-attempt reasons are shown (localised
  `ProbeProblem`) plus a "Port and TLS" button → `EndpointDialog` (manual port +
  TLS, remembered per host in `SettingsRepository.saveManualEndpoint`).
- **Add server**: `AddServerDialog` — address (normalised by `HostFormat`) and
  optional password; with the server whitelist enabled, connections to unlisted
  hosts are blocked (`IrcSessionManager.hostAllowed`).

---

## 6. Monitoring tab

`ui/messenger/MonitorPane.kt` → `MonitorPane`, `MonitorCard`; data —
`data/ServerCatalog.kt` (`ServerCatalog`, `CatalogCategory`, `CatalogServer`);
probe — `irc/ServerMonitor.kt` → `ServerMonitor.check`.

- Catalog of 75 servers (`docs/chats.txt`) in five language categories (Russian,
  English US, Arabic, Chinese, German) with descriptions and a main channel.
- Live availability check: TLS 6697 → TCP 6667 via `EndpointProbe`, up to 10 in
  parallel, cached per host; card shows status and latency, "Add" button,
  refresh and search (shared search row under the top bar).
- While checking, a Material You "cookie" loader spins (`ui/common/CookieLoader.kt`
  → `CookieLoader`: 4 → 6 → 7 … → 12 sides, 0.7 s slow rotation, then 0.3 s
  acceleration and a new shape). The same loader is used in server cards, the
  join dialog and the chat list.

---

## 7. Settings, About, Licenses

### 7.1. Settings page
`ui/messenger/SettingsPane.kt` → `SettingsPane`, `EditProfileDialog`,
`AccentDialog`, `EncodingDialog`, `LanguageDialog`, `WhitelistDialog`. Opened
from the hamburger menu as a separate page with a Back button (not a tab).

- **Profile**: nick and real name.
- **Theme**: System / Light / Dark; Material You (Android 12+); static accent
  for Android 11 / Material You off — blue (default), green, orange, pink, purple
  (`AccentDialog`, `ui/theme/Color.kt`).
- **Language**: 5 locales; recreates the Activity (`i18n/AppLanguage.kt`).
- **Sounds**: "Noisy sounds" (`AppSettings.noisySounds`).
- **Message encoding**: UTF-8, Windows-1251, KOI8-R, CP866, ISO-8859-1; changing
  it reconnects active sessions (`data/MessageEncoding.kt`,
  `irc-engine/.../CharsetProxy.kt`).
- **Experiments (TEST)**: "Auto-change encoding"
  (`RussianEncodingDetector`), "Auto-add chats", "Multi-chat", "Server
  whitelist", "About", "Licenses".
- All strings live in `res/values*/strings.xml` (ru default, en, de, zh-rCN, ar).

### 7.2. Dialogs
- **About** (`MessengerScreen.kt` → `AboutDialog`) shows
  `BuildConfig.VERSION_NAME` (currently `0.4.1`) and the description from
  `settings_about_body`.
- **Licenses** (`ui/messenger/LicensesDialog.kt` → `LicensesDialog`,
  `LicenseTextDialog`, `licenseEntries`) reads texts from
  `app/src/main/assets/licenses/` (copies of `licenses/`); Markdown is rendered
  by `ui/common/Markdown.kt` (`MarkdownParser`) and `MarkdownText.kt`.
- **Confirmations**: leave/close chat, delete message, delete server.

---

## 8. Background and service

- `irc/IrcService.kt` — foreground service (`specialUse`) with a persistent
  notification: number of connected servers / "connecting…" / "no active
  connections". Starts once onboarding is complete and servers exist.
- `irc/IrcSessionManager.kt` — one `IrcCore` per server, routing engine events
  to Room and the UI, reconnecting, manual ports, passwords, whitelist, sounds
  and emoji.
- `irc/ScrircEmoji.kt`, `irc/ServerMonitor.kt`, `irc/SoundPlayer.kt` — app-level
  subsystems of the `irc/` layer.

---

## 9. Shared components and theming

| What | File / symbol |
|---|---|
| Material You theme, light/dark | `ui/theme/Theme.kt` → `ScrirTheme` |
| Static accents for Android 11 | `ui/theme/Color.kt` → `AccentSpec`, `AccentColor.spec()` |
| Google Sans Flex font | `ui/theme/Type.kt` → `ScrirTypography` |
| Cookie loader | `ui/common/CookieLoader.kt` |
| Markdown (licenses) | `ui/common/Markdown.kt`, `ui/common/MarkdownText.kt` |
| Time/format helpers | `ui/common/Format.kt` |
| System bar colors | `ui/common/SystemBarAppearance.kt` |
| Avatars | `ui/messenger/Avatar.kt` → `UserAvatar` |
| Shared empty states/dialogs | `ui/messenger/Components.kt` |
| Icons | `res/drawable/ic_*.xml` (Material Icons Outlined) |
| Launcher icon | `res/mipmap-*/ic_launcher*`, `res/drawable/ic_launcher_*`, source `irc-weave-icon.svg` |

---

## 10. Quick reference: "I don't like X → where to look"

| I don't like | Where to look |
|---|---|
| Top bar, logo, search, hamburger | `MessengerScreen.kt` → `MessengerTopBar`, `TopSearchRow`, `AboutDialog` |
| Bottom tabs / side rail | `MessengerScreen.kt` → `MessengerTab`, `NavigationBar`, `NavigationRail` |
| Chat list, previews, badges | `ChatListPane.kt` → `ChatListPane`, `ConversationRow` |
| Join channel dialog | `ChatListPane.kt` → `JoinDialog` |
| Bubbles, avatars, chat header | `ChatScreen.kt` → `MessageItem`, `ChatScreen`; `Avatar.kt` |
| Chat background | `ChatBackground.kt` → `ChatBackground`, `LavaBlob` |
| Input field, emoji, commands | `ChatScreen.kt` → `ChatInputRow`, `EmojiPickerPanel`; `ChatCommands.kt` |
| Actions sheet, pinned bar | `ChatScreen.kt` → `MessageActionsSheet`, `PinnedBar` |
| Server cards, manual port | `ServersPane.kt` → `ServerCard`, `EndpointDialog` |
| Server monitoring | `MonitorPane.kt`; `data/ServerCatalog.kt`; `irc/ServerMonitor.kt` |
| Settings, theme, accents, language | `SettingsPane.kt`; `ui/theme/*`; `i18n/AppLanguage.kt` |
| Licenses and About | `LicensesDialog.kt`, `AboutDialog`, `assets/licenses/` |
| Onboarding and welcome | `ui/onboarding/*` |
| Notification and background work | `irc/IrcService.kt`, `AndroidManifest.xml` |
| Emoji wire rendering | `irc/ScrircEmoji.kt` |
| Message sounds | `irc/SoundPlayer.kt`, `res/raw/` |
| Encodings and auto-detection | `data/MessageEncoding.kt`, `irc-engine/.../CharsetProxy.kt`, `RussianEncodingDetector.kt` |

If you only know the text on screen, find it in `res/values*/strings.xml` and
then look up the string key in [GUIDE.md §1.2](GUIDE.md).
