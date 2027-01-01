# scrIRC 0.4.0 — экраны и панели: из чего состоит интерфейс

Документ для тех, кто видит экран, но не знает, где он в коде: «не нравится эта
панель» → здесь описано, из каких элементов она собрана и какие файлы/символы за
них отвечают. Пути даны от корня репозитория; исходники приложения —
`app/src/main/kotlin/com/scrirc/app/`, движок — `irc-engine/src/main/kotlin/com/scrirc/engine/`.

В каждом Kotlin-файле в начале есть шапка (комментарий с именем файла) с
назначением, списком ключевых символов и тем, кто его вызывает. Подробная карта
«видишь на экране → файл и символ» и таблицы строк — в [GUIDE.md](GUIDE.md).

---

## 1. Первый запуск

### 1.1. Приветственный экран (Welcome)
`ui/onboarding/WelcomeScreen.kt` → `WelcomeScreen`, `AnimateBlurBehind`, `TypewriterGreeting`.

- **Фон** — настоящие системные обои: окно `MainActivity` полупрозрачное с
  `windowShowWallpaper`, поэтому обои рисует сама система (обычные и живые).
- **Размытие** — за ~1.2 с системный cross-window blur (`FLAG_BLUR_BEHIND` +
  `blurBehindRadius`, Android 12+); на Android 11 — анимированное затемнение.
- **Текст** — «печатающая машинка»: `Hello!` стирается, затем по очереди
  `Привет!`, `你好！`, `Hallo!`, `مرحبا!` (арабский RTL, мигающий курсор).
- **Кнопка** — круглая со стрелкой внизу; вызывает `onStart()` онбординга.

### 1.2. Мастер онбординга
`ui/onboarding/OnboardingFlow.kt` + `OnboardingViewModel.kt`; состояние и шаги в
`OnboardingViewModel` (`OnboardingStep`: `WELCOME → LANGUAGE → IDENTITY → SERVERS → THEME`).

Общий каркас шагов — `SetupPage`: заголовок, прогресс «шаг N из M»
(`step_of`), контент, нижние кнопки «Назад» / «Далее»; системный Back обработан
через `BackHandler`.

| Шаг | Что на экране | Где менять |
|---|---|---|
| LANGUAGE | 5 языков (ru, en-US, zh-CN, de, ar) карточками | `LanguagePage`, `AppLanguage` (`i18n/AppLanguage.kt`) |
| IDENTITY | поле ника и необязательное настоящее имя | `IdentityPage`; валидация `IrcNames.sanitizeNick` |
| SERVERS | пресеты (первым `irc.386.su`, затем Libera.Chat, OFTC, Rizon) + свой хост | `ServersPage`, `SERVER_PRESETS` |
| THEME | тема «Система / Светлая / Тёмная» + переключатель Material You | `ThemePage`, `ui/theme/Theme.kt` |

После завершения `MainActivity` показывает мессенджер и запускает `IrcService`.

---

## 2. Каркас мессенджера

`ui/messenger/MessengerScreen.kt` → `MessengerScreen`; состояние —
`MessengerViewModel.kt`; общие элементы — `Components.kt`.

### 2.1. Верхняя панель (`MessengerTopBar`)
- слева — логотип приложения и название `scrIRC`;
- справа — кнопка **поиска** (раскрывает под шапкой строку `TopSearchRow` с
  крестиком; поиск общий для «Чатов» и «Мониторинга»);
- справа — **гамбургер** с меню: «Настройка», «О приложении», «Лицензии».

### 2.2. Навигация
- **Компактная раскладка (< 720dp)**: `NavigationBar` внизу, один экран за раз —
  «Чаты», «Серверы», «Мониторинг» (`MessengerTab`), у «Чатов» бейдж
  непрочитанных (`totalUnread`). Открытый чат заменяет весь `Scaffold`.
- **Широкая раскладка (≥ 720dp)**: `NavigationRail` слева, две панели в «Чатах»
  (список + переписка); на ≥ 1000dp с экспериментом «Мульти-чат» — две панели
  чатов рядом (`secondChat`, `openInMulti`).
- Системный Back (`BackHandler`) закрывает клавиатуру, затем чат/настройки.

---

## 3. Вкладка «Чаты»

`ui/messenger/ChatListPane.kt` → `ChatListPane`, `ConversationRow`.

- **Строка чата**: круглая аватарка (`Avatar.kt` → `UserAvatar`), название
  (`conversation.title` или `target`), подзаголовок с сервером/последним
  сообщением, время (`ui/common/Format.kt` → `formatTime`), точка соединения
  сервера, бейдж непрочитанных.
- **Поиск** фильтрует по названию, серверу и последнему сообщению; пустые
  состояния — `EmptyState` (`chats_empty_*`, `chats_no_results`).
- **FAB «Войти в канал»** открывает `JoinDialog`: выбор сервера, поле «канал или
  ник», переключатель «Личный чат». При включённом эксперименте
  «Авто-добавление чатов» в диалоге есть список каналов сервера (`LIST` через
  `MessengerViewModel.listChannels` → `IrcSessionManager.listChannels`).
- Исчезновение чата (PART/KICK/JOIN refused) обрабатывается по
  `IrcSessionManager.closedChats` и закрывает панель.

---

## 4. Экран чата

`ui/messenger/ChatScreen.kt` → `ChatScreen` (`ChatDetail` в `MessengerScreen`),
`MessageItem`, `ChatInputRow`, `MessageActionsSheet`, `PinnedBar`; фон —
`ChatBackground.kt` → `ChatBackground`, `LavaBlob`.

### 4.1. Шапка
Название чата, подзаголовок (топик канала / сервер / статус), кнопка «Назад» (на
компактном экране) и кнопка выхода/закрытия (`confirmClose` → `AlertDialog` →
`MessengerViewModel.closeConversation`).

### 4.2. Лента сообщений
- `LazyColumn` из Room (`messagesFlow`), автоскролл к последнему сообщению и при
  открытии клавиатуры (`imeBottom`).
- Свои пузыри — `primaryContainer` справа, чужие — `surfaceContainerHigh` слева с
  ником в каналах; у каждого сообщения `UserAvatar` (цвет фона зависит от длины
  ника), время, `MessageKind.ACTION` курсивом, `MessageKind.NOTICE` по центру.
- **Фон** — затемнённая поверхность с медленно плавающими и сталкивающимися
  градиентными пятнами («лава-лампа»), анимируется в `ChatBackground.kt`.
- Над лентой — полоса закреплённых сообщений `PinnedBar` (переход к сообщению).

### 4.3. Действия с сообщением
Долгое нажатие → haptic → шторка `MessageActionsSheet`:
- «Ответить» (`canReply`) → `pendingReply`, в поле ввода подставляется `@ник`;
- «Закрепить / Открепить» → `MessengerViewModel.setPinned` →
  `ChatRepository.setPinned` (Room `pinnedAt`);
- «Удалить у себя» → подтверждение → `MessengerViewModel.deleteMessage`.

### 4.4. Ввод
`ChatInputRow`: pill-поле, кнопка эмодзи (`EmojiPickerPanel`, `QUICK_EMOJI`) и
отправка. Слэш-команды разбирает `ChatCommands.kt` → `ChatCommands.parse`
(`/join`, `/me`, `/leave`, `/msg`, `/query`, `/close`, `/help`). Эмодзи перед
отправкой кодируются `ScrircEmoji.encode` в ASCII-теги `{[U+1F602]}`
(`irc/ScrircEmoji.kt`), на приёме декодируются обратно.

### 4.5. Звуки
`irc/SoundPlayer.kt` → `SoundPlayer`, `SoundAttenuation`: `click.mp3` — отправка,
`click_2.mp3` — входящее в канал, `yougotmail.mp3` — личное сообщение. При
«Noisy sounds» громкость серии падает 100→99→96→85→67→40→23→12→0 % и
сбрасывается через 3 с тишины.

---

## 5. Вкладка «Серверы»

`ui/messenger/ServersPane.kt` → `ServersPane`, `ServerCard`, `AddServerDialog`,
`EndpointDialog`.

- **Карточка сервера**: адрес, живое состояние (`Probing`, `Connecting`,
  `Connected as nick`, `Reconnecting через N с`, `Failed`), кнопки
  переподключить / отключить / удалить.
- **Ошибка автоподбора порта**: показываются причины каждой попытки (локализованные
  `ProbeProblem`) и кнопка «Порт и TLS» → `EndpointDialog` (ручной порт + TLS,
  запоминается для хоста в `SettingsRepository.saveManualEndpoint`).
- **Добавление сервера**: `AddServerDialog` — адрес (нормализуется `HostFormat`) и
  необязательный пароль; при включённом «белом списке» подключение к чужим хостам
  блокируется (`IrcSessionManager.hostAllowed`).

---

## 6. Вкладка «Мониторинг»

`ui/messenger/MonitorPane.kt` → `MonitorPane`, `MonitorCard`; данные —
`data/ServerCatalog.kt` (`ServerCatalog`, `CatalogCategory`, `CatalogServer`);
проверка — `irc/ServerMonitor.kt` → `ServerMonitor.check`.

- Каталог из 75 серверов (`docs/chats.txt`) в пяти языковых категориях (русский,
  английский (США), арабский, китайский, немецкий) с описанием и основным каналом.
- Живая проверка доступности: TLS 6697 → TCP 6667 через `EndpointProbe`, до 10
  параллельно, кэш по хосту; в карточке — статус и пинг, кнопка «Добавить»,
  обновление и поиск (общая строка поиска под шапкой).
- Пока идёт проверка, крутится Material You «печенье»-лоадер (`ui/common/CookieLoader.kt`
  → `CookieLoader`: 4 → 6 → 7 … → 12 граней, 0.7 с медленного вращения, затем
  0.3 с ускорения и смена формы). Тот же лоадер используется в карточках серверов,
  диалоге входа и списке чатов.

---

## 7. Настройки, «О приложении», «Лицензии»

### 7.1. Страница настроек
`ui/messenger/SettingsPane.kt` → `SettingsPane`, `EditProfileDialog`, `AccentDialog`,
`EncodingDialog`, `LanguageDialog`, `WhitelistDialog`. Открывается из гамбургера
как отдельная страница с кнопкой «Назад» (не вкладка).

- **Профиль**: ник и настоящее имя.
- **Тема**: Система / Светлая / Тёмная; Material You (Android 12+); статический
  акцент для Android 11 / выключенного Material You — синий (по умолчанию),
  зелёный, оранжевый, розовый, фиолетовый (`AccentDialog`, `ui/theme/Color.kt`).
- **Язык**: 5 локалей; пересоздаёт Activity (`i18n/AppLanguage.kt`).
- **Звуки**: «Noisy sounds» (`AppSettings.noisySounds`).
- **Кодировка сообщений**: UTF-8, Windows-1251, KOI8-R, CP866, ISO-8859-1;
  смена переподключает активные сессии (`data/MessageEncoding.kt`,
  `irc-engine/.../CharsetProxy.kt`).
- **Эксперименты (TEST)**: «Авто-смена кодировки»
  (`RussianEncodingDetector`), «Авто-добавление чатов», «Мульти-чат»,
  «Белый список серверов», «О программе», «Лицензии».
- Все строки — в `res/values*/strings.xml` (ru — основной, en, de, zh-rCN, ar).

### 7.2. Диалоги
- **«О приложении»** (`MessengerScreen.kt` → `AboutDialog`) показывает
  `BuildConfig.VERSION_NAME` (сейчас `0.4.0`) и описание из
  `settings_about_body`.
- **«Лицензии»** (`ui/messenger/LicensesDialog.kt` → `LicensesDialog`,
  `LicenseTextDialog`, `licenseEntries`) читает тексты из
  `app/src/main/assets/licenses/` (копии из `licenses/`); Markdown рендерится
  `ui/common/Markdown.kt` (`MarkdownParser`) и `MarkdownText.kt`.
- **Подтверждения**: выход/закрытие чата, удаление сообщения, удаление сервера.

---

## 8. Фон и сервис

- `irc/IrcService.kt` — foreground-сервис (`specialUse`) с постоянным
  уведомлением: число подключённых серверов / «подключение…» / «нет активных
  подключений». Запускается, когда онбординг пройден и есть серверы.
- `irc/IrcSessionManager.kt` — по одному `IrcCore` на сервер, маршрутизация
  событий движка в Room и UI, переподключение, ручные порты, пароли,
  whitelist, звуки и эмодзи.
- `irc/ScrircEmoji.kt`, `irc/ServerMonitor.kt`, `irc/SoundPlayer.kt` — прикладные
  подсистемы слоя `irc/`.

---

## 9. Общие компоненты и оформление

| Что | Файл / символ |
|---|---|
| Тема Material You, светлая/тёмная | `ui/theme/Theme.kt` → `ScrirTheme` |
| Статические акценты Android 11 | `ui/theme/Color.kt` → `AccentSpec`, `AccentColor.spec()` |
| Шрифт Google Sans Flex | `ui/theme/Type.kt` → `ScrirTypography` |
| Лоадер-«печенье» | `ui/common/CookieLoader.kt` |
| Markdown (лицензии) | `ui/common/Markdown.kt`, `ui/common/MarkdownText.kt` |
| Время/формат | `ui/common/Format.kt` |
| Цвета системных баров | `ui/common/SystemBarAppearance.kt` |
| Аватары | `ui/messenger/Avatar.kt` → `UserAvatar` |
| Общие пустые состояния/диалоги | `ui/messenger/Components.kt` |
| Иконки | `res/drawable/ic_*.xml` (Material Icons Outlined) |
| Иконка приложения | `res/mipmap-*/ic_launcher*`, `res/drawable/ic_launcher_*`, исходник `irc-weave-icon.svg` |

---

## 10. Быстро: «не нравится X → куда смотреть»

| Не нравится | Куда смотреть |
|---|---|
| Верхняя панель, логотип, поиск, гамбургер | `MessengerScreen.kt` → `MessengerTopBar`, `TopSearchRow`, `AboutDialog` |
| Нижние вкладки / боковая рельса | `MessengerScreen.kt` → `MessengerTab`, `NavigationBar`, `NavigationRail` |
| Список чатов, превью, бейджи | `ChatListPane.kt` → `ChatListPane`, `ConversationRow` |
| Диалог входа в канал | `ChatListPane.kt` → `JoinDialog` |
| Пузыри, аватары, шапка чата | `ChatScreen.kt` → `MessageItem`, `ChatScreen`; `Avatar.kt` |
| Фон чата | `ChatBackground.kt` → `ChatBackground`, `LavaBlob` |
| Поле ввода, эмодзи, команды | `ChatScreen.kt` → `ChatInputRow`, `EmojiPickerPanel`; `ChatCommands.kt` |
| Шторка действий, закреплённые | `ChatScreen.kt` → `MessageActionsSheet`, `PinnedBar` |
| Карточки серверов, ручной порт | `ServersPane.kt` → `ServerCard`, `EndpointDialog` |
| Мониторинг серверов | `MonitorPane.kt`; `data/ServerCatalog.kt`; `irc/ServerMonitor.kt` |
| Настройки, тема, акценты, язык | `SettingsPane.kt`; `ui/theme/*`; `i18n/AppLanguage.kt` |
| Лицензии и «О приложении» | `LicensesDialog.kt`, `AboutDialog`, `assets/licenses/` |
| Онбординг и приветствие | `ui/onboarding/*` |
| Уведомление и фоновая работа | `irc/IrcService.kt`, `AndroidManifest.xml` |
| Рендер эмодзи в трафике | `irc/ScrircEmoji.kt` |
| Звуки сообщений | `irc/SoundPlayer.kt`, `res/raw/` |
| Кодировки и авто-определение | `data/MessageEncoding.kt`, `irc-engine/.../CharsetProxy.kt`, `RussianEncodingDetector.kt` |

Если знаете только текст на экране — найдите его в `res/values*/strings.xml`, затем
имя ключа по таблице в [GUIDE.md §1.2](GUIDE.md).
