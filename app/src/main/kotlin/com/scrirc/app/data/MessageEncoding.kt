// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл: MessageEncoding.kt
 * Слой: data (настройка кодировки IRC-трафика).
 * Назначение: перечисляет поддерживаемые кодировки обмена IRC и преобразует
 * их имена в Java Charset для движка/транскодера.
 * Кто вызывает: AppSettings хранит выбранное значение; SettingsRepository
 * сериализует charsetName в DataStore; IrcSessionManager передаёт charset в
 * ServerProfile движка.
 * Ключевые символы: MessageEncoding, charset, fromName.
 */
package com.scrirc.app.data

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Wire charset of IRC messages. KICL speaks UTF-8 only, so for any value other
 * than [UTF_8] the engine relays the connection through a loopback transcoder.
 * [charsetName] is stored in DataStore and resolved via [Charset.forName].
 *
 * Константы:
 * - [UTF_8] — современный стандарт IRC (UTF-8);
 * - [WINDOWS_1251] — кириллица Windows-1251, частая на рунете/старых сетях;
 * - [KOI8_R] — историческая кириллическая кодировка русских IRC-серверов;
 * - [CP866] — DOS-кириллица (IBM866), встречается на старых узлах;
 * - [ISO_8859_1] — западноевропейская Latin-1.
 *
 * Для любой кодировки, отличной от UTF-8, KICL не умеет писать/читать напрямую,
 * поэтому движок поднимает локальный loopback-прокси, который перекодирует
 * байты между выбранной кодировкой и UTF-8 «на лету».
 *
 * @property charsetName каноническое имя для `Charset.forName` и ключ в DataStore.
 */
enum class MessageEncoding(val charsetName: String) {
    /** Современная основная кодировка IRC; передаётся в движок напрямую без прокси. */
    UTF_8("UTF-8"),
    /** Кириллица Windows-1251. */
    WINDOWS_1251("windows-1251"),
    /** Кириллица KOI8-R (распространена на классических рунет-серверах). */
    KOI8_R("KOI8-R"),
    /** Кириллица CP866 / IBM866. */
    CP866("IBM866"),
    /** Западноевропейская ISO-8859-1 (Latin-1). */
    ISO_8859_1("ISO-8859-1"),
    ;

    /**
     * Ленивое получение Java-[Charset] по [charsetName].
     *
     * Если JDK/Android не знает указанное имя (маловероятно, но возможно на
     * урезанных рантаймах), `runCatching` перехватывает исключение и безопасно
     * откатывается на UTF-8, чтобы подключение не падало.
     */
    val charset: Charset
        get() = runCatching { Charset.forName(charsetName) }.getOrDefault(StandardCharsets.UTF_8)

    /**
     * Разбирает сохранённое в DataStore имя кодировки обратно в enum.
     * Сравнение регистронезависимое; null или неизвестное имя дают [UTF_8].
     */
    companion object {
        fun fromName(name: String?): MessageEncoding =
            entries.firstOrNull { it.charsetName.equals(name, ignoreCase = true) } ?: UTF_8
    }
}
