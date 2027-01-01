// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл: ServerCatalog.kt
 * Слой: data (встроенный статический каталог IRC-серверов).
 * Назначение: содержит 75 записей серверов, сгруппированных по 5 языковым
 * категориям (ru, en, ar, zh, de), для экрана каталога/мониторинга и быстрого
 * добавления серверов. Общий список уникальных хостов используется ServerMonitor
 * для проверки доступности.
 * Кто вызывает: UI каталога серверов и проверки доступности; ServerMonitor
 * итерируется по ServerCatalog.hosts.
 * Ключевые символы: CatalogServer, CatalogCategory, ServerCatalog, hosts.
 */
package com.scrirc.app.data

import com.scrirc.app.R

/**
 * One IRC network entry from the bundled server catalog (`docs/chats.txt`).
 *
 * @property host нормализованное имя хоста сервера (нижний регистр).
 * @property mainChannel основной/рекомендуемый канал сервера (с префиксом #/##).
 * @property description человекочитаемое описание на русском (строки-литералы
 *   являются данными каталога и не должны изменяться при рефакторинге).
 */
data class CatalogServer(
    val host: String,
    val mainChannel: String,
    val description: String,
)

/**
 * A language group of the server catalog shown in server monitoring.
 *
 * @property id стабильный строковый идентификатор категории ("ru", "en", ...).
 * @property titleRes ресурс строки для локализованного заголовка категории.
 * @property servers список записей серверов в порядке отображения.
 */
data class CatalogCategory(
    val id: String,
    val titleRes: Int,
    val servers: List<CatalogServer>,
)

/**
 * Каталог IRC-сетей «из коробки»: 5 языковых категорий по 15 серверов
 * (всего 75 записей). Один и тот же хост (например, irc.libera.chat) может
 * встречаться в нескольких категориях с разными основными каналами; для
 * мониторинга используется дедуплицированный [hosts].
 *
 * Объект полностью статичен и не требует контекста Android — кроме ссылок на
 * строковые ресурсы R.string.* в заголовках категорий.
 */
object ServerCatalog {
    /**
     * Полный каталог по категориям. Порядок категорий и серверов внутри них
     * задаёт порядок отображения в UI и порядок в [hosts].
     */
    val categories: List<CatalogCategory> = listOf(
        // Русскоязычные сети и серверы (15 записей).
        CatalogCategory(
            id = "ru",
            titleRes = R.string.category_ru,
            servers = listOf(
                CatalogServer(
                    host = "irc.386.su",
                    mainChannel = "#usue",
                    description = "Популярный современный сервер в РФ.",
                ),
                CatalogServer(
                    host = "irc.rusnet.ru",
                    mainChannel = "#russian",
                    description = "Крупнейшая историческая русскоязычная сеть RusNet [[18]].",
                ),
                CatalogServer(
                    host = "irc.rinet.ru",
                    mainChannel = "#rinet",
                    description = "Старейший российский провайдер и IRC-узел РИНЕТ.",
                ),
                CatalogServer(
                    host = "irc.tomsk.net",
                    mainChannel = "#tomsk",
                    description = "Популярный сибирский IRC-узел сети RusNet [[15]].",
                ),
                CatalogServer(
                    host = "irc.meganet.ru",
                    mainChannel = "#meganet",
                    description = "Известный региональный узел RusNet [[15]].",
                ),
                CatalogServer(
                    host = "irc.tambov.ru",
                    mainChannel = "#tambov",
                    description = "Тамбовский региональный IRC-сервер [[15]].",
                ),
                CatalogServer(
                    host = "irc.r4sas.i2p",
                    mainChannel = "#i2p",
                    description = "Анонимный IRC-сервер в сети I2P для русскоязычных пользователей [[20]].",
                ),
                CatalogServer(
                    host = "irc.acetone.i2p",
                    mainChannel = "#acetone",
                    description = "Еще один популярный узел для общения внутри анонимной сети I2P [[20]].",
                ),
                CatalogServer(
                    host = "irc.run.net",
                    mainChannel = "#global",
                    description = "Исторический сервер Russian University Network (RUNNet) [[13]].",
                ),
                CatalogServer(
                    host = "irc.intertax.ru",
                    mainChannel = "#intertax",
                    description = "Классический узел сети RusNet [[15]].",
                ),
                CatalogServer(
                    host = "irc.lucky.net",
                    mainChannel = "#lucky",
                    description = "Старый добрый узел, исторически объединяющий пользователей из СНГ [[15]].",
                ),
                CatalogServer(
                    host = "irc.ilita.i2p",
                    mainChannel = "#ilita",
                    description = "Сеть Ilita, основной хаб для I2P-пользователей из РФ [[20]].",
                ),
                CatalogServer(
                    host = "irc.retronode.net",
                    mainChannel = "#russian",
                    description = "RetroNode — канал для общения на русском, темы: ретро IT и программирование [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.libera.chat",
                    mainChannel = "#openmw-russian",
                    description = "Open-source проекты и моддинг на русском языке в Libera [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.oftc.net",
                    mainChannel = "#debian-l10n-russian",
                    description = "Канал команды локализации Debian на русский язык [[netsplit.de]].",
                ),
            ),
        ),
        // Крупнейшие англоязычные международные сети (15 записей).
        CatalogCategory(
            id = "en",
            titleRes = R.string.category_en,
            servers = listOf(
                CatalogServer(
                    host = "irc.libera.chat",
                    mainChannel = "#libera",
                    description = "Крупнейшая современная сеть для open-source и IT-проектов [[2]].",
                ),
                CatalogServer(
                    host = "irc.oftc.net",
                    mainChannel = "#oftc",
                    description = "Open and Free Technology Community, популярна среди разработчиков [[4]].",
                ),
                CatalogServer(
                    host = "irc.dal.net",
                    mainChannel = "#dalnet",
                    description = "Одна из старейших и крупнейших мировых сетей DALnet [[56]].",
                ),
                CatalogServer(
                    host = "irc.efnet.org",
                    mainChannel = "#efnet",
                    description = "Eris Free Network (EFnet) — классический американский IRC без регистрации ников [[56]].",
                ),
                CatalogServer(
                    host = "irc.undernet.org",
                    mainChannel = "#undernet",
                    description = "Старейшая сеть Undernet с огромной базой пользователей и каналов [[9]].",
                ),
                CatalogServer(
                    host = "irc.snoonet.org",
                    mainChannel = "#snoonet",
                    description = "Сеть, крайне популярная среди различных Reddit-сообществ и сабреддитов.",
                ),
                CatalogServer(
                    host = "irc.geekshed.net",
                    mainChannel = "#geekshed",
                    description = "Сеть для гиков, подкастеров и технологических энтузиастов [[56]].",
                ),
                CatalogServer(
                    host = "irc.quakenet.org",
                    mainChannel = "#quakenet",
                    description = "Крупная сеть, исторически популярная среди геймеров и киберспортсменов [[56]].",
                ),
                CatalogServer(
                    host = "irc.rizon.net",
                    mainChannel = "#rizon",
                    description = "Крупная сеть, известная как хаб для любителей аниме и азиатской культуры [[56]].",
                ),
                CatalogServer(
                    host = "irc.gamesurge.net",
                    mainChannel = "#gamesurge",
                    description = "GameSurge — популярная сеть, заточенная под игровые сообщества и кланы [[27]].",
                ),
                CatalogServer(
                    host = "irc.synirc.net",
                    mainChannel = "#synirc",
                    description = "synIRC — гибкая сеть с большим количеством активных и нишевых каналов [[30]].",
                ),
                CatalogServer(
                    host = "irc.coldfront.net",
                    mainChannel = "#coldfront",
                    description = "Популярная независимая сеть для IT, опенсорса и игровых сообществ.",
                ),
                CatalogServer(
                    host = "irc.abjects.net",
                    mainChannel = "#abjects",
                    description = "Abjects — сеть с упором на ролевые игры, творчество и свободное общение [[29]].",
                ),
                CatalogServer(
                    host = "irc.ircnet.com",
                    mainChannel = "#ircnet",
                    description = "IRCnet — одна из старейших и самых децентрализованных IRC-сетей в мире [[19]].",
                ),
                CatalogServer(
                    host = "irc.hackint.org",
                    mainChannel = "#hackint",
                    description = "Сеть hackint, популярная среди хакеров, активистов и IT-специалистов [[17]].",
                ),
            ),
        ),
        // Арабоязычные сообщества и каналы (15 записей).
        CatalogCategory(
            id = "ar",
            titleRes = R.string.category_ar,
            servers = listOf(
                CatalogServer(
                    host = "irc.dal.net",
                    mainChannel = "#Helper",
                    description = "Официальный канал помощи на арабском языке в сети DALnet [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.libera.chat",
                    mainChannel = "##arabic",
                    description = "Главный канал арабского языка и культуры в сети Libera.Chat [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.oftc.net",
                    mainChannel = "#debian-arabic",
                    description = "Сообщество арабской локализации дистрибутива Debian [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.libera.chat",
                    mainChannel = "#lubuntu-arabic",
                    description = "Официальная поддержка и общение пользователей Lubuntu на арабском [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.libera.chat",
                    mainChannel = "#fedora-arabic",
                    description = "Сообщество пользователей и разработчиков Fedora Linux на арабском [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.chatirc.net",
                    mainChannel = "#Dubai",
                    description = "Популярный чат-рум Дубая, общение на арабском и английском [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.mindforge.org",
                    mainChannel = "#eMule-Arabic",
                    description = "Техническая помощь и общение пользователей eMule на арабском [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.librairc.net",
                    mainChannel = "#arabic",
                    description = "Открытый канал арабского общения в сети LibraIRC [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.teapotchat.net",
                    mainChannel = "#arabic",
                    description = "Арабский чат-рум в уютной сети TeapotChat [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.libera.chat",
                    mainChannel = "#ubuntu-sa",
                    description = "Сообщество Ubuntu Саудовской Аравии и арабских стран [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.dal.net",
                    mainChannel = "#Arabic",
                    description = "Основной и самый старый канал арабского чата в DALnet [[22]].",
                ),
                CatalogServer(
                    host = "irc.undernet.org",
                    mainChannel = "#Arab",
                    description = "Арабский канал для знакомств и общения в сети Undernet [[25]].",
                ),
                CatalogServer(
                    host = "irc.network.ma",
                    mainChannel = "#maghreb",
                    description = "Maghreb.Network — чат для Марокко, Алжира и Туниса (арабский и французский) [[26]].",
                ),
                CatalogServer(
                    host = "irc.rizon.net",
                    mainChannel = "#arab",
                    description = "Арабское комьюнити в крупной международной сети Rizon.",
                ),
                CatalogServer(
                    host = "irc.efesnet.net",
                    mainChannel = "#arab",
                    description = "Арабский социальный чат в быстрорастущей сети EfesNet [[5]].",
                ),
            ),
        ),
        // Китайскоязычные каналы и серверы (15 записей).
        CatalogCategory(
            id = "zh",
            titleRes = R.string.category_zh,
            servers = listOf(
                CatalogServer(
                    host = "irc.libera.chat",
                    mainChannel = "#china",
                    description = "Популярный китайский канал в Libera.Chat для общения и отдыха [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.efesnet.net",
                    mainChannel = "#china",
                    description = "Крупный китайский социальный чат и знакомства в EfesNet [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.rizon.net",
                    mainChannel = "#china",
                    description = "Китайский чат-канал в сети Rizon [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.dal.net",
                    mainChannel = "#China",
                    description = "Официальный канал Китая в глобальной сети DALnet [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.twistednet.org",
                    mainChannel = "#china",
                    description = "Канал в сети TwistedNet для любителей китайской культуры [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.icq-chat.net",
                    mainChannel = "#China",
                    description = "Китайский чат-рум в классической сети ICQ-Chat [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.freenode.net",
                    mainChannel = "#china",
                    description = "Исторический китайский канал в сети Freenode (часто требует инвайт) [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.libera.chat",
                    mainChannel = "#chinese",
                    description = "Общий международный канал для общения на китайском языке [[33]].",
                ),
                CatalogServer(
                    host = "irc.rizon.net",
                    mainChannel = "#secura.cn",
                    description = "Канал китайского приватного трекера Secura (игровое комьюнити) [[35]].",
                ),
                CatalogServer(
                    host = "irc.oftc.net",
                    mainChannel = "#debian-cn",
                    description = "Неофициальное сообщество Debian для пользователей в материковом Китае [[32]].",
                ),
                CatalogServer(
                    host = "irc.dal.net",
                    mainChannel = "#pt@keepfrds",
                    description = "IRC-хаб китайского приватного HD-трекера KEEPFRDS [[39]].",
                ),
                CatalogServer(
                    host = "irc.chatirc.net",
                    mainChannel = "#China",
                    description = "Китайский чат в международной сети ChatIRC.net.",
                ),
                CatalogServer(
                    host = "irc.anonops.net",
                    mainChannel = "#opchina",
                    description = "Канал политических и социальных дискуссий в сети AnonOps [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.kampungchat.net",
                    mainChannel = "#China",
                    description = "Малайзийско-китайский узел и футбольные фанаты в KampungChat [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.9irc.com",
                    mainChannel = "#china",
                    description = "Исторический китайский сервер и хаб 9IRC (для ностальгирующих).",
                ),
            ),
        ),
        // Немецкоязычные сети, университетские и CCC-узлы (15 записей).
        CatalogCategory(
            id = "de",
            titleRes = R.string.category_de,
            servers = listOf(
                CatalogServer(
                    host = "irc.rizon.net",
                    mainChannel = "#german",
                    description = "Немецкоязычное сообщество в Rizon (Германия, Австрия, Швейцария) [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.dal.net",
                    mainChannel = "#German",
                    description = "Официальный и строгий немецкий канал сети DALnet [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.german-elite.net",
                    mainChannel = "#german-elite",
                    description = "Сеть German-Elite, созданная специально для немецкого IT-комьюнити [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.quakenet.org",
                    mainChannel = "#german-bash.org",
                    description = "Неофициальный канал популярного сайта цитат german-bash.org в QuakeNet [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.euirc.net",
                    mainChannel = "#euirc",
                    description = "euIRC — крупная европейская сеть с очень сильным немецким присутствием [[55]].",
                ),
                CatalogServer(
                    host = "irc.librairc.net",
                    mainChannel = "#german",
                    description = "Немецкий чат и помощь пользователям в сети LibraIRC [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.mindforge.org",
                    mainChannel = "#eMule-German",
                    description = "Немецкая техническая поддержка и оффтоп для пользователей eMule [[netsplit.de]].",
                ),
                CatalogServer(
                    host = "irc.oftc.net",
                    mainChannel = "#debian.de",
                    description = "Официальный канал немецкой локализации и поддержки Debian.",
                ),
                CatalogServer(
                    host = "irc.libera.chat",
                    mainChannel = "#opensuse.de",
                    description = "Немецкоязычный канал сообщества openSUSE и FOSSGIS [[47]].",
                ),
                CatalogServer(
                    host = "irc.libera.chat",
                    mainChannel = "#debian-de",
                    description = "Основной канал помощи по Debian для немецкоговорящих пользователей.",
                ),
                CatalogServer(
                    host = "irc.fu-berlin.de",
                    mainChannel = "#fu-berlin",
                    description = "Академический сервер Свободного университета Берлина.",
                ),
                CatalogServer(
                    host = "irc.belwue.de",
                    mainChannel = "#belwue",
                    description = "Баварская исследовательская сеть (BelWue), хаб для университетов.",
                ),
                CatalogServer(
                    host = "irc.tu-darmstadt.de",
                    mainChannel = "#tudarmstadt",
                    description = "Сервер Технического университета Дармштадта.",
                ),
                CatalogServer(
                    host = "irc.uni-erlangen.de",
                    mainChannel = "#fau",
                    description = "Университет Эрлангена-Нюрнберга (FAU), крупный академический узел.",
                ),
                CatalogServer(
                    host = "irc.hamburg.ccc.de",
                    mainChannel = "#chaos",
                    description = "Локальный узел знаменитого Chaos Computer Club (CCC) из Гамбурга.",
                ),
            ),
        ),
    )

    /**
     * Unique hosts in catalog order, for monitoring probes.
     *
     * Собирает хосты всех категорий в порядке появления и убирает повторы
     * (`distinct()`), сохраняя первое вхождение. Так мониторинг проверяет каждый
     * сервер один раз, даже если он представлен в нескольких языковых группах.
     */
    val hosts: List<String> = categories.flatMap { c -> c.servers.map { it.host } }.distinct()
}
