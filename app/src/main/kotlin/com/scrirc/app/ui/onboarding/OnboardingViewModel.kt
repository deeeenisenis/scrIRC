// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.onboarding

// ============================================================================
// Файл: OnboardingViewModel.kt
// Что это: состояние и бизнес-логика мастера первой настройки (онбординга).
// За что отвечает:
//   • перечисление шагов OnboardingStep и счётчик прогресса «Шаг X из N»;
//   • неизменяемое состояние UI OnboardingUiState (язык, ник, серверы, тема);
//   • переходы вперёд/назад, валидация ника, нормализация хостов серверов;
//   • немедленное сохранение введённых данных в SettingsRepository.
// Кто вызывает: MainActivity.OnboardingHost (создаёт ViewModel вручную) и
//               OnboardingFlow (читает ui, дёргает методы).
// Ключевые символы: OnboardingStep, OnboardingUiState, OnboardingViewModel,
//                   validNick, normalizeHost.
// ============================================================================

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scrirc.app.data.AppSettings
import com.scrirc.app.data.HostFormat
import com.scrirc.app.data.SettingsRepository
import com.scrirc.app.data.ThemeMode
import com.scrirc.app.i18n.AppLanguage
import com.scrirc.engine.IrcNames
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Шаги мастера онбординга в порядке прохождения.
 *
 * [WELCOME] — анимированный приветственный экран (не входит в прогресс-бар),
 * далее четыре шага настройки: язык, личность (ник/realname), серверы, тема.
 */
enum class OnboardingStep {
    /** Приветствие с обоями и печатающимся текстом; стрелка ведёт к настройке. */
    WELCOME,

    /** Выбор языка интерфейса (пересоздаёт Activity при смене). */
    LANGUAGE,

    /** Ввод ника и настоящего имени (realname) для IRC. */
    IDENTITY,

    /** Выбор серверов из пресетов и/или добавление своих хостов. */
    SERVERS,

    /** Выбор темы (системная/светлая/тёмная) и динамических цветов Material You. */
    THEME,
    ;

    companion object {
        /**
         * Шаги, которые учитываются в прогрессе «Шаг X из N» (Welcome — вступление).
         * Steps that count towards the "Step X of N" progress (Welcome is the intro).
         */
        val setupSteps: List<OnboardingStep> = listOf(LANGUAGE, IDENTITY, SERVERS, THEME)
    }
}

/**
 * Снимок состояния UI онбординга (иммутабельный data class).
 *
 * @property step текущий шаг мастера; старт всегда с [OnboardingStep.WELCOME].
 * @property language выбранный язык интерфейса.
 * @property nick введённый ник (может быть невалидным до проверки).
 * @property realName настоящее имя для IRC (realname), необязательное.
 * @property nickError показывать ли ошибку валидации ника под полем.
 * @property servers выбранные хосты серверов (в порядке добавления).
 * @property customServerInput текст в поле ручного ввода сервера.
 * @property themeMode выбранный режим темы.
 * @property dynamicColor включены ли динамические цвета Material You (Android 12+).
 */
data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val language: AppLanguage,
    val nick: String = "",
    val realName: String = "",
    val nickError: Boolean = false,
    val servers: List<String> = emptyList(),
    val webSocketUrls: Map<String, String> = emptyMap(),
    val customServerInput: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
) {
    /** Номер текущего шага настройки для «Шаг X из N» (1..4; у Welcome тоже 1). */
    val stepNumber: Int get() = OnboardingStep.setupSteps.indexOf(step) + 1

    /** Общее число шагов настройки (без приветствия) — 4. */
    val stepCount: Int get() = OnboardingStep.setupSteps.size
}

/**
 * ViewModel мастера онбординга.
 *
 * Хранит единственный [StateFlow] с [OnboardingUiState] и обрабатывает действия
 * пользователя. Все изменения настроек сразу же асинхронно пишутся в
 * [SettingsRepository] (DataStore), поэтому при внезапном закрытии приложения
 * введённые данные не теряются; поле «шаг» при этом не сохраняется — при
 * повторном входе мастер снова откроется с приветствия.
 *
 * @param repository репозиторий настроек для сохранения языка/ника/серверов/темы.
 * @param initialSettings текущие сохранённые настройки — начальное заполнение
 *        полей (чтобы повторное прохождение не затирало уже введённое).
 * @param initialLanguage язык, определённый по текущей локали/сохранённому выбору.
 */
class OnboardingViewModel(
    private val repository: SettingsRepository,
    initialSettings: AppSettings,
    initialLanguage: AppLanguage,
) : ViewModel() {

    // Приватный изменяемый поток; наружу отдаётся только read-only StateFlow.
    private val _ui = MutableStateFlow(
        OnboardingUiState(
            step = OnboardingStep.WELCOME,
            language = initialLanguage,
            nick = initialSettings.nick,
            realName = initialSettings.realName,
            servers = initialSettings.servers,
            webSocketUrls = initialSettings.webSocketUrls,
            themeMode = initialSettings.themeMode,
            dynamicColor = initialSettings.dynamicColor,
        ),
    )

    /** Публичное состояние UI для подписки из Compose. */
    val ui: StateFlow<OnboardingUiState> = _ui.asStateFlow()

    /**
     * Переход с приветственного экрана к первому шагу настройки (язык).
     * Идемпотентно: если мы уже не на WELCOME, состояние не меняется.
     */
    fun start() {
        _ui.update { if (it.step == OnboardingStep.WELCOME) it.copy(step = OnboardingStep.LANGUAGE) else it }
    }

    /**
     * Кнопка «Далее» на текущем шаге.
     *
     * Особенности: на шаге IDENTITY сначала валидируется ник ([submitIdentity]);
     * на последнем шаге THEME вызывает [finish] — сохранение флага завершения
     * онбординга (после чего MainActivity покажет мессенджер).
     */
    fun next() {
        val state = _ui.value
        when (state.step) {
            OnboardingStep.WELCOME -> start()
            OnboardingStep.LANGUAGE -> _ui.update { it.copy(step = OnboardingStep.IDENTITY) }
            OnboardingStep.IDENTITY -> submitIdentity()
            OnboardingStep.SERVERS -> _ui.update { it.copy(step = OnboardingStep.THEME) }
            OnboardingStep.THEME -> finish()
        }
    }

    /**
     * Кнопка «Назад» и системная кнопка Back (см. BackHandler в OnboardingFlow).
     * С WELCOME никуда не уходит (остаётся на месте). Изменения данных при этом
     * не откатываются — уже сохранённые настройки остаются в силе.
     */
    fun back() {
        _ui.update { state ->
            val previous = when (state.step) {
                OnboardingStep.WELCOME -> OnboardingStep.WELCOME
                OnboardingStep.LANGUAGE -> OnboardingStep.WELCOME
                OnboardingStep.IDENTITY -> OnboardingStep.LANGUAGE
                OnboardingStep.SERVERS -> OnboardingStep.IDENTITY
                OnboardingStep.THEME -> OnboardingStep.SERVERS
            }
            state.copy(step = previous)
        }
    }

    /** Выбирает язык в UI-состоянии; само применение языка (recreate) делает экран. */
    fun selectLanguage(language: AppLanguage) {
        _ui.update { it.copy(language = language) }
    }

    /**
     * Обновляет поле ника при вводе. Ошибка валидации сбрасывается, как только
     * пользователь начинает исправлять ник.
     */
    fun updateNick(value: String) {
        _ui.update { it.copy(nick = value, nickError = false) }
    }

    /** Обновляет поле настоящего имени (realname). */
    fun updateRealName(value: String) {
        _ui.update { it.copy(realName = value) }
    }

    /**
     * Валидирует и сохраняет ник/realname при нажатии «Далее» на шаге IDENTITY.
     *
     * Если ник не прошёл [validNick], выставляет `nickError = true` и остаётся
     * на том же шаге. Иначе нормализует данные, сдвигает шаг на SERVERS и
     * запускает асинхронное сохранение в репозиторий.
     */
    private fun submitIdentity() {
        val state = _ui.value
        val nick = validNick(state.nick)
        if (nick == null) {
            _ui.update { it.copy(nickError = true) }
            return
        }
        val realName = state.realName.trim()
        _ui.update { it.copy(nick = nick, realName = realName, nickError = false, step = OnboardingStep.SERVERS) }
        // Запись в DataStore — suspend, поэтому в viewModelScope (переживёт
        // уход с экрана в пределах жизненного цикла ViewModel).
        viewModelScope.launch { repository.saveIdentity(nick, realName) }
    }

    /** Обновляет текст поля ручного ввода сервера (без валидации до нажатия «Добавить»). */
    fun updateCustomServerInput(value: String) {
        _ui.update { it.copy(customServerInput = value) }
    }

    /**
     * Добавляет хост, введённый в поле произвольного сервера, нормализуя его.
     * Adds the host typed into the custom-server field, normalising it.
     *
     * Невалидный ввод (не проходит [normalizeHost]) молча игнорируется —
     * кнопка добавления в UI при этом всё равно неактивна. Дубликат не
     * добавляется, но поле ввода очищается в любом случае. После изменения
     * списка серверов вызывает [persistServers].
     */
    fun addCustomServer() {
        val address = HostFormat.parseServerAddress(_ui.value.customServerInput) ?: return
        val host = address.host
        _ui.update { state ->
            if (host in state.servers) {
                state.copy(customServerInput = "")
            } else {
                state.copy(
                    servers = state.servers + host,
                    webSocketUrls = state.webSocketUrls.toMutableMap().apply {
                        if (address.webSocketUrl == null) remove(host) else put(host, address.webSocketUrl)
                    },
                    customServerInput = "",
                )
            }
        }
        persistServers()
    }

    /**
     * Переключает пресет-сервер: добавляет хост, если его нет, или удаляет,
     * если уже выбран. Затем сохраняет список серверов.
     */
    fun toggleServer(host: String) {
        _ui.update { state ->
            val servers = if (host in state.servers) state.servers - host else state.servers + host
            state.copy(
                servers = servers,
                webSocketUrls = if (host in servers) state.webSocketUrls else state.webSocketUrls - host,
            )
        }
        persistServers()
    }

    /** Удаляет хост из выбранных серверов и сохраняет список. */
    fun removeServer(host: String) {
        _ui.update { state -> state.copy(servers = state.servers - host, webSocketUrls = state.webSocketUrls - host) }
        persistServers()
    }

    /** Асинхронно сохраняет текущий список серверов в репозиторий. */
    private fun persistServers() {
        val state = _ui.value
        viewModelScope.launch { repository.saveServers(state.servers, state.webSocketUrls) }
    }

    /**
     * Запоминает выбранный режим темы (системная/светлая/тёмная).
     * Немедленно применяет его к UI и асинхронно сохраняет в настройки;
     * MainActivity перечитает поток настроек и переключит тему.
     */
    fun setThemeMode(mode: ThemeMode) {
        _ui.update { it.copy(themeMode = mode) }
        viewModelScope.launch { repository.saveThemeMode(mode) }
    }

    /**
     * Включает/выключает динамические цвета Material You (Android 12+).
     * Также сразу сохраняет выбор в настройки.
     */
    fun setDynamicColor(enabled: Boolean) {
        _ui.update { it.copy(dynamicColor = enabled) }
        viewModelScope.launch { repository.saveDynamicColor(enabled) }
    }

    /**
     * Завершает онбординг: выставляет сохранённый флаг `onboardingCompleted`.
     * После обновления потока настроек MainActivity переключится на мессенджер
     * и запустит IRC-сервис, если серверы выбраны.
     */
    private fun finish() {
        viewModelScope.launch { repository.completeOnboarding() }
    }

    companion object {
        /**
         * Проверяет и нормализует IRC-ник.
         * A nickname accepted by the engine's IRC sanitizer without silent changes.
         *
         * Ник считается корректным, только если:
         *  - движковый санитайзер [IrcNames.sanitizeNick] не вернул null;
         *  - после санитайза строка не изменилась (иначе сервер/движок молча
         *    подменил бы ник — лучше явно попросить пользователя исправить);
         *  - в нике нет пробельных символов.
         *
         * @param input сырой ввод пользователя.
         * @return обрезанный ник или `null`, если ник недопустим.
         */
        fun validNick(input: String): String? {
            val trimmed = input.trim()
            val sanitized = IrcNames.sanitizeNick(trimmed) ?: return null
            if (sanitized != trimmed) return null
            if (trimmed.any { it.isWhitespace() }) return null
            return trimmed
        }

        /**
         * Нормализует ввод хоста сервера.
         * Turns "irc://Example.org/" or "  example.org " into "example.org".
         *
         * Делегирует в [HostFormat.normalizeHost]: снимает схему, путь и якорь,
         * приводит к нижнему регистру и проверяет допустимость символов.
         *
         * @return нормализованный хост или `null`, если ввод некорректен.
         */
        fun normalizeHost(input: String): String? = HostFormat.normalizeHost(input)
    }
}
