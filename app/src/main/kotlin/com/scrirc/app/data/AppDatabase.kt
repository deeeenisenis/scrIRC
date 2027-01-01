// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.data

// ============================================================================
// Файл: AppDatabase.kt
// Что это: локальная база данных Room (файл `scrirc.db`).
// За что отвечает: сущности ConversationEntity/MessageEntity, DAO истории,
//   миграции схемы (v2 добавила `messages.pinnedAt` для закреплённых сообщений).
// Кто вызывает: ScrircApp (создаёт singleton), ChatRepository.
// Ключевые символы: AppDatabase, MIGRATION_1_2, create().
// ============================================================================

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConversationEntity::class, MessageEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao

    companion object {
        /** v2: per-message pin timestamp (0 = not pinned). */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN pinnedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "scrirc.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
