// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.i18n

// ============================================================================
// Файл: AppLanguage.kt
// Что это: список поддерживаемых языков и утилита применения локали.
// За что отвечает:
//   • AppLanguage — enum языков с BCP-47 тегами (ru, en-US, zh-CN, de, ar),
//     сопоставлением тега/системной локали и резервным английским;
//   • AppLocale — синхронное хранение выбранного языка в SharedPreferences и
//     обёртка Context с подменённой локалью (вызывается из MainActivity).
// Кто вызывает: MainActivity (attachBaseContext, applyLanguage, OnboardingHost),
//               SettingsPane/OnboardingViewModel (чтение и смена языка).
// Ключевые символы: AppLanguage, AppLanguage.fromTag/systemDefault, AppLocale.
// ============================================================================

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

/**
 * Языки, которые поставляет scrIRC.
 * Languages shipped with scrIRC. The value order is also the picker order.
 *
 * Порядок объявления одновременно задаёт порядок пунктов в списке выбора
 * языка (и в онбординге, и в настройках), поэтому менять его стоит осознанно.
 *
 * @property tag BCP-47-тег, который хранится в настройках и передаётся в Locale.
 */
enum class AppLanguage(val tag: String) {
    /** Русский. */
    RU("ru"),

    /** Английский (США) — также резервный язык приложения. */
    EN("en-US"),

    /** Китайский упрощённый (материковый Китай). */
    ZH("zh-CN"),

    /** Немецкий. */
    DE("de"),

    /** Арабский (письменность справа налево). */
    AR("ar"),
    ;

    /** Java-локаль, соответствующая тегу; используется для ресурсов и форматирования дат. */
    val locale: Locale get() = Locale.forLanguageTag(tag)

    companion object {
        /** Язык по умолчанию, если определить пользовательский/системный не удалось. */
        val fallback: AppLanguage = EN

        /**
         * Ищет язык по сохранённому или системному тегу.
         * Matches a stored tag ("zh-CN") or a language-only tag ("ru").
         *
         * Сначала сравнивает тег целиком без учёта регистра (точное совпадение
         * вроде "en-US"), затем — только языковую часть до дефиса ("zh-CN" → "zh",
         * "ru-RU" → "ru"), что позволяет принимать любые региональные варианты.
         *
         * @return найденный [AppLanguage] либо `null`, если язык не поддерживается.
         */
        fun fromTag(tag: String?): AppLanguage? {
            if (tag.isNullOrBlank()) return null
            entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) }?.let { return it }
            val language = tag.substringBefore('-').lowercase()
            return entries.firstOrNull { it.locale.language.lowercase() == language }
        }

        /**
         * Подбирает язык под локаль устройства.
         * Best match for the device language; unsupported locales fall back to English.
         *
         * @param locale локаль системы (по умолчанию текущая локаль JVM).
         * @return поддерживаемый язык или [fallback] (английский).
         */
        fun systemDefault(locale: Locale = Locale.getDefault()): AppLanguage =
            fromTag(locale.language) ?: fallback
    }
}

/**
 * Применяет выбранный пользователем язык до чтения ресурсов Activity.
 * Applies the user's language choice before the activity's resources are read,
 * so plain `stringResource(R.string.*)` lookups always use the chosen locale.
 *
 * The tag is mirrored in SharedPreferences (not DataStore) on purpose: it must be
 * readable synchronously inside `Activity.attachBaseContext`.
 *
 * Хранилище намеренно синхронное (SharedPreferences, а не DataStore):
 * `attachBaseContext` обязан получить локаль немедленно, без suspend-вызовов,
 * иначе первый кадр успеет отрисоваться на языке системы.
 */
object AppLocale {
    /** Имя файла SharedPreferences с выбранным языком. */
    private const val PREFS = "scrirc_locale"

    /** Ключ, под которым лежит BCP-47-тег языка (например, "zh-CN"). */
    private const val KEY_TAG = "language_tag"

    /**
     * Читает сохранённый язык без обращения к DataStore.
     *
     * @return выбранный язык или `null`, если пользователь его ещё не сохранял
     *         (или сохранён неизвестный тег).
     */
    fun storedLanguage(context: Context): AppLanguage? =
        AppLanguage.fromTag(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TAG, null),
        )

    /**
     * Текущий язык приложения: сохранённый выбор пользователя, а при его
     * отсутствии — лучший матч под системную локаль ([AppLanguage.systemDefault]).
     */
    fun current(context: Context): AppLanguage = storedLanguage(context) ?: AppLanguage.systemDefault()

    /**
     * Сохраняет выбранный язык в SharedPreferences.
     *
     * Используется `apply()` (асинхронная запись в память + фон на диск):
     * к моменту вызова `recreate()` значение уже видно в памяти процесса.
     */
    fun save(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TAG, language.tag)
            .apply()
    }

    /**
     * Оборачивает [base] контекстом с сохранённой (или системной) локалью.
     * Wraps [base] with the stored (or device-matched) locale.
     *
     * Вызывается из `Activity.attachBaseContext`.
     */
    fun wrap(base: Context): Context = wrap(base, current(base))

    /**
     * Создаёт копию контекста с принудительно заданной локалью [language].
     *
     * Побочные эффекты: обновляет глобальную локаль JVM (`Locale.setDefault`),
     * чтобы форматирование дат/чисел через `SimpleDateFormat`, `String.format`
     * и т.п. тоже следовало выбранному языку, и возвращает новый контекст,
     * у которого ресурсы (`strings.xml` из values-<locale>) соответствуют языку.
     * Исходный [base] не мутируется — `createConfigurationContext` создаёт копию.
     */
    fun wrap(base: Context, language: AppLanguage): Context {
        val locale = language.locale
        // Глобальная локаль JVM: влияет на форматтеры вне Android-ресурсов.
        Locale.setDefault(locale)
        // Копируем текущую конфигурацию (ориентация, плотность и т.д.) и меняем
        // только локаль, чтобы не потерять остальные параметры устройства.
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(locale)
        configuration.setLocales(LocaleList(locale))
        return base.createConfigurationContext(configuration)
    }
}
