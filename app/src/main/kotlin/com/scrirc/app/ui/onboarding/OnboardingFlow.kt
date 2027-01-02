// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.onboarding

// ============================================================================
// Файл: OnboardingFlow.kt
// Что это: мастер первого запуска после приветственного экрана.
// За что отвечает: шаги WELCOME → LANGUAGE → IDENTITY (ник) → SERVERS
//   (пресеты, первым идёт irc.386.su) → THEME; прогресс-бар, кнопки Назад/Далее,
//   системный Back через BackHandler. Состояние держит OnboardingViewModel.
// Кто вызывает: MainActivity (пока онбординг не пройден).
// Ключевые символы: OnboardingFlow, LanguagePage, IdentityPage, ServersPage,
//   ThemePage, SERVER_PRESETS.
// ============================================================================

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.scrirc.app.R
import com.scrirc.app.data.HostFormat
import com.scrirc.app.data.ThemeMode
import com.scrirc.app.i18n.AppLanguage
import com.scrirc.app.ui.common.SystemBarAppearance

/** Setup steps after the animated welcome: language, identity, servers, theme. */
@Composable
fun OnboardingFlow(
    ui: OnboardingUiState,
    viewModel: OnboardingViewModel,
    onLanguagePicked: (AppLanguage) -> Unit,
) {
    BackHandler(enabled = ui.step != OnboardingStep.WELCOME) { viewModel.back() }

    when (ui.step) {
        OnboardingStep.WELCOME -> WelcomeScreen(onStart = viewModel::start)
        OnboardingStep.LANGUAGE -> LanguagePage(ui, viewModel, onLanguagePicked)
        OnboardingStep.IDENTITY -> IdentityPage(ui, viewModel)
        OnboardingStep.SERVERS -> ServersPage(ui, viewModel)
        OnboardingStep.THEME -> ThemePage(ui, viewModel)
    }
}

@Composable
private fun SetupPage(
    ui: OnboardingUiState,
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    primaryLabel: String,
    onBack: () -> Unit,
    onPrimary: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val darkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    SystemBarAppearance(lightIcons = darkSurface)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                // safeDrawing already includes the IME inset (keyboard height), so
                // adding imePadding() here as well lifted the whole page twice as
                // high as the keyboard.
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 24.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.onboarding_back),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = stringResource(R.string.step_of, ui.stepNumber, ui.stepCount),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LinearProgressIndicator(
                    progress = { ui.stepNumber.toFloat() / ui.stepCount.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 24.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(icon),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    content()
                }

                Button(
                    onClick = onPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                        .height(52.dp),
                    shape = RoundedCornerShape(26.dp),
                ) {
                    Text(
                        text = primaryLabel,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguagePage(
    ui: OnboardingUiState,
    viewModel: OnboardingViewModel,
    onLanguagePicked: (AppLanguage) -> Unit,
) {
    SetupPage(
        ui = ui,
        icon = R.drawable.ic_language,
        title = stringResource(R.string.language_title),
        subtitle = stringResource(R.string.language_subtitle),
        primaryLabel = stringResource(R.string.onboarding_continue),
        onBack = viewModel::back,
        onPrimary = viewModel::next,
    ) {
        AppLanguage.entries.forEach { language ->
            SelectableRow(
                selected = language == ui.language,
                label = stringResource(language.labelRes),
                onClick = {
                    if (language != ui.language) {
                        viewModel.selectLanguage(language)
                        onLanguagePicked(language)
                    }
                },
            )
        }
    }
}

@Composable
private fun IdentityPage(ui: OnboardingUiState, viewModel: OnboardingViewModel) {
    val focusManager = LocalFocusManager.current
    SetupPage(
        ui = ui,
        icon = R.drawable.ic_person,
        title = stringResource(R.string.identity_title),
        subtitle = stringResource(R.string.identity_subtitle),
        primaryLabel = stringResource(R.string.onboarding_continue),
        onBack = viewModel::back,
        onPrimary = viewModel::next,
    ) {
        OutlinedTextField(
            value = ui.nick,
            onValueChange = viewModel::updateNick,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.identity_nick_label)) },
            singleLine = true,
            isError = ui.nickError,
            supportingText = if (ui.nickError) {
                { Text(stringResource(R.string.identity_nick_error)) }
            } else {
                null
            },
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Next,
            ),
            keyboardActions = KeyboardActions(
                onNext = { focusManager.moveFocus(FocusDirection.Down) },
            ),
        )
        OutlinedTextField(
            value = ui.realName,
            onValueChange = viewModel::updateRealName,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.identity_realname_label)) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    focusManager.clearFocus()
                    viewModel.next()
                },
            ),
        )
    }
}

private data class ServerPreset(
    val nameRes: Int,
    val hostRes: Int,
)

private val SERVER_PRESETS = listOf(
    ServerPreset(R.string.server_386_name, R.string.server_386_host),
    ServerPreset(R.string.server_libera_name, R.string.server_libera_host),
    ServerPreset(R.string.server_oftc_name, R.string.server_oftc_host),
    ServerPreset(R.string.server_rizon_name, R.string.server_rizon_host),
)

@Composable
private fun ServersPage(ui: OnboardingUiState, viewModel: OnboardingViewModel) {
    val presetHosts = listOf(
        stringResource(R.string.server_386_host),
        stringResource(R.string.server_libera_host),
        stringResource(R.string.server_oftc_host),
        stringResource(R.string.server_rizon_host),
    )
    val customHosts = ui.servers.filter { it !in presetHosts }
    val canAddCustom = HostFormat.parseServerAddress(ui.customServerInput) != null

    SetupPage(
        ui = ui,
        icon = R.drawable.ic_dns,
        title = stringResource(R.string.servers_title),
        subtitle = stringResource(R.string.servers_subtitle),
        primaryLabel = stringResource(R.string.onboarding_continue),
        onBack = viewModel::back,
        onPrimary = viewModel::next,
    ) {
        SERVER_PRESETS.forEach { preset ->
            val host = stringResource(preset.hostRes)
            SelectableRow(
                selected = host in ui.servers,
                label = stringResource(preset.nameRes),
                supporting = host,
                leading = {
                    Checkbox(
                        checked = host in ui.servers,
                        onCheckedChange = { viewModel.toggleServer(host) },
                    )
                },
                onClick = { viewModel.toggleServer(host) },
            )
        }

        if (customHosts.isNotEmpty()) {
            customHosts.forEach { host ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_dns),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = host,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { viewModel.removeServer(host) }) {
                            Text(stringResource(R.string.server_remove))
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = ui.customServerInput,
                onValueChange = viewModel::updateCustomServerInput,
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.server_custom_label)) },
                placeholder = { Text(stringResource(R.string.server_host_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { viewModel.addCustomServer() }),
            )
            FilledTonalButton(
                onClick = viewModel::addCustomServer,
                enabled = canAddCustom,
                modifier = Modifier.height(56.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(stringResource(R.string.server_add))
            }
        }
    }
}

@Composable
private fun ThemePage(ui: OnboardingUiState, viewModel: OnboardingViewModel) {
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    SetupPage(
        ui = ui,
        icon = R.drawable.ic_palette,
        title = stringResource(R.string.theme_title),
        subtitle = stringResource(R.string.theme_subtitle),
        primaryLabel = stringResource(R.string.onboarding_finish),
        onBack = viewModel::back,
        onPrimary = viewModel::next,
    ) {
        ThemeMode.entries.forEach { mode ->
            SelectableRow(
                selected = mode == ui.themeMode,
                label = stringResource(mode.labelRes),
                onClick = { viewModel.setThemeMode(mode) },
            )
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        ) {
            Row(
                modifier = Modifier.padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.dynamic_color),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.dynamic_color_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = dynamicSupported && ui.dynamicColor,
                    onCheckedChange = viewModel::setDynamicColor,
                    enabled = dynamicSupported,
                )
            }
        }
    }
}

/**
 * Row with a radio indicator, optional custom leading control (checkbox) and
 * optional supporting text. The whole row is clickable.
 */
@Composable
private fun SelectableRow(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    supporting: String? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
            } else {
                RadioButton(selected = selected, onClick = null)
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                )
                if (supporting != null) {
                    Text(
                        text = supporting,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (selected && leading == null) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(22.dp),
                )
            }
        }
    }
}

private val AppLanguage.labelRes: Int
    get() = when (this) {
        AppLanguage.RU -> R.string.language_ru
        AppLanguage.EN -> R.string.language_en
        AppLanguage.ZH -> R.string.language_zh
        AppLanguage.DE -> R.string.language_de
        AppLanguage.AR -> R.string.language_ar
    }

private val ThemeMode.labelRes: Int
    get() = when (this) {
        ThemeMode.SYSTEM -> R.string.theme_system
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
    }
