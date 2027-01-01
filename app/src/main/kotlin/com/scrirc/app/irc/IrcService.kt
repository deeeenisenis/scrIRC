// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл: IrcService.kt
 * Слой: irc (Android foreground-сервис поддержания соединений).
 * Назначение: удерживает процесс и IRC-сессии живыми в фоне через постоянное
 * foreground-уведомление типа specialUse, зеркалит состояние подключений в
 * уведомление и запускает IrcSessionManager.
 * Кто вызывает: UI/запуск приложения через IrcService.start(context);
 * остановка — IrcService.stop(context). Сам сервис обращается к AppContainer.
 * Ключевые символы: IrcService, onCreate, buildNotification, start, stop.
 */
package com.scrirc.app.irc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.scrirc.app.MainActivity
import com.scrirc.app.R
import com.scrirc.app.ScrirApp
import com.scrirc.engine.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the IRC sessions alive while the app is in the background by holding a
 * persistent (ongoing) foreground notification with the `specialUse` type.
 * The actual sessions live in [com.scrirc.app.AppContainer]; the service only
 * observes their state and mirrors it into the notification.
 *
 * Замечания по платформе:
 * - на Android 14+ (UPSIDE_DOWN_CAKE) для `startForeground` обязателен явный тип
 *   [ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE] (разрешён в манифесте
 *   свойством `android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE`); на более старых
 *   версиях передаётся 0 — тип не требуется;
 * - сервис не привязан (onBind возвращает null) и не держит собственных
 *   сокетов: всё сетевое состояние находится в IrcSessionManager, а сервис лишь
 *   собирает корутины через `states` и обновляет текст уведомления.
 */
class IrcService : Service() {
    // Скоуп живёт столько же, сколько сервис; SupervisorJob изолирует сбой
    // одной корутины, Main.immediate позволяет сразу работать с UI-потоком.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Контейнер приложения — единый владелец синглтонов (сессии, репозитории).
    private val container get() = (application as ScrirApp).container

    /**
     * Жизненный цикл сервиса: гарантирует запуск менеджера сессий, создаёт
     * канал уведомлений, немедленно переводит сервис в foreground (Android
     * требует сделать это за несколько секунд после старта) и подписывается на
     * поток состояний, чтобы обновлять уведомление при каждом изменении.
     */
    override fun onCreate() {
        super.onCreate()
        // start() идемпотентен, поэтому повторный onCreate безопасен.
        container.sessionManager.start()
        createChannel()
        // Пока состояние ещё не пришло, показываем «подключение».
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(connected = 0, pending = true),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )
        scope.launch {
            // Считаем количество реально подключённых серверов и наличие
            // «переходных» состояний (пробинг/подключение/реконнект).
            container.sessionManager.states.collect { states ->
                val connected = states.values.count { it is ConnectionState.Connected }
                val pending = states.values.any {
                    it is ConnectionState.Probing ||
                        it is ConnectionState.Connecting ||
                        it is ConnectionState.Reconnecting
                }
                val notification = buildNotification(connected = connected, pending = pending)
                // На Android 13+ без разрешения POST_NOTIFICATIONS обновление
                // может бросить исключение — глушим, чтобы не ронять сервис.
                runCatching {
                    NotificationManagerCompat.from(this@IrcService).notify(NOTIFICATION_ID, notification)
                }
            }
        }
    }

    /**
     * START_STICKY: если система выгрузит сервис из-за нехватки памяти, она
     * попытается пересоздать его с null-intent, что снова поднимет сессии.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    /** Сервис не поддерживает локальные биндинги: взаимодействие идёт через AppContainer. */
    override fun onBind(intent: Intent?): IBinder? = null

    /** Останавливает корутины-обозреватели при уничтожении сервиса. */
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Создаёт (или обновляет) низкоприоритетный канал уведомлений
     * `irc_connection`: IMPORTANCE_LOW — без звука и всплытия, бейдж отключён,
     * так как это постоянный индикатор работы сервиса, а не событие.
     */
    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notif_channel_name)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Собирает постоянное уведомление о состоянии IRC.
     *
     * Текст выбирается по приоритету: есть подключённые → «подключено N»;
     * иначе есть переходные состояния → «подключение»; иначе «отключено».
     *
     * @param connected число серверов в состоянии Connected.
     * @param pending true, если хотя бы один сервер подключается/пробуется/реконнектится.
     * @return готовое уведомление: ongoing, silent, без времени, категория
     *   SERVICE, с тапом, открывающим MainActivity (SINGLE_TOP, чтобы не
     *   плодить копии активити). FLAG_IMMUTABLE обязателен на Android 12+.
     */
    private fun buildNotification(connected: Int, pending: Boolean): Notification {
        val text = when {
            connected > 0 -> getString(R.string.notif_connected, connected)
            pending -> getString(R.string.notif_connecting)
            else -> getString(R.string.notif_disconnected)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            // На Android 12+ сразу показывать уведомление без 10-секундной задержки.
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** Константы уведомления и статические точки входа. */
    companion object {
        private const val CHANNEL_ID = "irc_connection"
        private const val NOTIFICATION_ID = 1001

        /**
         * Запускает foreground-сервис. `runCatching` подавляет исключения
         * (например, ForegroundServiceStartNotAllowedException при старте из
         * фона на Android 12+), чтобы вызов из UI/лейаута не падал.
         */
        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, IrcService::class.java))
            }
        }

        /** Останавливает сервис; ошибки завершения игнорируются. */
        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, IrcService::class.java)) }
        }
    }
}
