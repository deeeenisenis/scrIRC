// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

@file:OptIn(ExperimentalMaterial3Api::class)

package com.scrirc.app.ui.messenger

/*
 * SettingsPane.kt — вкладка «Настройки» (MessengerTab.SETTINGS) и экран настроек из онбординга.
 *
 * Назначение: единый экран настроек приложения — профиль (ник/реальное имя), внешний вид
 * (тема System/Light/Dark, динамические цвета Material You, акцентная палитра, язык),
 * звуки, кодировка сообщений (ручная/автоопределение), экспериментальные функции
 * (авто-вход в чаты, мульти-чат, боковой чат, белый список серверов) и раздел «О приложении»
 * с лицензиями.
 *
 * Кто вызывает: MessengerScreen (вкладка SETTINGS в компактной и широкой раскладках) и
 * онбординг (экран настроек с кнопкой «назад», когда передан onBack).
 *
 * Ключевые символы:
 *  - SettingsPane      — корневой composable: прокручиваемая колонка карточек-секций и все диалоги;
 *  - ToggleRow         — переиспользуемая строка «заголовок + описание + Switch»;
 *  - SectionLabel      — заголовок секции (primary, titleMedium);
 *  - themeLabel / languageLabel / encodingLabel / accentLabel — маппинг enum -> строковый ресурс;
 *  - EditProfileDialog, AccentDialog, WhitelistDialog, EncodingDialog, LanguageDialog —
 *    модальные диалоги выбора/редактирования, состояние которых живёт в SettingsPane.
 *  - LicensesDialog    — вызывается из секции «О приложении» (см. LicensesDialog.kt).
 */

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrirc.app.R
import com.scrirc.app.data.AccentColor
import com.scrirc.app.data.AppSettings
import com.scrirc.app.data.MessageEncoding
import com.scrirc.app.data.ThemeMode
import com.scrirc.app.i18n.AppLanguage
import com.scrirc.app.i18n.AppLocale
import com.scrirc.app.ui.theme.previewColor
import kotlinx.coroutines.launch

/**
 * Settings screen: profile, theme + Material You, interface language, message encoding and about.
 *
 * @param settings снимок настроек из SettingsRepository (ник, тема, язык, кодировка, флаги).
 * @param viewModel приёмник изменений: каждый переключатель/выбор сразу сохраняет значение
 *   через свой метод (setThemeMode, setEncoding, setWhitelistEnabled и т.д.).
 * @param snackbarHostState общий SnackbarHost — для подтверждений «Сохранено» и
 *   «Кодировка применена».
 * @param onLanguagePicked вызывается, когда пользователь выбрал ДРУГОЙ язык; смена языка
 *   требует пересоздания Activity/локали, поэтому выполняется снаружи (в оболочке).
 * @param modifier модификатор корневого Box.
 * @param onBack необязательная кнопка «назад» слева от заголовка (используется в онбординге;
 *   во вкладке настроек равна null, кнопки нет).
 *
 * Состояние: флаги открытых диалогов хранятся в rememberSaveable (переживают поворот экрана);
 * сама карточка настроек — обычная прокручиваемая колонка с максимальной шириной 720.dp,
 * чтобы на планшетах контент не растягивался на всю ширину.
 */
@Composable
internal fun SettingsPane(
    settings: AppSettings,
    viewModel: MessengerViewModel,
    snackbarHostState: SnackbarHostState,
    onLanguagePicked: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    // --- Флаги видимости диалогов (каждый диалог — отдельное окно поверх экрана) ---
    var editProfile by rememberSaveable { mutableStateOf(false) }
    var pickLanguage by rememberSaveable { mutableStateOf(false) }
    var pickEncoding by rememberSaveable { mutableStateOf(false) }
    var pickAccent by rememberSaveable { mutableStateOf(false) }
    var showWhitelist by rememberSaveable { mutableStateOf(false) }
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    // scope нужен для запуска корутин snackbar'ов из колбэков onSave/onPick.
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Общие цвета всех карточек-секций и разделителей, чтобы не повторять их в каждой секции:
    // карточки — surfaceContainerLow, разделители — surfaceContainerHighest (мягкая линия).
    val cardColors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    val dividerColor = MaterialTheme.colorScheme.surfaceContainerHighest

    // Корневой Box центрирует колонку настроек по горизонтали на широких экранах.
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // Вся страница прокручивается целиком (verticalScroll), т.к. секций много и они
        // разной высоты; ограничение ширины 720.dp сохраняет читаемость строк.
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // --- Заголовок экрана (+ опциональная стрелка «назад» в режиме онбординга) ---
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.onboarding_back),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.tab_settings),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .padding(start = if (onBack == null) 8.dp else 4.dp)
                        .padding(bottom = 4.dp),
                )
            }

            // === Секция «Профиль»: аватар-заглушка, ник, реальное имя и кнопка «Изменить» ===
            SectionLabel(stringResource(R.string.settings_profile))
            OutlinedCard(
                shape = RoundedCornerShape(24.dp),
                colors = cardColors,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Круглая иконка-заглушка 48.dp в тональности secondaryContainer.
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(48.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_person),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    // Ник (или «—», если не задан) и под ним реальное имя, если оно заполнено.
                    // Оба текста — в одну строку с многоточием.
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = settings.nick.ifBlank { "—" },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (settings.realName.isNotBlank()) {
                            Text(
                                text = settings.realName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    TextButton(onClick = { editProfile = true }) {
                        Text(stringResource(R.string.settings_change))
                    }
                }
            }

            // === Секция «Внешний вид»: тема, Material You (динамические цвета), акцент, язык ===
            SectionLabel(stringResource(R.string.settings_appearance))
            OutlinedCard(
                shape = RoundedCornerShape(24.dp),
                colors = cardColors,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Подпись и три равнозначных FilterChip на все значения ThemeMode.entries
                    // (System / Light / Dark); каждый занимает равную долю ширины (weight(1f)).
                    Text(
                        text = stringResource(R.string.settings_theme),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = {
                                    Text(
                                        text = stringResource(themeLabel(mode)),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    HorizontalDivider(color = dividerColor)
                    // Динамические цвета Material You доступны только с Android 12 (API 31, S).
                    // На более старых версиях переключатель заблокирован и показан выключенным.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.dynamic_color),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.dynamic_color_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        Switch(
                            checked = settings.dynamicColor && supported,
                            onCheckedChange = { viewModel.setDynamicColor(it) },
                            enabled = supported,
                        )
                    }
                    HorizontalDivider(color = dividerColor)
                    // Строка выбора акцентного цвета: кликабельна целиком, справа — превью
                    // кружком 22.dp (previewColor) и название текущего акцента.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { pickAccent = true },
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_accent),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_accent_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .background(settings.accentColor.previewColor(), CircleShape),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(accentLabel(settings.accentColor)),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    HorizontalDivider(color = dividerColor)
                    // Строка выбора языка интерфейса: текущий язык берётся не из settings,
                    // а из AppLocale.current(context) — фактической локали процесса.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { pickLanguage = true },
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_language),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(languageLabel(AppLocale.current(context))),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_change),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // === Секция «Звуки»: один переключатель шумных уведомлений ===
            SectionLabel(stringResource(R.string.settings_sound))
            OutlinedCard(
                shape = RoundedCornerShape(24.dp),
                colors = cardColors,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    ToggleRow(
                        title = stringResource(R.string.noisy_sounds),
                        description = stringResource(R.string.noisy_sounds_hint),
                        checked = settings.noisySounds,
                        onCheckedChange = { viewModel.setNoisySounds(it) },
                    )
                }
            }

            // === Секция «Соединение»: кодировка сообщений и автоопределение ===
            SectionLabel(stringResource(R.string.settings_connection))
            OutlinedCard(
                shape = RoundedCornerShape(24.dp),
                colors = cardColors,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Ручной выбор кодировки. Когда включено автоопределение (autoEncoding),
                    // строка визуально приглушена и клик заблокирован (enabled = false) —
                    // кодировка в этом режиме выбирается автоматически движком.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !settings.autoEncoding) { pickEncoding = true },
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_encoding),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (settings.autoEncoding) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Text(
                                text = stringResource(encodingLabel(settings.encoding)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_change),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (settings.autoEncoding) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_encoding_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(color = dividerColor)
                    // Переключатель автоопределения кодировки (CP1251/KOI8-R и т.п.).
                    ToggleRow(
                        title = stringResource(R.string.settings_auto_encoding),
                        description = stringResource(R.string.settings_auto_encoding_hint),
                        checked = settings.autoEncoding,
                        onCheckedChange = { viewModel.setAutoEncoding(it) },
                    )
                }
            }

            // === Секция «Эксперименты»: авто-вход, мульти-чат, боковой чат, белый список ===
            SectionLabel(stringResource(R.string.settings_experiments))
            OutlinedCard(
                shape = RoundedCornerShape(24.dp),
                colors = cardColors,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Пояснение, что настройки ниже — экспериментальные и могут меняться.
                    Text(
                        text = stringResource(R.string.settings_experiments_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // Автоматически входить в каналы/чаты при подключении.
                    ToggleRow(
                        title = stringResource(R.string.settings_auto_join_chats),
                        description = stringResource(R.string.settings_auto_join_chats_hint),
                        checked = settings.autoJoinChats,
                        onCheckedChange = { viewModel.setAutoJoinChats(it) },
                    )
                    HorizontalDivider(color = dividerColor)
                    // Классический мульти-чат: две панели чатов рядом.
                    ToggleRow(
                        title = stringResource(R.string.settings_multi_chat),
                        description = stringResource(R.string.settings_multi_chat_hint),
                        checked = settings.multiChat,
                        onCheckedChange = { viewModel.setMultiChat(it) },
                    )
                    HorizontalDivider(color = dividerColor)
                    // Закреплённый боковой чат вместо второй панели.
                    ToggleRow(
                        title = stringResource(R.string.settings_side_chat),
                        description = stringResource(R.string.settings_side_chat_hint),
                        checked = settings.sideChat,
                        onCheckedChange = { viewModel.setSideChat(it) },
                    )
                    HorizontalDivider(color = dividerColor)
                    // Глобальный переключатель белого списка серверов: при включении подключаться
                    // можно только к хостам из списка (см. blocked в ServersPane).
                    ToggleRow(
                        title = stringResource(R.string.settings_whitelist_toggle),
                        description = stringResource(R.string.settings_whitelist_toggle_hint),
                        checked = settings.whitelistEnabled,
                        onCheckedChange = { viewModel.setWhitelistEnabled(it) },
                    )
                    // Открытие редактора белого списка; в подписи — текущее количество хостов.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showWhitelist = true },
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_whitelist),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_whitelist_count, settings.whitelistHosts.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_change),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // === Секция «О приложении»: описание и переход к лицензиям ===
            SectionLabel(stringResource(R.string.settings_about))
            OutlinedCard(
                shape = RoundedCornerShape(24.dp),
                colors = cardColors,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.settings_about_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                    HorizontalDivider(color = dividerColor)
                    // Строка «Лицензии»: клик открывает LicensesDialog (см. LicensesDialog.kt).
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showLicenses = true }
                            .padding(16.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_licenses),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_licenses_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_open),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }

    // --- Диалоги, отрисованные поверх страницы (показываются, только если открыты) ---

    // Профиль: валидация ника делегируется движку (viewModel.validNick),
    // после сохранения — снекбар «Сохранено».
    if (editProfile) {
        EditProfileDialog(
            nick = settings.nick,
            realName = settings.realName,
            validNick = { viewModel.validNick(it) != null },
            onDismiss = { editProfile = false },
            onSave = { newNick, newRealName ->
                editProfile = false
                viewModel.updateProfile(newNick, newRealName)
                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.settings_saved)) }
            },
        )
    }

    // Язык: смена вызывается только при реальном изменении языка (иначе лишнее пересоздание).
    // Переключение локали делает onLanguagePicked — снаружи, так как требует recreate Activity.
    if (pickLanguage) {
        val current = AppLocale.current(context)
        LanguageDialog(
            current = current,
            onDismiss = { pickLanguage = false },
            onPick = { language ->
                pickLanguage = false
                if (language != current) onLanguagePicked(language)
            },
        )
    }

    // Кодировка: если выбор изменился — сохраняем и показываем снекбар о применении.
    if (pickEncoding) {
        EncodingDialog(
            current = settings.encoding,
            onDismiss = { pickEncoding = false },
            onPick = { encoding ->
                pickEncoding = false
                if (encoding != settings.encoding) {
                    viewModel.setEncoding(encoding)
                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.settings_encoding_applied)) }
                }
            },
        )
    }

    // Акцентный цвет: применяется сразу при выборе (диалог закрывается).
    if (pickAccent) {
        AccentDialog(
            current = settings.accentColor,
            onDismiss = { pickAccent = false },
            onPick = { color ->
                pickAccent = false
                if (color != settings.accentColor) viewModel.setAccentColor(color)
            },
        )
    }

    // Белый список: добавление возвращает false при некорректном хосте (диалог покажет ошибку),
    // удаление — просто убирает хост из сохранённого списка.
    if (showWhitelist) {
        WhitelistDialog(
            hosts = settings.whitelistHosts,
            onDismiss = { showWhitelist = false },
            onAdd = { input ->
                viewModel.addWhitelistHost(input, settings.whitelistHosts)
            },
            onRemove = { host ->
                viewModel.removeWhitelistHost(host, settings.whitelistHosts)
            },
        )
    }

    // Лицензии: самостоятельный диалог-цепочка (список -> текст документа).
    if (showLicenses) {
        LicensesDialog(onDismiss = { showLicenses = false })
    }
}

/**
 * Универсальная строка настройки: слева заголовок и пояснение (в Column с weight(1f)),
 * справа Switch. Используется во всех секциях с булевыми настройками, чтобы вид и отступы
 * были одинаковыми.
 */
@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Мелкий заголовок секции настроек: titleMedium цвета primary с небольшим отступом слева. */
@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .padding(top = 4.dp),
    )
}

/** Короткая подпись режима темы для FilterChip: System/Light/Dark -> строковый ресурс. */
private fun themeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_system_short
    ThemeMode.LIGHT -> R.string.theme_light_short
    ThemeMode.DARK -> R.string.theme_dark_short
}

/** Маппинг языка интерфейса AppLanguage на его локализованное название (строка ресурса). */
private fun languageLabel(language: AppLanguage): Int = when (language) {
    AppLanguage.RU -> R.string.language_ru
    AppLanguage.EN -> R.string.language_en
    AppLanguage.ZH -> R.string.language_zh
    AppLanguage.DE -> R.string.language_de
    AppLanguage.AR -> R.string.language_ar
}

/** Маппинг кодировки MessageEncoding на отображаемое название (UTF-8, CP1251, KOI8-R...). */
private fun encodingLabel(encoding: MessageEncoding): Int = when (encoding) {
    MessageEncoding.UTF_8 -> R.string.encoding_utf8
    MessageEncoding.WINDOWS_1251 -> R.string.encoding_cp1251
    MessageEncoding.KOI8_R -> R.string.encoding_koi8r
    MessageEncoding.CP866 -> R.string.encoding_cp866
    MessageEncoding.ISO_8859_1 -> R.string.encoding_iso8859_1
}

/** Маппинг акцентного цвета AccentColor на его локализованное название. */
private fun accentLabel(color: AccentColor): Int = when (color) {
    AccentColor.BLUE -> R.string.accent_blue
    AccentColor.GREEN -> R.string.accent_green
    AccentColor.ORANGE -> R.string.accent_orange
    AccentColor.PINK -> R.string.accent_pink
    AccentColor.VIOLET -> R.string.accent_violet
}

/**
 * Диалог редактирования профиля: ник (обязателен, проверяется validNick) и реальное имя.
 *
 * @param nick / @param realName текущие значения — начальное содержимое полей (rememberSaveable).
 * @param validNick предикат корректности ника (в SettingsPane — viewModel.validNick(it) != null).
 * @param onDismiss закрыть без сохранения.
 * @param onSave(newNick, newRealName) сохранить: вызывается с уже обрезанными пробелами
 *   значениями (trim), только если ник валиден.
 *
 * При невалидном нике поля подсвечиваются (isError) и показывается текст identity_nick_error;
 * ошибка сбрасывается при любом редактировании ника.
 */
@Composable
private fun EditProfileDialog(
    nick: String,
    realName: String,
    validNick: (String) -> Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var nickInput by rememberSaveable { mutableStateOf(nick) }
    var nameInput by rememberSaveable { mutableStateOf(realName) }
    var error by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_edit_profile)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = nickInput,
                    onValueChange = {
                        nickInput = it
                        error = false
                    },
                    label = { Text(stringResource(R.string.identity_nick_label)) },
                    singleLine = true,
                    isError = error,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text(stringResource(R.string.identity_realname_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error) {
                    Text(
                        text = stringResource(R.string.identity_nick_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            // Сохраняем только валидный ник; оба поля предварительно trim-ятся.
            TextButton(
                onClick = {
                    val cleanNick = nickInput.trim()
                    if (!validNick(cleanNick)) error = true else onSave(cleanNick, nameInput.trim())
                },
            ) { Text(stringResource(R.string.dialog_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}

/**
 * Диалог выбора акцентного цвета. Список RadioButton-строк по всем AccentColor.entries;
 * выбранный цвет применяется сразу по клику (onPick), без отдельной кнопки подтверждения.
 * Справа от радиокнопки — кружок-превью цвета 22.dp (previewColor), затем название.
 * Кнопка confirmButton здесь только «Отмена» (закрыть диалог).
 */
@Composable
private fun AccentDialog(
    current: AccentColor,
    onDismiss: () -> Unit,
    onPick: (AccentColor) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_accent)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.settings_accent_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                AccentColor.entries.forEach { color ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(color) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = color == current,
                            onClick = { onPick(color) },
                        )
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .background(color.previewColor(), CircleShape),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(accentLabel(color)),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}

/**
 * Диалог редактирования белого списка серверов.
 *
 * @param hosts текущий список (из settings.whitelistHosts) для отображения и удаления.
 * @param onAdd(input) пытается добавить хост; возвращает false, если ввод не является
 *   корректным хостом (тогда показывается ошибка, поле не очищается).
 * @param onRemove(host) удалить хост из списка.
 * @param onDismiss закрыть по кнопке «Готово»/тапу вне окна.
 *
 * Ввод нормализуется/проверяется во ViewModel (addWhitelistHost через HostFormat.normalizeHost).
 * Список хостов прокручиваемый (verticalScroll), при пустом списке — подсказка-заглушка.
 * Диалог остаётся открытым после добавления/удаления, сохраняя изменения сразу.
 */
@Composable
private fun WhitelistDialog(
    hosts: List<String>,
    onDismiss: () -> Unit,
    onAdd: (String) -> Boolean,
    onRemove: (String) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_whitelist)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.settings_whitelist_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Строка добавления: поле хоста (weight(1f)) + кнопка «Добавить».
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            error = false
                        },
                        placeholder = { Text(stringResource(R.string.server_host_hint)) },
                        singleLine = true,
                        isError = error,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    // Успешное добавление очищает поле; неуспешное — подсвечивает ошибку.
                    TextButton(
                        onClick = {
                            if (onAdd(input.trim())) {
                                input = ""
                                error = false
                            } else {
                                error = true
                            }
                        },
                    ) { Text(stringResource(R.string.server_add)) }
                }
                if (error) {
                    Text(
                        text = stringResource(R.string.settings_whitelist_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHighest)
                // Список хостов: заглушка при пустом списке, иначе прокручиваемые строки
                // с кнопкой-крестиком для удаления.
                if (hosts.isEmpty()) {
                    Text(
                        text = stringResource(R.string.settings_whitelist_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        hosts.forEach { host ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = host,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { onRemove(host) }) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close),
                                        contentDescription = stringResource(R.string.server_remove),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_done)) }
        },
    )
}

/**
 * Диалог выбора кодировки сообщений (список RadioButton по MessageEncoding.entries).
 * Выбор применяется сразу через onPick; кнопка подтверждения — только «Отмена».
 */
@Composable
private fun EncodingDialog(
    current: MessageEncoding,
    onDismiss: () -> Unit,
    onPick: (MessageEncoding) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_encoding)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                MessageEncoding.entries.forEach { encoding ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(encoding) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = encoding == current,
                            onClick = { onPick(encoding) },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(encodingLabel(encoding)),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}

/**
 * Диалог выбора языка интерфейса (список RadioButton по AppLanguage.entries: RU/EN/ZH/DE/AR).
 * Выбор применяется сразу через onPick (SettingsPane сам решает, менять ли язык).
 */
@Composable
private fun LanguageDialog(
    current: AppLanguage,
    onDismiss: () -> Unit,
    onPick: (AppLanguage) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.language_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AppLanguage.entries.forEach { language ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(language) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = language == current,
                            onClick = { onPick(language) },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(languageLabel(language)),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}
