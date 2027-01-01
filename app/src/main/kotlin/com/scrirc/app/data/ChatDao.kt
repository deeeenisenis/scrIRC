// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл: ChatDao.kt
 * Слой: data (DAO Room для таблиц conversations и messages).
 * Назначение: объявляет SQL-запросы и операции вставки/удаления/обновления для
 * списка чатов и истории сообщений. Используется ChatRepository; сама логика
 * транзакций и синхронизации превью живёт в репозитории.
 * Ключевые символы: ConversationDao, MessageDao.
 *
 * Соглашения:
 * - `COLLATE NOCASE` в условиях сравнения `target` делает поиск канала/ника
 *   нечувствительным к регистру (IRC-каналы и ники регистронезависимы);
 * - функции, возвращающие Flow, реактивны: Room перезапрашивает данные при
 *   любом изменении затронутых таблиц;
 * - suspend-функции Room выполняет на собственном IO-пуле, вызывать их можно
 *   только из корутины (и не с главного потока напрямую).
 */
package com.scrirc.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * DAO таблицы `conversations` (список чатов).
 *
 * Каждая строка идентифицируется парой `(server, target)`, где server — хост
 * IRC-сети, target — канал (`#name`) или ник собеседника. Запросы по target
 * используют `COLLATE NOCASE`, поэтому `#Test` и `#test` считаются одним чатом.
 */
@Dao
interface ConversationDao {
    /**
     * Реактивно отдаёт все чаты, отсортированные по времени последнего
     * сообщения (новые сверху), а при равенстве — по имени без учёта регистра.
     * @return Flow, эмитящий новый список при каждом изменении таблицы.
     */
    @Query("SELECT * FROM conversations ORDER BY lastTimestamp DESC, target COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ConversationEntity>>

    /**
     * Находит чат по серверу и цели (без учёта регистра target).
     * @return сущность или null, если такого чата ещё нет. `LIMIT 1` страхует
     *   от неожиданных дублей при коллизии регистров.
     */
    @Query("SELECT * FROM conversations WHERE server = :server AND target = :target COLLATE NOCASE LIMIT 1")
    suspend fun find(server: String, target: String): ConversationEntity?

    /**
     * Вставляет новый чат или полностью перезаписывает существующий с тем же
     * первичным ключом `(server, target)` (стратегия REPLACE).
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversation: ConversationEntity)

    /** Удаляет один чат (само сообщение-превью; история удаляется отдельно через [MessageDao.deleteFor]). */
    @Query("DELETE FROM conversations WHERE server = :server AND target = :target COLLATE NOCASE")
    suspend fun delete(server: String, target: String)

    /** Удаляет все чаты указанного сервера (при удалении сервера из настроек). */
    @Query("DELETE FROM conversations WHERE server = :server")
    suspend fun deleteForServer(server: String)

    /** Сбрасывает счётчик непрочитанных сообщений чата в ноль (пользователь открыл чат). */
    @Query("UPDATE conversations SET unreadCount = 0 WHERE server = :server AND target = :target COLLATE NOCASE")
    suspend fun clearUnread(server: String, target: String)

    /**
     * Возвращает каналы сервера, которые пользователь всё ещё «в комнате»
     * (`joined = 1`) и которые не являются приватными диалогами. Используется
     * при повторном подключении, чтобы автоматически пере-вступить в каналы
     * после перезапуска приложения.
     */
    @Query("SELECT * FROM conversations WHERE server = :server AND joined = 1 AND isPrivate = 0 ORDER BY target COLLATE NOCASE ASC")
    suspend fun joinedChannels(server: String): List<ConversationEntity>

    /**
     * Удаляет чат, только если в таблице `messages` нет ни одного сообщения для
     * этой пары `(server, target)`. Нужен для очистки «пустых» чатов, например
     * после неудачного JOIN. Проверка и удаление атомарны внутри одного SQL.
     */
    @Query("DELETE FROM conversations WHERE server = :server AND target = :target COLLATE NOCASE AND NOT EXISTS (SELECT 1 FROM messages WHERE messages.server = :server AND messages.target = :target COLLATE NOCASE)")
    suspend fun deleteIfEmpty(server: String, target: String)

    /**
     * Обновляет превью чата (последний текст, отправитель, время) после
     * удаления сообщения или иных точечных правок.
     */
    @Query("UPDATE conversations SET lastText = :text, lastSender = :sender, lastTimestamp = :timestamp WHERE server = :server AND target = :target COLLATE NOCASE")
    suspend fun updatePreview(server: String, target: String, text: String?, sender: String?, timestamp: Long)
}

/**
 * DAO таблицы `messages` (история сообщений).
 *
 * Сообщения привязаны к чату парой `(server, target)`; сравнение target снова
 * регистронезависимое. Одиночные операции выполняются простыми запросами,
 * а составные сценарии (вставка сообщения вместе с обновлением чата, удаление
 * сообщения с пересчётом превью) оборачиваются в `withTransaction` в
 * [ChatRepository].
 */
@Dao
interface MessageDao {
    /**
     * Реактивный поток сообщений конкретного чата в хронологическом порядке.
     * При равных метках времени порядок стабилизируется по автоинкрементному id.
     */
    @Query("SELECT * FROM messages WHERE server = :server AND target = :target COLLATE NOCASE ORDER BY timestamp ASC, id ASC")
    fun observe(server: String, target: String): Flow<List<MessageEntity>>

    /**
     * Вставляет сообщение; `id` генерируется SQLite (autoGenerate).
     * @return идентификатор вставленной строки.
     */
    @Insert
    suspend fun insert(message: MessageEntity): Long

    /** Удаляет всю историю одного чата. */
    @Query("DELETE FROM messages WHERE server = :server AND target = :target COLLATE NOCASE")
    suspend fun deleteFor(server: String, target: String)

    /** Удаляет всю историю сообщений сервера. */
    @Query("DELETE FROM messages WHERE server = :server")
    suspend fun deleteForServer(server: String)

    /** Удаляет одно сообщение по первичному ключу. */
    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: Long)

    /**
     * Закрепляет или открепляет сообщение, записывая момент закрепления.
     * `pinnedAt = 0` означает «не закреплено», ненулевое значение — epoch millis.
     */
    @Query("UPDATE messages SET pinnedAt = :pinnedAt WHERE id = :id")
    suspend fun setPinned(id: Long, pinnedAt: Long)

    /**
     * Возвращает самое свежее сообщение чата (по времени, затем по id).
     * Используется после удаления сообщения, чтобы восстановить превью чата.
     */
    @Query("SELECT * FROM messages WHERE server = :server AND target = :target COLLATE NOCASE ORDER BY timestamp DESC, id DESC LIMIT 1")
    suspend fun latest(server: String, target: String): MessageEntity?
}
