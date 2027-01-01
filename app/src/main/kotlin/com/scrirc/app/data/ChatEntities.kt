// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл: ChatEntities.kt
 * Слой: data (Room-сущности таблиц conversations и messages).
 * Назначение: описывает схему строк базы данных чатов и сообщений, используемую
 * DAO и ChatRepository.
 * Кто вызывает: AppDatabase регистрирует сущности, Room генерирует по ним схему;
 * ChatRepository создаёт и читает экземпляры.
 * Ключевые символы: MessageKind, ConversationEntity, MessageEntity.
 */
package com.scrirc.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Строковые константы для колонки [MessageEntity.kind].
 *
 * Хранятся строками (а не enum), чтобы схема БД оставалась стабильной при
 * добавлении новых типов без миграции.
 */
/** Kinds of rows stored in [MessageEntity.kind]. */
object MessageKind {
    /** Обычное текстовое сообщение (PRIVMSG). */
    const val TEXT = "text"
    /** Действие / CTCP ACTION (`/me ...`), отображается от третьего лица. */
    const val ACTION = "action"
    /** Уведомление NOTICE или служебная ошибка сервера. */
    const val NOTICE = "notice"
}

/**
 * One chat in the list: a joined channel or a private conversation with a user.
 * [server] is the host of the IRC network the chat belongs to.
 *
 * Первичный ключ составной: `(server, target)`. Пара определяет чат уникально,
 * при этом поиск по target в DAO идёт с `COLLATE NOCASE`.
 *
 * @property server нормализованный хост IRC-сети (ключ сервера в настройках).
 * @property target канал (`#...`) или ник собеседника для приватного диалога.
 * @property isPrivate true для личных сообщений, false для каналов.
 * @property title отображаемое название чата (обычно совпадает с target).
 * @property topic текущая тема канала; null/пусто — тема не задана.
 * @property lastText текст последнего сообщения для превью в списке чатов.
 * @property lastSender ник автора последнего сообщения (пустой у системных).
 * @property lastTimestamp время последнего сообщения в epoch millis; 0 — пусто.
 * @property unreadCount число непрочитанных сообщений (растёт, пока чат не открыт).
 * @property joined оставлен ли чат подключённым (канал пере-вступается при реконнекте).
 * @property updatedAt служебная метка времени последнего обновления строки.
 */
@Entity(tableName = "conversations", primaryKeys = ["server", "target"])
data class ConversationEntity(
    val server: String,
    val target: String,
    val isPrivate: Boolean,
    val title: String,
    val topic: String? = null,
    val lastText: String? = null,
    val lastSender: String? = null,
    val lastTimestamp: Long = 0L,
    val unreadCount: Int = 0,
    /** For channels: still joined (re-joined automatically after reconnect). */
    val joined: Boolean = true,
    val updatedAt: Long = 0L,
)

/**
 * One message / action / notice line in a conversation.
 *
 * Индекс `(server, target, timestamp)` ускоряет основную выборку ленты чата и
 * поиск последнего сообщения. `id` — автоинкрементный локальный ключ, а не
 * серверный message-id (IRC-серверы обычно их не предоставляют).
 *
 * @property id локальный первичный ключ (0 до вставки — Room назначит сам).
 * @property server хост сервера, которому принадлежит сообщение.
 * @property target канал или ник собеседника.
 * @property sender ник отправителя; для системных ошибок/уведомлений может быть пустым.
 * @property text текст сообщения (эмодзи уже раскодированы через ScrircEmoji).
 * @property kind тип строки из [MessageKind].
 * @property timestamp время получения/отправки в epoch millis.
 * @property isPrivate признак приватного диалога.
 * @property pinnedAt время локального закрепления (0 — не закреплено).
 */
@Entity(
    tableName = "messages",
    indices = [Index(value = ["server", "target", "timestamp"])],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val server: String,
    val target: String,
    val sender: String,
    val text: String,
    val kind: String,
    val timestamp: Long,
    val isPrivate: Boolean,
    /** Epoch millis when the message was pinned locally, or 0 when not pinned. */
    val pinnedAt: Long = 0L,
)
