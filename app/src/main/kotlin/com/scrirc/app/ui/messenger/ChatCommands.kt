// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.messenger

/*
 * ChatCommands.kt — парсер строки ввода чата: обычное сообщение или слэш-команда.
 *
 * Назначение: превращает то, что пользователь набрал в поле чата, в типизированную
 * ChatCommand. Поддерживаемые команды (минимальный messenger-набор, обёртка над теми же
 * вызовами IrcCore, что и кнопки UI):
 *   /me <текст>            — действие (/me), без текста -> Help;
 *   /say <текст>           — отправить сообщение, начинающееся со слэша, как обычный текст;
 *   /join <канал>, /j      — войти в канал (без аргумента -> Help);
 *   /leave, /part          — покинуть текущий канал;
 *   /close                 — закрыть чат (выйти и удалить локальную историю);
 *   /query <ник>, /q       — открыть приватный чат с ником (без ника -> Help);
 *   /msg <ник> [текст]     — открыть приватный чат и, если текст задан, сразу отправить его;
 *   /help, /?              — справка;
 *   всё остальное «/<x>»   — Unknown(x) (UI показывает ошибку/подсказку).
 * Строка, не начинающаяся с «/», — обычное сообщение (Send); пустая/из пробелов — Empty.
 *
 * Кто вызывает: ChatScreen (обработчик отправки поля ввода в onSend/onCommand),
 * когда пользователь жмёт «отправить».
 *
 * Ключевые символы: ChatCommand (sealed-иерархия результатов), ChatCommands.parse.
 */

/**
 * Result of parsing a chat input line into a plain message or a slash command.
 *
 * Варианты:
 *  - Empty               — пустая строка/одни пробелы, ничего не делаем;
 *  - Send(text)          — обычное сообщение в текущий чат;
 *  - Action(text)        — действие /me (в IRC — CTCP ACTION);
 *  - Join(channel)       — вход в канал/переключение на чат канала;
 *  - Leave               — покинуть текущий канал (PART);
 *  - Query(nick, firstMessage) — открыть приватный чат; firstMessage (необязательный) —
 *                          текст, который сразу отправится собеседнику (/msg ник текст);
 *  - Close               — закрыть текущий чат с удалением локальной истории;
 *  - Unknown(name)       — неизвестная команда; name — имя без ведущего «/» (в нижнем регистре);
 *  - Help                — показать справку по командам (в т.ч. при нехватке аргумента).
 */
sealed interface ChatCommand {
    data object Empty : ChatCommand
    data class Send(val text: String) : ChatCommand
    data class Action(val text: String) : ChatCommand
    data class Join(val channel: String) : ChatCommand
    data object Leave : ChatCommand
    data class Query(val nick: String, val firstMessage: String? = null) : ChatCommand
    data object Close : ChatCommand
    data class Unknown(val name: String) : ChatCommand
    data object Help : ChatCommand
}

/**
 * Minimal messenger-style slash commands that wrap the same [com.scrirc.engine.IrcCore]
 * calls as the UI buttons. A line that does not start with "/" is a plain message.
 *
 * Объект без состояния — чистая функция parse, которую легко тестировать.
 */
object ChatCommands {
    /**
     * Разбирает ввод пользователя в ChatCommand.
     *
     * Алгоритм:
     *  1. trim; пусто -> Empty; не начинается с «/» -> Send(вся строка);
     *  2. отрезаем ведущий «/», имя команды — до первого пробела, в нижнем регистре
     *     (так «/JOIN» и «/Join» работают одинаково), остаток — аргументы, trim;
     *  3. ветвление по имени; команды с обязательным аргументом при пустом остатке
     *     возвращают Help, а не ошибку.
     *
     * @param input сырая строка из поля ввода чата.
     * @return соответствующая ChatCommand; текст аргументов уже без лишних пробелов по краям.
     */
    fun parse(input: String): ChatCommand {
        val text = input.trim()
        if (text.isEmpty()) return ChatCommand.Empty
        // Строка без ведущего слэша — обычное сообщение (ведущие/хвостовые пробелы срезаны).
        if (!text.startsWith("/")) return ChatCommand.Send(text)

        // Отделяем имя команды от аргументов: всё до первого пробела — имя (case-insensitive),
        // всё после — аргументы (если пробела нет, аргументы пустые).
        val body = text.substring(1)
        val name = body.substringBefore(' ').lowercase()
        val rest = body.substringAfter(' ', "").trim()
        return when (name) {
            // /me без текста бессмысленно — показываем справку.
            "me" -> if (rest.isEmpty()) ChatCommand.Help else ChatCommand.Action(rest)
            // "/say" lets a literal message start with a slash.
            // Пустой /say тоже ничего не отправляет (Empty).
            "say" -> if (rest.isEmpty()) ChatCommand.Empty else ChatCommand.Send(rest)
            // Алиасы входа в канал: /join и короткий /j.
            "join", "j" -> if (rest.isEmpty()) ChatCommand.Help else ChatCommand.Join(rest)
            // Выход из канала: /leave и /part (классическое имя IRC-команды PART).
            "leave", "part" -> ChatCommand.Leave
            "close" -> ChatCommand.Close
            // /query и /q: ник — первое слово остатка; лишние слова игнорируются
            // (substringBefore(' ') не ругается на отсутствие пробела — вернёт весь остаток).
            "query", "q" -> {
                val nick = rest.substringBefore(' ')
                if (nick.isEmpty()) ChatCommand.Help else ChatCommand.Query(nick)
            }
            // /msg ник [текст]: ник — первое слово, всё остальное после первого пробела — текст.
            // Пустой текст превращается в null (просто открыть чат, без отправки).
            "msg" -> {
                val nick = rest.substringBefore(' ')
                val message = rest.substringAfter(' ', "").trim()
                if (nick.isEmpty()) ChatCommand.Help else ChatCommand.Query(nick, message.ifEmpty { null })
            }
            // /help и короткий /?.
            "help", "?" -> ChatCommand.Help
            // Неизвестная команда: отдаём имя (без «/») в нижнем регистре для сообщения об ошибке.
            else -> ChatCommand.Unknown(name)
        }
    }
}
