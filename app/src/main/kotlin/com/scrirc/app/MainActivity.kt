// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app

// ============================================================================
// Файл: MainActivity.kt
// Что это: единственная Activity приложения scrIRC (Single-Activity + Jetpack Compose).
// За что отвечает:
//   • применение сохранённого языка/локали ещё до загрузки ресурсов;
//   • edge-to-edge окно и выбор темы Material You по настройкам пользователя;
//   • запуск/остановка foreground-сервиса IRC после прохождения онбординга;
//   • переключение между онбордингом и экраном мессенджера;
//   • запрос разрешения POST_NOTIFICATIONS на Android 13+.
// Кто вызывает: система Android (точка входа указана в AndroidManifest.xml).
// Ключевые символы: MainActivity, OnboardingHost, NotificationPermissionRequest,
//                   applyLanguage.
// ============================================================================

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.scrirc.app.data.AppSettings
import com.scrirc.app.data.ThemeMode
import com.scrirc.app.i18n.AppLanguage
import com.scrirc.app.i18n.AppLocale
import com.scrirc.app.irc.IrcService
import com.scrirc.app.ui.messenger.MessengerScreen
import com.scrirc.app.ui.onboarding.OnboardingFlow
import com.scrirc.app.ui.onboarding.OnboardingViewModel
import com.scrirc.app.ui.theme.ScrirTheme

/**
 * Главная (и единственная) Activity приложения.
 *
 * Весь UI построен на Compose внутри [setContent]; Activity лишь держит окно,
 * локализованный контекст и связывает [AppContainer] с корневым Composable.
 * Навигации между отдельными Activity нет — экраны переключаются состоянием.
 */
class MainActivity : ComponentActivity() {
    /**
     * Переопределяет базовый контекст до того, как система создаст ресурсы Activity.
     *
     * [AppLocale.wrap] подменяет локаль конфигурации на выбранную пользователем
     * (или системную) — поэтому все обычные вызовы `stringResource(R.string.*)`
     * и `context.getString(...)` сразу получают строки нужного языка без
     * ручной подстановки словарей.
     */
    override fun attachBaseContext(newBase: Context) {
        // Apply the stored language before resources are resolved.
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    /**
     * Инициализация окна и корневого Compose-дерева.
     *
     * Побочные эффекты: включает режим edge-to-edge (контент рисуется под
     * системными барами), поднимает [ScrirTheme] и, в зависимости от состояния
     * онбординга, показывает либо мастер настройки, либо мессенджер.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Окно рисуется от края до края: сквозь прозрачные участки (например,
        // на приветственном экране) виден системный фон/обои. Отступы под
        // системные бары экраны добавляют сами через WindowInsets.safeDrawing.
        enableEdgeToEdge()

        // Ручной DI-контейнер из класса Application: репозитории, БД, IRC-сессии.
        val container = (application as ScrirApp).container

        setContent {
            // Настройки приходят асинхронно из DataStore (initialValue = null),
            // поэтому до первой эмиссии показываем пустую заглушку в цвете темы.
            val settings by container.settingsRepository.settings
                .collectAsStateWithLifecycle(initialValue = null)
            val current = settings

            // Тёмная тема: явный выбор пользователя или следование системе.
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (current?.themeMode ?: ThemeMode.SYSTEM) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            // Material You: динамические цвета с обоев (Android 12+) включаются
            // флагом dynamicColor; иначе используется статический акцент.
            ScrirTheme(
                darkTheme = darkTheme,
                dynamicColor = current?.dynamicColor ?: true,
                accentColor = current?.accentColor ?: com.scrirc.app.data.AccentColor.BLUE,
            ) {
                // Настройки ещё не загружены — ждём, не мелькая онбордингом.
                if (current == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                    )
                } else {
                    val appContext = LocalContext.current.applicationContext
                    val onboarding = !current.onboardingCompleted

                    // Keep connections in a foreground service as soon as the messenger is usable.
                    // Сервис держит IRC-соединения живыми в фоне; запускаем его только
                    // после онбординга и при наличии хотя бы одного сервера, иначе
                    // останавливаем, чтобы не висело лишнее уведомление.
                    LaunchedEffect(onboarding, current.servers) {
                        if (!onboarding && current.servers.isNotEmpty()) {
                            IrcService.start(appContext)
                        } else {
                            IrcService.stop(appContext)
                        }
                    }

                    if (onboarding) {
                        // Мастер первой настройки: язык, ник, серверы, тема.
                        OnboardingHost(
                            container = container,
                            initialSettings = current,
                            onLanguagePicked = ::applyLanguage,
                        )
                    } else {
                        // Основной экран мессенджера. Разрешение на уведомления
                        // просим только здесь — на экране онбординга оно не нужно.
                        NotificationPermissionRequest()
                        MessengerScreen(
                            container = container,
                            settings = current,
                            onLanguagePicked = ::applyLanguage,
                        )
                    }
                }
            }
        }
    }

    /**
     * Сохраняет выбранный язык и пересоздаёт Activity.
     *
     * Пересоздание нужно потому, что локаль применяется в [attachBaseContext]:
     * только новый экземпляр Activity получит ресурсы с новым языком.
     * Persists the chosen language and recreates the activity with new resources.
     */
    private fun applyLanguage(language: AppLanguage) {
        // Сначала пишем тег в SharedPreferences (его читает AppLocale.wrap),
        // затем recreate() заново проходит attachBaseContext с новым языком.
        AppLocale.save(this, language)
        recreate()
    }
}

/**
 * Обёртка-хост для онбординга: создаёт [OnboardingViewModel] вручную через
 * [viewModelFactory] (без Hilt) и связывает его состояние с [OnboardingFlow].
 *
 * @param container общий DI-контейнер приложения (нужен репозиторий настроек).
 * @param initialSettings текущие сохранённые настройки — из них ViewModel
 *        заполняет начальные значения (ник, серверы, тему), чтобы можно было
 *        пройти мастер повторно без потери данных.
 * @param onLanguagePicked колбэк смены языка (сохранение + recreate Activity).
 */
@Composable
private fun OnboardingHost(
    container: AppContainer,
    initialSettings: AppSettings,
    onLanguagePicked: (AppLanguage) -> Unit,
) {
    // Язык берём из уже обёрнутого контекста (см. attachBaseContext).
    val language = AppLocale.current(LocalContext.current)
    // Стабильный key = "onboarding" сохраняет один и тот же экземпляр ViewModel
    // при рекомпозициях и пересоздании Activity (в пределах одного процесса).
    val viewModel: OnboardingViewModel = viewModel(
        key = "onboarding",
        factory = viewModelFactory {
            initializer {
                OnboardingViewModel(
                    repository = container.settingsRepository,
                    initialSettings = initialSettings,
                    initialLanguage = language,
                )
            }
        },
    )
    // Состояние UI собирается с учётом жизненного цикла (не обновляется в фоне).
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    OnboardingFlow(
        ui = ui,
        viewModel = viewModel,
        onLanguagePicked = onLanguagePicked,
    )
}

/**
 * Запрашивает разрешение на уведомления (POST_NOTIFICATIONS) на Android 13+.
 * Asks for the notification permission on Android 13+ so the foreground-service notification is visible.
 *
 * Зачем: IRC-сессии работают в foreground-сервисе, а его уведомление (и
 * уведомления о новых сообщениях) не отображается без этого разрешения.
 * На Android 12 и ниже разрешение не требуется — функция сразу выходит.
 * Запрашиваем один раз за жизнь Activity (флаг `asked` переживает поворот
 * экрана благодаря rememberSaveable), чтобы не дёргать пользователя повторно.
 */
@Composable
private fun NotificationPermissionRequest() {
    // До Android 13 (TIRAMISU) POST_NOTIFICATIONS не существует.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    // Флаг «уже спрашивали»: сохраняется при повороте/пересоздании Activity.
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Спрашиваем только если ещё не спрашивали и разрешения нет.
        if (!asked &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            asked = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
