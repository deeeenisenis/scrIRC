// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл: ChatRepository.kt
 * Слой: data (репозиторий чатов поверх Room).
 * Назначение: единая точка доступа к истории сообщений и списку чатов для
 * IrcSessionManager и UI; поддерживает согласованность превью чата и счётчика
 * непрочитанных при вставке/удалении сообщений с помощью транзакций Room.
 * Кто вызывает: AppContainer создаёт репозиторий и передаёт его в
 * IrcSessionManager, ViewModel/UI и IrcService-связанный код читают Flow.
 * Ключевые символы: ChatRepository, recordMessage, deleteMessage, setPinned.
 */
package com.scrirc.app.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow

/**
 * Chat history and chat list backed by Room. Every record method keeps the
 * conversation preview / unread counter in sync with the inserted message.
 *
 * Репозиторий не является синглтоном сам по себе — экземпляр создаётся в
 * AppContainer и переиспользуется. Операции записи выполняются в корутинном
 * контексте вызывающего (suspend), а чтение списка/ленты отдаётся реактивными
 * Flow, которые Room обновляет при изменениях в БД.
 *
 * @param db экземпляр базы [AppDatabase], из которого берутся DAO.
 */
class ChatRepository(private val db: AppDatabase) {
    // DAO кэшируются в поля, чтобы не запрашивать их у Room на каждый вызов.
    private val conversations = db.conversationDao()
    private val messages = db.messageDao()

    /**
     * Реактивный поток всех чатов (для списка чатов). Порядок задаёт SQL:
     * сначала самые свежие по lastTimestamp, затем по имени.
     */
    val allConversations: Flow<List<ConversationEntity>> = conversations.observeAll()

    /**
     * Реактивная лента сообщений конкретного чата в хронологическом порядке.
     * @param server хост IRC-сети.
     * @param target канал или ник (регистр не важен благодаря COLLATE NOCASE).
     */
    fun messages(server: String, target: String): Flow<List<MessageEntity>> =
        messages.observe(server, target)

    /**
     * Creates the conversation if needed and marks it joined (the user is in the channel).
     *
     * Выполняется в транзакции, чтобы чтение и последующая запись не гонялись с
     * параллельными событиями (например, одновременным сообщением). Если чат уже
     * существует, сохраняет его историю/превью/непрочитанные и обновляет только
     * флаг приватности и joined; иначе создаёт новую строку с пустым превью.
     *
     * @param isPrivate true для приватного диалога, false для канала.
     */
    suspend fun openConversation(server: String, target: String, isPrivate: Boolean) {
        db.withTransaction {
            val existing = conversations.find(server, target)
            if (existing == null) {
                conversations.upsert(
                    ConversationEntity(
                        server = server,
                        target = target,
                        isPrivate = isPrivate,
                        title = target,
                        joined = true,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            } else {
                conversations.upsert(existing.copy(isPrivate = isPrivate, joined = true))
            }
        }
    }

    /**
     * Appends a message and updates the conversation preview. When
     * [createIfMissing] is false nothing is written if no such conversation
     * exists yet (used for notices that should not create chats).
     *
     * Вся операция атомарна (`withTransaction`): сначала читается/создаётся чат,
     * затем обновляется его превью и счётчик, и только потом вставляется строка
     * сообщения. Если что-то упадёт, Room откатит обе таблицы.
     *
     * Особенности:
     * - `storedTarget` берётся из уже существующей строки, чтобы сохранить
     *   исходный регистр названия канала/ника (поиск-то регистронезависимый);
     * - превью (`lastText`/`lastSender`/`lastTimestamp`) обновляется, только если
     *   новое сообщение не старше текущего последнего (защита от запоздавших
     *   событий из истории/реконнекта);
     * - `unreadCount` увеличивается на 1 при [markUnread] — вызывающий код сам
     *   решает, открыт ли чат у пользователя;
     * - `isPrivate` накапливается через OR, чтобы чат не потерял признак
     *   приватности; `joined` принудительно становится true.
     *
     * @param timestamp время сообщения в epoch millis.
     * @param createIfMissing если false и чата нет — вернуть false без записи
     *   (используется для NOTICE/ошибок, которые не должны плодить диалоги).
     * @return true, если сообщение и чат были записаны; false при отказе из-за
     *   отсутствующего чата и `createIfMissing = false`.
     */
    suspend fun recordMessage(
        server: String,
        target: String,
        sender: String,
        text: String,
        kind: String,
        isPrivate: Boolean,
        timestamp: Long,
        markUnread: Boolean,
        createIfMissing: Boolean = true,
    ): Boolean = db.withTransaction {
        val existing = conversations.find(server, target)
        if (existing == null && !createIfMissing) return@withTransaction false
        val storedTarget = existing?.target ?: target
        val base = existing ?: ConversationEntity(
            server = server,
            target = storedTarget,
            isPrivate = isPrivate,
            title = storedTarget,
            joined = true,
            updatedAt = timestamp,
        )
        val isNewest = timestamp >= base.lastTimestamp
        val updated = base.copy(
            isPrivate = base.isPrivate || isPrivate,
            joined = true,
            topic = base.topic,
            lastText = if (isNewest) text else base.lastText,
            lastSender = if (isNewest) sender else base.lastSender,
            lastTimestamp = if (isNewest) timestamp else base.lastTimestamp,
            unreadCount = base.unreadCount + if (markUnread) 1 else 0,
            updatedAt = System.currentTimeMillis(),
        )
        conversations.upsert(updated)
        messages.insert(
            MessageEntity(
                server = server,
                target = storedTarget,
                sender = sender,
                text = text,
                kind = kind,
                timestamp = timestamp,
                isPrivate = isPrivate,
            ),
        )
        true
    }

    /**
     * Обновляет тему канала в строке чата. Пустая/пробельная тема сохраняется
     * как null. Если чат ещё не создан, тихо игнорируется (без создания строки).
     * Выполняется в транзакции для согласованности чтения и записи.
     */
    suspend fun setTopic(server: String, channel: String, topic: String) {
        db.withTransaction {
            val existing = conversations.find(server, channel) ?: return@withTransaction
            conversations.upsert(existing.copy(topic = topic.ifBlank { null }))
        }
    }

    /** Сбрасывает счётчик непрочитанных у чата (одна SQL-операция, транзакция не нужна). */
    suspend fun clearUnread(server: String, target: String) {
        conversations.clearUnread(server, target)
    }

    /**
     * The user left (or was kicked from) a channel: drop it from the chat list.
     *
     * Удаляет и строку чата, и всю его историю сообщений одной транзакцией,
     * чтобы не осталось «осиротевших» сообщений без чата.
     */
    suspend fun removeConversation(server: String, target: String) {
        db.withTransaction {
            conversations.delete(server, target)
            messages.deleteFor(server, target)
        }
    }

    /**
     * The user removed a server: forget all of its chats and history.
     *
     * Каскадное удаление в двух таблицах в одной транзакции. Вызывается из
     * IrcSessionManager при исчезновении хоста из настроек.
     */
    suspend fun deleteServerData(server: String) {
        db.withTransaction {
            conversations.deleteForServer(server)
            messages.deleteForServer(server)
        }
    }

    /**
     * Каналы сервера, в которых пользователь состоит (joined = 1, не приватные),
     * для автоматического пере-входа после подключения/перезапуска.
     */
    suspend fun joinedChannels(server: String): List<ConversationEntity> =
        conversations.joinedChannels(server)

    /** Drops a conversation that never received a message (e.g. a JOIN the server refused). */
    suspend fun removeIfEmpty(server: String, target: String) {
        db.withTransaction { conversations.deleteIfEmpty(server, target) }
    }

    /**
     * Deletes one message from local history and refreshes the chat-list preview.
     *
     * В одной транзакции удаляет строку по id и пересчитывает превью: берёт
     * самое свежее оставшееся сообщение чата (`messages.latest`). Если сообщений
     * больше нет, превью очищается (text/sender = null, timestamp = 0).
     */
    suspend fun deleteMessage(message: MessageEntity) {
        db.withTransaction {
            messages.deleteById(message.id)
            val latest = messages.latest(message.server, message.target)
            conversations.updatePreview(
                server = message.server,
                target = message.target,
                text = latest?.text,
                sender = latest?.sender,
                timestamp = latest?.timestamp ?: 0L,
            )
        }
    }

    /**
     * Pins or unpins a message locally; pin time decides which pin is shown first.
     *
     * При закреплении записывает текущее время (больше значение — выше в списке
     * закреплённых), при снятии — 0. Операция затрагивает одну строку, поэтому
     * транзакция не требуется; Flow ленты обновится автоматически.
     */
    suspend fun setPinned(message: MessageEntity, pinned: Boolean) {
        messages.setPinned(message.id, if (pinned) System.currentTimeMillis() else 0L)
    }
}
