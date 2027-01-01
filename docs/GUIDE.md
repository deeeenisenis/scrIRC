> **Note:** This guide is written in Russian. Please do not use Google
> Translate; ask an LLM to translate the sections you need together with the
> code context.

# scrIRC 0.4.0 — руководство по функциям и карта кода

Этот документ отвечает на вопрос «что отвечает за эту штуку?» за несколько секунд.
Сначала идёт **быстрый поиск** (таблица «видишь на экране → файл и символ»), затем —
подробная карта экранов, фич, движка, хранения, тестов и сборки.

- Версия приложения: `0.4.0` (`versionCode = 3`) — задаётся в `app/build.gradle.kts`,
  в «О приложении» подставляется `BuildConfig.VERSION_NAME`.
- Все пути ниже — от корня репозитория.
- Исходники приложения: `app/src/main/kotlin/com/scrirc/app/`.
- Движок IRC: `irc-engine/src/main/kotlin/com/scrirc/engine/`.
- Строки интерфейса: `app/src/main/res/values*/strings.xml` (русский — основной).

---

## 1. Найти за секунды

### 1.1. По тому, что видно на экране

| Видишь / ищешь (синонимы) | Куда смотреть |
|---|---|
| **Верхняя панель**, шапка, логотип, название, кнопка поиска, гамбургер | `ui/messenger/MessengerScreen.kt` → `MessengerTopBar` |
| **Гамбургер-меню** («Настройка», «О приложении», «Лицензии») | `MessengerScreen.kt` → `MessengerTopBar` (`DropdownMenu`), `AboutDialog`, `LicensesDialog` |
| **Строка поиска** под шапкой, крестик очистки/закрытия | `MessengerScreen.kt` → `TopSearchRow`, `searchVisible`, `searchQuery` |
| **Нижняя навигация / панель задач / таббар** (Чаты · Серверы · Мониторинг, бейдж непрочитанных) | `MessengerScreen.kt` → `MessengerTab`, `NavigationBar`, `NavTabIcon`, `totalUnread`; строки `tab_*` |
| **Боковая навигация** (рельса на планшете) | `MessengerScreen.kt` → `NavigationRail` в ветке `expanded` (ширина ≥ 720dp) |
| **«Чаты»**: список, превью последнего сообщения, время, счётчик непрочитанных | `ui/messenger/ChatListPane.kt` → `ChatListPane`, `ConversationRow`; `ui/common/Format.kt` → `formatTime` |
| **«Чаты»**: пустой список / «ничего не найдено» | `ChatListPane.kt` (`chats_empty_*`, `chats_no_results`) + `ui/messenger/Components.kt` → `EmptyState` |
| **FAB «Войти в канал»** и диалог входа | `ChatListPane.kt` → `JoinDialog` |
| **Список каналов сервера в диалоге входа** (эксперимент «Авто-добавление чатов», `/LIST`) | `ChatListPane.kt` → `JoinDialog` (блок `settings.autoJoinChats`); `MessengerViewModel.kt` → `listChannels`; `IrcSessionManager.kt` → `listChannels` |
| **Чат**: пузыри, ник, аватарка, время, системные notice, CTCP-действия курсивом | `ui/messenger/ChatScreen.kt` → `ChatScreen`, `MessageItem`; `ui/messenger/Avatar.kt` → `UserAvatar` |
| **Фон чата** (тёмная лава/пятна) | `ui/messenger/ChatBackground.kt` → `ChatBackground`, `LavaBlob`, `stepBlobs` |
| **Поле ввода**, кнопка «Отправить», Enter / Shift+Enter, IME | `ChatScreen.kt` → `ChatInputRow`, `submit` |
| **Кнопка эмодзи и панель быстрых эмодзи** | `ChatScreen.kt` → `QUICK_EMOJI`, `EmojiPickerPanel`, `ChatInputRow` |
| **Эмодзи в IRC-трафике** (теги `{[U+XXXX]}`) | `irc/ScrircEmoji.kt` → `ScrircEmoji.encode` / `decode`; используется в `irc/IrcSessionManager.kt` |
| **Долгое нажатие на сообщение** (шторка действий) | `ChatScreen.kt` → `MessageItem`, `MessageActionsSheet` |
| **«Ответить»** (`@ник` в поле ввода) | `ChatScreen.kt` → `pendingReply`, `LaunchedEffect(actionMessage, pendingReply)`, `MessageActionsSheet` |
| **«Закрепить» / «Открепить»**, полоска закреплённых, переход к сообщению | `ChatScreen.kt` → `PinnedBar`, `MessageActionsSheet`; `MessengerViewModel.kt` → `setPinned`; `data/ChatRepository.kt` → `setPinned` |
| **«Удалить у себя»** и подтверждение | `ChatScreen.kt` → `AlertDialog` (`pendingDelete`), `MessageActionsSheet`; `MessengerViewModel.kt` → `deleteMessage`; `ChatRepository.kt` → `deleteMessage` |
| **Команды** `/join`, `/me`, `/leave`, `/msg`, `/query`, `/close`, `/help` | `ui/messenger/ChatCommands.kt` → `ChatCommands.parse`, `ChatCommand`; вызов в `ChatScreen.kt` → `submit` |
| **Выход из канала / закрытие личного чата** | `ChatScreen.kt` → `confirmClose`; `MessengerViewModel.kt` → `closeConversation`; `IrcSessionManager.kt` |
| **«Серверы»**: карточки, статус, переподключить/отключить/удалить, добавить сервер | `ui/messenger/ServersPane.kt` → `ServersPane`, `ServerCard`, `AddServerDialog` |
| **Ручной порт и TLS** при неудачном автоподборе | `ServersPane.kt` → `EndpointDialog`; `data/SettingsRepository.kt` → `saveManualEndpoint`; `irc/ServerMonitor.kt`/`EndpointProbe.kt` |
| **«Мониторинг»**: категории, онлайн/офлайн, «Добавить», обновление, поиск | `ui/messenger/MonitorPane.kt` → `MonitorPane`, `MonitorCard` |
| **Каталог серверов для мониторинга** | `data/ServerCatalog.kt` → `ServerCatalog`, `CatalogCategory`, `CatalogServer` (исходник — `docs/chats.txt`) |
| **Проверка доступности серверов** (TLS 6697 → TCP 6667, 10 параллельно) | `irc/ServerMonitor.kt` → `ServerMonitor.check`; `MessengerViewModel.kt` → `refreshMonitor`; `irc-engine/.../EndpointProbe.kt` |
| **Анимация загрузки «печенье/куки»** | `ui/common/CookieLoader.kt` → `CookieLoader`, `roundedPolygonPath` |
| **«Настройка»**: профиль, ник, тема, Material You, акцент, язык | `ui/messenger/SettingsPane.kt` → `SettingsPane`, `EditProfileDialog`, `AccentDialog`, `LanguageDialog`; `ui/theme/Theme.kt`, `ui/theme/Color.kt`, `i18n/AppLanguage.kt` |
| **Звуки сообщений** (`click`, `click_2`, `yougotmail`) | `irc/SoundPlayer.kt` → `SoundPlayer`, `SoundAttenuation`, `Cue`; `res/raw/`; вызовы в `IrcSessionManager.kt` |
| **«Noisy sounds»** (затухание при флуде, сброс через 3 с) | `irc/SoundPlayer.kt` → `SoundAttenuation`, `RESET_WINDOW_MS`, `PERCENTAGES`; `SettingsPane.kt`; `AppSettings.noisySounds` |
| **Кодировка сообщений** (UTF-8, Windows-1251, KOI8-R, CP866, ISO-8859-1) | `data/MessageEncoding.kt`; `SettingsPane.kt` → `EncodingDialog`; `irc-engine/.../CharsetProxy.kt`; `ServerProfile.charset` |
| **Авто-смена кодировки** (русский, определение по строке) | `irc-engine/.../RussianEncodingDetector.kt`; `CharsetProxy.kt`; `AppSettings.autoEncoding`; `SettingsPane.kt` |
| **Эксперименты (TEST)** | `SettingsPane.kt` (секция `settings_experiments`); флаги в `AppSettings.kt`; обработка в `MessengerScreen.kt`, `MessengerViewModel.kt`, `IrcSessionManager.kt` |
| **«Мульти-чат»** (2 панели чата на ≥ 1000dp) | `MessengerScreen.kt` → `multiActive`, `legacyMulti`, `secondChat`; `MessengerViewModel.kt` → `openInMulti`, `closePane`, `secondary` |
| **«Последний чат сбоку»** (pinned side chat) | `MessengerScreen.kt` → `sideChatMode`, `sideChat`, `pinnedChat`; `MessengerViewModel.kt` → `setSideViewing`, `sideViewing`; `SettingsRepository.kt` → `saveLastSentChat` |
| **«Белый список серверов»** (родительский контроль) | `SettingsPane.kt` → `WhitelistDialog`; `MessengerViewModel.kt` → `addWhitelistHost`, `removeWhitelistHost`; `IrcSessionManager.kt` → `hostAllowed`, `allowedHosts`; `data/AppSettings.kt` |
| **«О приложении»** и версия | `MessengerScreen.kt` → `AboutDialog` (`BuildConfig.VERSION_NAME`); `app/build.gradle.kts` → `versionName` |
| **«Лицензии»**, список документов, просмотр | `ui/messenger/LicensesDialog.kt` → `LicensesDialog`, `LicenseTextDialog`, `licenseEntries` |
| **Markdown в лицензиях** (заголовки, списки, таблицы-карточки, код, ссылки) | `ui/common/Markdown.kt` → `MarkdownParser`; `ui/common/MarkdownText.kt` → `MarkdownText` |
| **Тексты лицензий в APK** | `app/src/main/assets/licenses/` (копии из `licenses/`); `THIRD_PARTY_NOTICES.md` в корне — синхронная копия для GitHub |
| **Онбординг**, первый запуск, обои, размытие, приветствие, выбор языка/ника/серверов/темы | `MainActivity.kt` → `OnboardingHost`; `ui/onboarding/WelcomeScreen.kt`; `ui/onboarding/OnboardingFlow.kt`; `ui/onboarding/OnboardingViewModel.kt` |
| **Фоновый сервис, уведомление, «подключение…»** | `irc/IrcService.kt`; `AndroidManifest.xml`; `ScrirApp.kt` |
| **Иконка приложения**, логотип в шапке | `res/mipmap-*/ic_launcher*.png`, `res/drawable/ic_launcher_*.xml`; исходник `irc-weave-icon.svg`; в UI — `R.drawable.ic_launcher_foreground` |
| **Строки/переводы** | `res/values/strings.xml` (ru), `values-en`, `values-de`, `values-zh-rCN`, `values-ar` |
| **Сборка, тесты, бэкап проекта** | `gradlew.bat`, `app/build.gradle.kts`, `irc-engine/build.gradle.kts`, `Save.bat` |

### 1.2. Если знаешь только текст на экране

1. Найди строку: `rg -n "текст" app/src/main/res/values*/strings.xml` (или открой `values/strings.xml`).
2. Запомни `name="..."`.
3. Найди использование: `rg -n "R\.string\.<name>" app/src/main/kotlin` — сразу получишь composable и файл.
4. Если строка про ошибку подключения/пробы, ищи не текст, а код: `ProbeProblem` / `ConnectResult` / `ConnectionState` в `irc-engine`, а локализацию — в `ui/messenger/Components.kt` (`probeProblemLabel`, `serverStateLabel`).

### 1.3. «Что отвечает за панель задач?»

Зависит от того, что назвали панелью задач:

- **Нижняя панель вкладок** (Чаты / Серверы / Мониторинг) — `app/src/main/kotlin/com/scrirc/app/ui/messenger/MessengerScreen.kt`: `enum class MessengerTab`, `NavigationBar` → `NavigationBarItem`, иконки с бейджем `NavTabIcon`. На широких окнах та же навигация рисуется как `NavigationRail` (`expanded = widthDp >= 720`).
- **Верхняя панель** (логотип, поиск, гамбургер) — там же: `MessengerTopBar`, `TopSearchRow`.
- **Меню гамбургера** — `MessengerTopBar` → `DropdownMenu` (`menu_settings`, `menu_about`, `menu_licenses`).
- **Системная панель задач Android / рабочего стола** приложением не рисуется; за цвета системных полос отвечает `ui/common/SystemBarAppearance.kt` (вызывается из `MessengerScreen` и `WelcomeScreen`).

---

## 2. Карта экранов и навигации

```
MainActivity (attachBaseContext → AppLocale.wrap, тема, edge-to-edge)
 ├─ онбординг не пройден → OnboardingHost
 │    ├─ WelcomeScreen (обои + blur + печатающееся приветствие)
 │    └─ OnboardingFlow (язык → ник → серверы → тема → готово) + OnboardingViewModel
 └─ онбординг пройден → MessengerScreen(container, settings, onLanguagePicked)
      ├─ MessengerTopBar: логотип, поиск (только Чаты/Мониторинг, не в Настройке), гамбургер
      ├─ TopSearchRow (если searchVisible)
      ├─ MessengerTab.CHATS  → ChatListPane (+ ChatScreen в широкой раскладке / при открытом чате)
      ├─ MessengerTab.SERVERS → ServersPane
      ├─ MessengerTab.MONITOR → MonitorPane
      ├─ showSettings         → SettingsPane (открывается из меню «Настройка», с кнопкой «Назад»)
      ├─ AboutDialog / LicensesDialog (из меню гамбургера)
      └─ ChatDetail → ChatScreen (только Чат)
```

Ключевой файл оболочки — `ui/messenger/MessengerScreen.kt`:

- `MessengerScreen` — состояние вкладки (`tabName`), настроек (`showSettings`), поиска
  (`searchOpen`, `searchQuery`), диалогов (`showAbout`, `showLicenses`); собирает
  `ChatDetail` → `ChatScreen` и передаёт `myNick` / `state` / `isPrivate`.
- `MessengerTopBar` — компактная шапка 58dp: логотип 34dp, название, кнопка поиска
  (если `showSearch`), гамбургер.
- `TopSearchRow` — pill-поле поиска; крестик очищает запрос, а при пустом запросе
  закрывает строку. Поиск общий для «Чатов» и «Мониторинга» (`searchHint`).
- `NavigationBar` (компактно) / `NavigationRail` (≥ 720dp) — три пункта `MessengerTab`;
  на «Чатах» бейдж суммарных непрочитанных (`NavTabIcon`).
- `BackHandler`: системная «Назад» в открытом чате сначала скрывает клавиатуру, потом
  закрывает чат; в настройках — закрывает настройки.

### Адаптивные пороги

| Условие | Что меняется |
|---|---|
| `widthDp >= 720` (`expanded`) | `NavigationRail` вместо нижней навигации; «Чаты» — две панели (список + чат) |
| `widthDp >= 840` / `>= 1500` | ширина списка чатов 360dp / 280dp (в multi-chat 360dp) |
| `settings.multiChat && expanded && widthDp >= 1000` (`multiActive`) | доступен мульти-чат; при `sideChat` — закреплённый боковой чат, иначе ручной второй пан (только на вкладке «Чаты») |
| `sideChatMode = multiActive && settings.sideChat` | последний чат, куда отправляли сообщение (`lastSentServer/Target`), показывается справа во всех разделах; на «Чатах» — только если он отличается от выбранного; ширина 32% от рабочей области, 300…680dp |
| `legacyMulti = multiActive && !settings.sideChat` | ручной второй чат (`viewModel.secondary`) в «Чатах»; открывается через `openInMulti` |
| Компактный режим, чат открыт | чат занимает весь экран, нижняя навигация скрыта (`chatOpen`) |

При выключении `multiActive` (или уходе с широкого экрана) `LaunchedEffect` закрывает
второй пан: `viewModel.closeSecondary()`.

---

## 3. Фичи по слоям

### 3.1. Чаты и история сообщений

- **Список чатов**: `ui/messenger/ChatListPane.kt` (`ChatListPane`, `ConversationRow`,
  `previewOf`, `JoinDialog`). Фильтрация — по `title`, `server`, `lastText`,
  `lastSender` (регистронезависимо). У `JoinDialog`: выбор сервера, поле канала/ника,
  переключатель «Личный чат»; при `settings.autoJoinChats` и не-личном входе грузит
  `/LIST` (до 200 каналов, с топиком и числом пользователей).
- **Модель/хранилище**: `data/ChatEntities.kt` (`ConversationEntity`, `MessageEntity`,
  `MessageKind`), `data/ChatDao.kt` (`ConversationDao`, `MessageDao`),
  `data/ChatRepository.kt`, `data/AppDatabase.kt` (Room, версия 2).
- **Запись входящих**: `irc/IrcSessionManager.kt` → `handleEvent` и `chatRepository.recordMessage(...)`;
  там же счётчики непрочитанных и обновление превью. Просмотренные чаты помечаются
  через `setViewing`, `setSecondaryViewing`, `clearViewing`, `clearPrimaryViewing`.
- **Исходящие**: `MessengerViewModel.send` → `IrcSessionManager.send`. Текст кодируется
  `ScrircEmoji.encode`, локально сохраняется «чистый» вариант; для личных сообщений
  своё эхо добавляется оптимистично (KICL не присылает echo-message).
- **Удаление сервером** (PART/KICK/JOIN refused): `IrcSessionManager.closedChats` →
  `MessengerViewModel` закрывает соответствующий пан и чистит `lastSent*`.

### 3.2. Экран чата

Файл `ui/messenger/ChatScreen.kt`:

- **Шапка**: название (`conversation.title` или `target`), подзаголовок (топик канала,
  сервер или статус), кнопка «Назад» (если `onBack != null`), кнопка выхода/закрытия
  (`confirmClose` → `AlertDialog` → `viewModel.closeConversation`).
- **Сообщения**: `LazyColumn` (`messages(messagesFlow)` из Room); автоскролл к
  последнему при изменении числа сообщений и при открытии клавиатуры (`imeBottom`).
  `MessageItem`: свои пузыри `primaryContainer` справа, чужие `surfaceContainerHigh`
  слева; `UserAvatar`; `MessageKind.ACTION` курсивом; `MessageKind.NOTICE` — по центру.
- **Долгое нажатие**: `combinedClickable(onClick = {}, onLongClick = …)` + haptic →
  `MessageActionsSheet`:
  - «Ответить» (`canReply` — не своё, не notice, есть ник) → `pendingReply` →
    `LaunchedEffect` подставляет `@ник ` в начало `input`, скрывает панель эмодзи,
    запрашивает фокус и показывает клавиатуру;
  - «Закрепить/Открепить» → `viewModel.setPinned(target, pinned)` (локально,
    `MessageEntity.pinnedAt`; 0 = не закреплено);
  - «Удалить у себя» (только свои) → подтверждение → `viewModel.deleteMessage`
    (локально, у других участников сообщение остаётся).
- **Закреплённые**: `pinned = messages.filter { pinnedAt > 0 }.sortedByDescending { pinnedAt }`;
  `PinnedBar` показывает верхнее закреплённое (или «Закреплённые сообщения: N»), тап —
  `animateScrollToItem` к сообщению, крестик — открепить.
- **Ввод**: `ChatInputRow` — `BasicTextField` (до 5 строк), кнопка эмодзи (`ic_emoji`,
  подсвечивается при открытой панели, скрывает клавиатуру), `FilledIconButton` с
  `ic_send`. `KeyboardOptions(imeAction = Send)` + `KeyboardActions(onSend = submit)`;
  аппаратный Enter обрабатывается в `onPreviewKeyEvent`: Enter/NumPadEnter без Shift —
  отправка, Shift+Enter — новой строкой (событие не перехватывается).
- **Отправка/команды**: `submit()` парсит `ChatCommands.parse(raw)`: `Send` → `sendNow`,
  `Action` → `/me`, `Join` → `viewModel.joinChannel`, `Leave/Close` → `closeNow`,
  `Query` → `viewModel.openPrivate` (+ первое сообщение), `Unknown/Help` → snackbar.
  При неудаче отправки — snackbar `chat_send_failed`.
- **Эмодзи**: `QUICK_EMOJI` (сетка ~96 эмодзи), `EmojiPickerPanel` (LazyVerticalGrid,
  210dp высотой); выбор добавляет символ в `input`. В эфир эмодзи уходят ASCII-тегами
  `{[U+XXXX]}` (см. 3.10), на приёме декодируются обратно в `IrcSessionManager`.
- **Фон**: `ChatBackground` рисует тёмные лавовые пятна (`LavaBlob`, `stepBlobs`,
  анимация по кадрам) за списком сообщений.

### 3.3. Серверы и подключение

- `ui/messenger/ServersPane.kt`: `ServersPane` (сетка при ширине ≥ 720dp, иначе
  колонка), `ServerEntry`, `ServerCard`, `AddServerDialog`, `EndpointDialog`.
  Действия: переподключить (`viewModel.reconnect`), отключить (`disconnect`),
  удалить (с подтверждением), добавить (`addServer`), ручной порт/TLS
  (`viewModel.connectManual`).
- `ui/messenger/Components.kt`: `serverStateLabel` (локализация `ConnectionState`),
  `probeProblemLabel` (локализация `ProbeProblem`), `looksLikeChannelName`.
- `MessengerViewModel.kt`: `reconnect`, `disconnect`, `connectManual`, `addServer`,
  `removeServer`; `states` / `probeProblems` приходят из `IrcSessionManager`.
- `IrcSessionManager.kt`: по одной сессии `Session(host, core: IrcCore)` на сервер из
  настроек; `start()` следит за `settings`, поднимает/останавливает сессии, соблюдает
  белый список, переподключает каналы после реконнекта.
- `data/AppSettings.kt` → `ManualEndpoint`, `HostFormat.normalizeHost`;
  `SettingsRepository` хранит ручные порты и пароли серверов.
- Проба: `irc-engine/.../EndpointProbe.kt` → `candidates` (TLS 6697 → plain 6667,
  либо override), `probe` (TCP/TLS handshake), `attempt` → `ProbeAttempt`.

### 3.4. Мониторинг серверов

- `ui/messenger/MonitorPane.kt`: заголовок, `Онлайн: X из Y`, куки-лоадер при
  проверке, кнопка обновления (`refreshMonitor(..., force = true)`), поиск по
  host/каналу/описанию/категории, `LazyVerticalGrid` с адаптивной колонкой 360dp:
  заголовки категорий на всю ширину + карточки `MonitorCard` (индикатор/куки,
  статус, «Добавлен» или кнопка «Добавить» → `viewModel.addServer` + snackbar).
- `data/ServerCatalog.kt`: `ServerCatalog.categories` — 5 категорий (ru, en, ar, zh,
  de) × 15 серверов; `CatalogServer(host, mainChannel, description)` —
  сгенерировано из `docs/chats.txt` (исходный список; при обновлении править оба
  места согласованно).
- `irc/ServerMonitor.kt`: `MonitorStatus` (`Unknown`, `Checking`, `Online(endpoint,
  latencyMs)`, `Offline(problem, detail)`), `ServerMonitor.check(host, timeoutMs = 3000)`
  — перебирает `EndpointProbe.candidates(host)` и возвращает первый успешный ответ.
- `MessengerViewModel.kt`: `monitorStatuses`, `refreshMonitor(hosts, force)` —
  параллельно через `Semaphore(10)`; без `force` проверяет только ещё не проверенные
  хосты, с `force` отменяет прошлый `monitorJob` и перепроверяет все; статус
  `Checking` ставится сразу.

### 3.5. Настройки, темы, язык, кодировка

- `ui/messenger/SettingsPane.kt` — экран настроек (открывается из меню «Настройка»,
  `onBack` возвращает вкладку): профиль (`EditProfileDialog`), тема (`ThemeMode`),
  Material You (только Android 12+, `Build.VERSION_CODES.S`), акцент (`AccentDialog`),
  язык (`LanguageDialog` → `onLanguagePicked` → пересоздание Activity в `MainActivity`),
  звук (`noisySounds`), соединение (выбор кодировки `EncodingDialog` + авто-смена),
  эксперименты (TEST), «О приложении» (текст + «Лицензии»).
- `data/AppSettings.kt` — модель всех настроек; `data/SettingsRepository.kt` — чтение/запись
  в DataStore Preferences (включая очистку данных удалённых серверов `pruneServerData`
  и кодирование паролей). Поток `settings` собирается в `MainActivity`/`ScrirApp`.
- Тема: `ui/theme/Theme.kt` (`ScrirTheme`, динамические цвета API 31+ / светлая и
  тёмная схемы, `lightScheme`, `darkScheme`), `ui/theme/Color.kt` (`AccentSpec`,
  `AccentColor.spec()`, `previewColor()`), `ui/theme/Type.kt` (Google Sans Flex).
- Языки: `i18n/AppLanguage.kt` (`RU`, `EN`, `ZH_CN`, `DE`, `AR`, `AppLocale.wrap`,
  `storedLanguage`, `current`, `save`); строки — `res/values*/strings.xml`.
  RTL для арабского поддерживается `android:supportsRtl="true"` и локалью.
- Кодировка: `data/MessageEncoding.kt` (`charsetName`, `fromName`); движок —
  `CharsetProxy` (локальный loopback-прокси для KICL, который умеет только UTF-8) и
  `RussianEncodingDetector` (эвристика для CP1251/KOI8-R/CP866/UTF-8). Авто-смена
  включается в настройках (`autoEncoding`) и обрабатывается в `ServerProfile.charset`
  / `IrcSessionManager.profileFor` / `KiclIrcCore`.

### 3.6. Эксперименты (TEST)

Все флаги — в `AppSettings.kt`, переключатели — в `SettingsPane.kt`:

| Флаг | Название в UI | Где логика |
|---|---|---|
| `autoJoinChats` | Авто-добавление чатов | `ChatListPane.JoinDialog` → `viewModel.listChannels` → `IrcSessionManager.listChannels` → `IrcCore.listChannels()` (`/LIST`) |
| `multiChat` | Мульти-чат | `MessengerScreen` (`multiActive`, `legacyMulti`), `MessengerViewModel.openInMulti/closePane/secondary` |
| `sideChat` | Последний чат сбоку | `MessengerScreen` (`sideChatMode`, `sideChat`, `pinnedChat`), `SettingsRepository.saveLastSentChat`, `IrcSessionManager.setSecondaryViewing` |
| `whitelistEnabled` + `whitelistHosts` | Белый список серверов | `SettingsPane.WhitelistDialog`, `MessengerViewModel.addWhitelistHost/removeWhitelistHost`, `IrcSessionManager.hostAllowed/allowedHosts` |
| `autoEncoding` | Авто-смена кодировки | `IrcSessionManager` / `ServerProfile` → `RussianEncodingDetector` + `CharsetProxy` |

### 3.7. Онбординг и первый запуск

- `MainActivity.kt` — `MainActivity` (`attachBaseContext` с `AppLocale.wrap`), `applyLanguage`,
  `OnboardingHost` (переключает `WelcomeScreen`/`OnboardingFlow`/`MessengerScreen`),
  `NotificationPermissionRequest` (POST_NOTIFICATIONS на Android 13+).
- `ui/onboarding/WelcomeScreen.kt` — обои системы сквозь полупрозрачное окно,
  `AnimateBlurBehind`/`updateBlurBehind` (cross-window blur Android 12+), печатающееся
  приветствие `TypewriterGreeting` на нескольких языках (включая RTL).
- `ui/onboarding/OnboardingFlow.kt` — шаги `LanguagePage`, `IdentityPage`, `ServersPage`
  (пресеты серверов), `ThemePage`, `SetupPage`; `OnboardingViewModel.kt` — шаги
  `OnboardingStep`, валидация ника (`validNick` → `IrcNames.sanitizeNick`), нормализация
  хоста, сохранение настроек и завершение (`finish` → `settingsRepository.completeOnboarding`).
- `ScrirApp.kt` — `AppContainer` (database, repository, sessionManager, soundPlayer) и
  запуск/остановка `IrcService` по настройкам.

### 3.8. Фоновая работа

- `irc/IrcService.kt` — foreground-сервис (`specialUse`), постоянное уведомление
  (`createChannel`, `buildNotification`: число подключённых / «подключение…» / «нет
  активных подключений»), `start(context)`, `stop(context)`.
- `irc/IrcSessionManager.kt` — держит `IrcCore` на сервер, собирает `states`, `nicks`,
  `probeProblems`, `closedChats`; обрабатывает события движка, звуки, запись в Room.
- `AndroidManifest.xml` — разрешения INTERNET, ACCESS_NETWORK_STATE,
  FOREGROUND_SERVICE(+SPECIAL_USE), POST_NOTIFICATIONS; `appCategory="social"`.

### 3.9. Лицензии, Markdown и документы

- `ui/messenger/LicensesDialog.kt`: `licenseEntries` — 5 пунктов (scrIRC MIT, сторонние
  компоненты, Google Sans OFL + TRADEMARKS, Material Icons Apache-2.0, KICL MIT + NOTICE).
  `LicenseTextDialog` читает ассеты `assets/licenses/...`; `.md` рендерится
  `MarkdownText`, `.txt` — выделяемым пропорциональным текстом (`SelectionContainer`).
- `ui/common/Markdown.kt`: `MarkdownParser.parse` → `MarkdownBlock` (`Heading`,
  `Paragraph`, `Bullet`, `Numbered`, `Quote`, `Code`, `Table`, `Divider`); поддержка
  ATX- и setext-заголовков, списков, цитат, fenced code, `---`, pipe-таблиц с
  экранированными `\|`.
- `ui/common/MarkdownText.kt`: `MarkdownText`, `buildInline` (inline-код, **жирный**,
  *курсив*, ~~зачёркнутый~~, ссылки `LinkAnnotation.Url`), таблицы рисуются карточками
  (первая ячейка — заголовок, остальные — поля), код — моноширинным блоком.
- Документы: `app/src/main/assets/licenses/` — `LICENSE.txt`, `THIRD_PARTY_NOTICES.md`
  (English), `google-sans/OFL.txt` + `TRADEMARKS.md`, `material-icons/LICENSE.txt`,
  `kicl/LICENSE.txt` + `NOTICE.txt`. Корневой `THIRD_PARTY_NOTICES.md` синхронизирован
  с ассетом (проверяется тестом `MarkdownParserTest`), `licenses/` в корне — исходные
  копии для GitHub/релизов (совпадают с ассетами).

### 3.10. Эмодзи в IRC-трафике

`irc/ScrircEmoji.kt`: `encode(text)` заменяет эмодзи-кодовые точки на ASCII-теги
`{[U+1F600]}` (диапазоны U+1F000..1FAFF, U+2300..23FF, U+2600..27BF, U+2B00..2BFF,
а также модификаторы/селекторы U+200D, U+20E3, U+FE0F); `decode(text)` возвращает
исходные эмодзи. Кодирование — на отправке (`IrcSessionManager.send`), декодирование —
для входящих `Message`, `Notice`, `TopicChanged`; локальная история хранит эмодзи как есть.

### 3.11. Звуки

`irc/SoundPlayer.kt`: `SoundPlayer.play(cue, attenuate)` играет через `SoundPool`
(`Cue.OUTGOING` → `click.mp3`, `Cue.CHANNEL_MESSAGE` → `click_2.mp3`,
`Cue.PRIVATE_MESSAGE` → `yougotmail.mp3`). `SoundAttenuation`: серия
100, 99, 96, 85, 67, 40, 23, 12, 0 %; сброс после 3 с тишины (`RESET_WINDOW_MS`).
Вызовы — из `IrcSessionManager`; флаг `settings.noisySounds` включает затухание.

### 3.12. Ресурсы, иконка, шрифт

- Адаптивная иконка: `res/mipmap-anydpi-v26/ic_launcher*.xml`,
  `res/drawable/ic_launcher_background.xml`, `ic_launcher_foreground.xml`,
  `ic_launcher_monochrome.xml`; растровые `mipmap-*/ic_launcher*.png`; исходник —
  `irc-weave-icon.svg` в корне.
- Иконки UI — Material Icons Outlined: `res/drawable/ic_*.xml` (в т.ч. `ic_emoji`,
  `ic_pin`, `ic_reply`, `ic_monitor`, `ic_menu`, `ic_license`).
- Шрифт — `res/font/google_sans_flex.ttf`, типографика — `ui/theme/Type.kt`.
- Системные бары — `ui/common/SystemBarAppearance.kt`; форматирование времени —
  `ui/common/Format.kt`; куки-лоадер — `ui/common/CookieLoader.kt`.

---

## 4. Движок `:irc-engine`

Чистый Kotlin/JVM, без Android API; тестируется JUnit + фейковый IRC-сервер.

| Файл | Ответственность |
|---|---|
| `IrcCore.kt` | Интерфейс-фасад: `connect(profile, endpoint)`, `join`, `leave`, `say`, `action`, `listChannels`, `disconnect`; `state: StateFlow<ConnectionState>`, `events: Flow<IrcEvent>`. |
| `KiclIrcCore.kt` | Реализация на KICL 9.0.0 (`@Handler`-события → доменные `IrcEvent`), проба 6697/TLS → 6667, `CharsetProxy`, регистрация (Welcome/005/MOTD), автопереподключение с экспоненциальной задержкой (2 с → … → 5 мин, до 12 попыток; фатальные 464/465/466 отключают), повторный вход в каналы, `/LIST`. Watchdog рукопожатия: `dialTimeoutMs` (15 с) на TCP/TLS и `registrationTimeoutMs` (20 с) на регистрацию; при зависании KICL (у него нет своих таймаутов) старый клиент гасится и через `scheduleFreshReconnect` поднимается новый, причина таймаута включает последнюю ошибку транспорта (`onTransportException`). |
| `ServerProfile.kt` | `ServerProfile`, `Endpoint`, `ChannelListing`, `Member`, `ProbeProblem`, `ProbeAttempt`, `ConnectResult` (`Started`, `NeedsManualEndpoint`, `Failed`), `ConnectionState` (`Idle`, `Probing`, `Connecting`, `Connected`, `Reconnecting`, `Failed`, `Disconnected`). |
| `IrcEvent.kt` | Доменные события: `Message`, `Notice`, `Joined`, `Parted`, `Kicked`, `Quit`, `NickChanged`, `TopicChanged`, `Invited`, `MembersUpdated`, `NickRejected`, `ServerError`, `JoinFailed`, `Registered`, `ConnectionLost`. |
| `EndpointProbe.kt` | `candidates(host, override)` — порядок TLS 6697 → plain 6667; `probe` — TCP/TLS-проверка; `attempt` — классификация ошибок в `ProbeAttempt`. |
| `IrcNames.kt` | `resolveChannel` (префикс канала по `CHANTYPES`/умолчанию `#`), `sanitizeNick`, `sanitizeOutgoing` (CR/LF), `splitForIrc` (разбиение длинных строк по UTF-8 байтам). |
| `CharsetProxy.kt` | Loopback TCP-прокси: KICL общается в UTF-8, прокси перекодирует строки в кодировку `ServerProfile.charset` (и обратно), держит TLS до реального сервера с проверкой hostname. Непредставимые символы → `?`; при `autoEncoding` — построчное определение через `RussianEncodingDetector`. |
| `RussianEncodingDetector.kt` | Эвристика русского: `detect(bytes, fallback)` → `Result(text, charset)`; оценки для CP1251/KOI8-R/CP866, проверка UTF-8, «липкий» выбор (`MIN_CONFIDENCE = 12.0`, `MIN_MARGIN = 6.0`) чтобы кодировка не скакала между строками. |

KICL не присылает эхо исходящих личных сообщений, поэтому оптимистичная запись —
на стороне приложения (`IrcSessionManager.send` + Room). `irc.386.su` (PTlink 7.1.0)
не поддерживает `CAP`, отвечает `421 Unknown command` — это нормально; Libera Chat
может быть недоступен из РФ, проверять сеть на `irc.386.su` (6667/6697).

---

## 5. Хранение

### Room (`scrirc.db`, версия 2, `AppDatabase.kt`)

- `conversations` (`ConversationEntity`): PK `(server, target)`, `isPrivate`, `title`,
  `topic`, `lastText`, `lastSender`, `lastTimestamp`, `unreadCount`, `joined`, `updatedAt`.
- `messages` (`MessageEntity`): id, server, target, sender, text, kind (`text`/`action`/`notice`),
  timestamp, isPrivate, `pinnedAt` (0 = не закреплено; локальное закрепление).
- Миграция `1 → 2`: `ALTER TABLE messages ADD COLUMN pinnedAt INTEGER NOT NULL DEFAULT 0`
  (`MIGRATION_1_2`), история при обновлении сохраняется.
- `ChatDao.kt`: `ConversationDao` (наблюдение, upsert/delete, unread, joined-каналы,
  `updatePreview`, `deleteIfEmpty`), `MessageDao` (наблюдение по чату, insert,
  deleteById/For/ForServer, setPinned, latest).
- `ChatRepository.kt`: транзакционные операции над сообщениями и превью,
  `openConversation`, `recordMessage`, `setTopic`, `clearUnread`, `removeConversation`,
  `deleteServerData`, `joinedChannels`, `removeIfEmpty`, `deleteMessage`, `setPinned`.

### DataStore (`SettingsRepository.kt` → `AppSettings.kt`)

Профиль (`nick`, `realName`), список серверов, пароли серверов, ручные endpoint'ы
(`ManualEndpoint`), тема (`themeMode`), `dynamicColor`, `accentColor`, `encoding`,
`noisySounds`, `autoEncoding`, `autoJoinChats`, `multiChat`, `sideChat`,
`lastSentServer/Target` (для закреплённого бокового чата), `whitelistEnabled`,
`whitelistHosts`, `onboardingCompleted`. При удалении сервера `pruneServerData`
вычищает связанные пароли/ручные порты/чаты.

---

## 6. Сборка, тесты, бэкапы

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :irc-engine:test :app:testDebugUnitTest :app:assembleDebug --console=plain --max-workers=2
```

APK: `app/build/outputs/apk/debug/app-debug.apk`. JDK 17+ (в Android Studio — JBR),
compileSdk/targetSdk 37, minSdk 30. Версия — `app/build.gradle.kts` (`versionName = "0.4.0"`,
`versionCode = 3`); `buildConfig = true` нужен для `BuildConfig.VERSION_NAME` в «О приложении».
Краткая анатомия экранов — в `docs/FEATURES.md`, история изменений — в `CHANGELOG.md`.

| Тесты | Что проверяют |
|---|---|
| `app/.../data/MessageEncodingTest.kt` | соответствие имён/Charset для кодировок |
| `app/.../irc/ScrircEmojiTest.kt` | кодирование/декодирование эмодзи-тегов |
| `app/.../irc/SoundAttenuationTest.kt` | кривая затухания и сброс через 3 с |
| `app/.../ui/common/MarkdownParserTest.kt` | блоки Markdown, таблицы, английские notices, синхронность корневого `THIRD_PARTY_NOTICES.md` |
| `app/.../ui/messenger/ChatCommandsTest.kt` | разбор слэш-команд |
| `app/.../ui/onboarding/OnboardingLogicTest.kt` | валидация ника/хоста, логика онбординга |
| `irc-engine/.../EndpointProbeTest.kt` | кандидаты и классификация ошибок пробы |
| `irc-engine/.../IrcNamesTest.kt` | каналы, ники, санитизация, разбиение строк |
| `irc-engine/.../KiclIrcCoreTest.kt` | подключение/события/реконнект/кодировки против `FakeIrcServer` |

`Save.bat` (в корне) делает резервную копию проекта в
`%USERPROFILE%\<ДД-ММ-ГГ ЧЧ.ММ>` через robocopy: исключает `build`, `.gradle`,
`.kotlin`, `captures`, `.cxx`, `local.properties` и временные файлы; в копии удаляет
`*.tmp`, `*.bak`, `*.log` и любые `*.txt` в корне копии. Поэтому исходные списки вроде
`docs/chats.txt` лежат в `docs/`, а не в корне. `personal/` (локальные скриншоты)
игнорируется git и в репозиторий не попадает.

---

## 7. Частые задачи

- **Добавить сервер в мониторинг**: добавить `CatalogServer(...)` в нужную
  `CatalogCategory` в `data/ServerCatalog.kt` (и, если нужно, обновить `docs/chats.txt`).
  UI и проверка подхватят автоматически (`ServerCatalog.hosts`).
- **Добавить строку UI**: ключ в `res/values/strings.xml` (русский), затем переводы в
  `values-en`, `values-de`, `values-zh-rCN`, `values-ar`; использовать через
  `stringResource(R.string.<key>)`.
- **Добавить настройку**: поле в `AppSettings` → ключ и методы в `SettingsRepository`
  → метод-сеттер в `MessengerViewModel` → переключатель/диалог в `SettingsPane` →
  строки во всех локалях.
- **Добавить вкладку**: элемент `MessengerTab` (`labelRes`, `iconRes`) + ветка `when`
  в `MessengerScreen` (для компактной и широкой раскладки) + composable в `ui/messenger/`.
- **Добавить слэш-команду**: `ChatCommand` + ветка в `ChatCommands.parse` + обработка
  в `ChatScreen.submit`.
- **Поправить лицензии**: обновить `app/src/main/assets/licenses/...` и корневой
  `licenses/`/`THIRD_PARTY_NOTICES.md` синхронно; `MarkdownParserTest` следит за
  английским текстом notices и совпадением корневой копии с ассетом.
