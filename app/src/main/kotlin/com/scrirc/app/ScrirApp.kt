// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app

// ============================================================================
// Файл: ScrirApp.kt
// Что это: класс Application и ручной DI-контейнер приложения.
// За что отвечает:
//   • AppContainer создаёт и хранит синглтоны (настройки, Room-БД, чаты,
//     звук, менеджер IRC-сессий) без сторонних DI-фреймворков;
//   • ScrirApp поднимает контейнер лениво и запускает наблюдение за настройками
//     при старте процесса.
// Кто вызывает: система Android (android:name=".ScrirApp" в манифесте);
//               MainActivity берёт `(application as ScrirApp).container`.
// Ключевые символы: AppContainer, ScrirApp.
// ============================================================================

import android.app.Application
import com.scrirc.app.data.AppDatabase
import com.scrirc.app.data.ChatRepository
import com.scrirc.app.data.SettingsRepository
import com.scrirc.app.irc.IrcSessionManager
import com.scrirc.app.irc.SoundPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Ручной контейнер зависимостей (manual DI, без Hilt/Koin).
 * Manual dependency container (no DI framework).
 *
 * Создаётся один раз на процесс в [ScrirApp.container]; все поля — обычные
 * `val`, инициализируемые в порядке объявления. Благодаря этому один и тот же
 * экземпляр репозиториев/менеджеров видят и UI, и foreground-сервис IRC.
 *
 * @param application контекст приложения (нужен DataStore, Room и звуку).
 */
class AppContainer(application: Application) {
    /**
     * Lives as long as the process; sessions and persistence run here.
     *
     * Корневая корутин-область на всё время жизни процесса: [SupervisorJob]
     * не даёт падению одной корутины (например, сорвавшемуся соединению)
     * отменить остальные, а [Dispatchers.Default] уводит работу с сети/БД
     * с главного потока.
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Настройки пользователя (DataStore): тема, язык, ник, серверы и т.д. */
    val settingsRepository: SettingsRepository = SettingsRepository(application)

    /** Локальная база Room с историей чатов и списками каналов. */
    val database: AppDatabase = AppDatabase.create(application)

    /** Репозиторий сообщений/чатов поверх [database]. */
    val chatRepository: ChatRepository = ChatRepository(database)

    /** Проигрыватель звуков новых сообщений и упоминаний. */
    val soundPlayer: SoundPlayer = SoundPlayer(application)

    /** Управляет IRC-сессиями (подключение, переподключение, фоновый сервис). */
    val sessionManager: IrcSessionManager =
        IrcSessionManager(settingsRepository, chatRepository, appScope, soundPlayer)

    init {
        // Re-encrypt server passwords left in the legacy Base64 format. Best-effort:
        // legacy entries stay readable if the Keystore is temporarily unavailable.
        appScope.launch { runCatching { settingsRepository.migrateLegacyPasswords() } }
    }
}

/**
 * Класс приложения scrIRC.
 *
 * Точка входа процесса: создаёт [AppContainer] и запускает [IrcSessionManager],
 * который сам следит за настройками и поднимает сессии, когда онбординг пройден.
 */
class ScrirApp : Application() {
    /**
     * Ленивый контейнер зависимостей: создаётся при первом обращении (обычно
     * из [MainActivity] или [onCreate]). `lazy` по умолчанию потокобезопасен.
     */
    val container: AppContainer by lazy { AppContainer(this) }

    /**
     * Вызывается системой при старте процесса до создания Activity.
     *
     * Побочный эффект: запускает наблюдение за настройками в менеджере сессий —
     * при завершённом онбординге он сам подключит сохранённые серверы.
     */
    override fun onCreate() {
        super.onCreate()
        // Starts observing settings; sessions begin as soon as onboarding is complete.
        container.sessionManager.start()
    }
}
