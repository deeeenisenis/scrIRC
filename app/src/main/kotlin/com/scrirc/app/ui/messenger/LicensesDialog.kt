// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.messenger

/*
 * LicensesDialog.kt — диалог «Настройки -> О приложении -> Лицензии» (и кнопка лицензий в
 * онбординге/оболочке MessengerScreen).
 *
 * Назначение: показывает список документов лицензий, вшитых в APK (assets/licenses/...),
 * и по нажатию открывает полный текст выбранного документа. Markdown-файлы (.md)
 * рендерятся через MarkdownText, обычные .txt — моноширинно-подобным текстом с выбором
 * (SelectionContainer), чтобы текст можно было копировать.
 *
 * Кто вызывает: SettingsPane (строка «Лицензии» в секции «О приложении») и MessengerScreen
 * (отдельный флаг showLicenses).
 *
 * Ключевые символы:
 *  - LicenseEntry / licenseEntries — каталог документов: ресурс заголовка + пути к asset-файлам;
 *  - LicensesDialog      — первый уровень: AlertDialog со списком документов;
 *  - LicenseTextDialog   — второй уровень: AlertDialog с полным текстом документа(ов);
 *  - readLicenseAsset    — чтение asset из APK (UTF-8), при ошибке возвращает путь как текст.
 */

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.scrirc.app.R
import com.scrirc.app.ui.common.MarkdownText

/**
 * Описание одной группы лицензионных документов для списка «Лицензии».
 *
 * @param titleRes строковый ресурс с названием группы (отображается в списке и в заголовке
 *   открытого документа).
 * @param assets пути к файлам внутри assets/ (например, "licenses/LICENSE.txt"); группа может
 *   содержать несколько файлов — они показываются в одном диалоге, разделённые линией
 *   (например, OFL.txt + TRADEMARKS.md для шрифта Google Sans).
 */
private data class LicenseEntry(
    val titleRes: Int,
    val assets: List<String>,
)

/**
 * Статический каталог лицензий (порядок важен — он же порядок пунктов в списке):
 *  1. лицензия самого приложения (LICENSE.txt);
 *  2. уведомления сторонних компонентов (THIRD_PARTY_NOTICES.md, markdown);
 *  3. шрифт Google Sans: OFL.txt и TRADEMARKS.md;
 *  4. иконки Material Icons (LICENSE.txt);
 *  5. движок/библиотека KICL (LICENSE.txt и NOTICE.txt).
 * Все пути относительны assets/; файлы должны присутствовать в APK (см. app/src/main/assets).
 */
private val licenseEntries = listOf(
    LicenseEntry(R.string.licenses_app, listOf("licenses/LICENSE.txt")),
    LicenseEntry(R.string.licenses_third_party_title, listOf("licenses/THIRD_PARTY_NOTICES.md")),
    LicenseEntry(
        R.string.licenses_google_sans,
        listOf("licenses/google-sans/OFL.txt", "licenses/google-sans/TRADEMARKS.md"),
    ),
    LicenseEntry(R.string.licenses_material_icons, listOf("licenses/material-icons/LICENSE.txt")),
    LicenseEntry(
        R.string.licenses_kicl,
        listOf("licenses/kicl/LICENSE.txt", "licenses/kicl/NOTICE.txt"),
    ),
)

/**
 * Settings → About → Licenses: a list of bundled license documents; tapping one
 * opens the full text from `assets/licenses/`.
 *
 * @param onDismiss закрыть весь диалог (кнопка «Закрыть»/тап вне окна на первом уровне).
 *
 * Это диалог-«навигация» с двумя уровнями в одном composable: openedIndex = -1 — показываем
 * список документов; openedIndex >= 0 — поверх показываем LicenseTextDialog выбранного
 * документа. Назад (dismiss текстового диалога) возвращает к списку, а не закрывает всё.
 * Индекс хранится в rememberSaveable, чтобы пережить поворот экрана.
 */
@Composable
internal fun LicensesDialog(onDismiss: () -> Unit) {
    // Индекс открытого документа; -1 — ни один не открыт (показан список).
    var openedIndex by rememberSaveable { mutableStateOf(-1) }
    // getOrNull страхует от устаревшего индекса после изменения каталога/восстановления состояния.
    val opened = licenseEntries.getOrNull(openedIndex)
    if (opened != null) {
        LicenseTextDialog(
            entry = opened,
            onDismiss = { openedIndex = -1 },
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.settings_licenses)) },
            text = {
                // Список документов в прокручиваемой колонке; высота ограничена 480.dp,
                // чтобы длинный список не растягивал диалог на весь экран.
                Column(
                    modifier = Modifier
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    licenseEntries.forEachIndexed { index, entry ->
                        // Каждая строка кликабельна целиком (fillMaxWidth + clickable);
                        // вертикальные отступы 14.dp задают высоту зоны нажатия.
                        Text(
                            text = stringResource(entry.titleRes),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openedIndex = index }
                                .padding(vertical = 14.dp),
                        )
                        // Разделитель между пунктами, но не после последнего.
                        if (index != licenseEntries.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHighest)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.licenses_close))
                }
            },
        )
    }
}

/**
 * Второй уровень диалога лицензий: полный текст всех документов группы [entry].
 *
 * @param entry выбранная группа лицензий (заголовок + список asset-путей).
 * @param onDismiss вернуться к списку документов.
 *
 * Тексты читаются из assets в момент первого показа и кэшируются в remember(entry):
 * при смене группы документы перечитываются. Контент обёрнут в SelectionContainer
 * (можно выделять и копировать текст), высота ограничена 520.dp с вертикальной прокруткой.
 * Markdown-файлы (.md) рендерятся через MarkdownText, остальные — обычным Text с
 * увеличенным межстрочным интервалом 1.38.em для читаемости лицензионных простыней.
 */
@Composable
private fun LicenseTextDialog(entry: LicenseEntry, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // Пары «путь -> содержимое файла»; читаем один раз на entry (remember), а не на каждую
    // рекомпозицию. Если файл отсутствует/ошибка чтения, readLicenseAsset вернёт сам путь.
    val documents = remember(entry) {
        entry.assets.map { path -> path to readLicenseAsset(context, path) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(entry.titleRes)) },
        text = {
            SelectionContainer {
                Column(
                    modifier = Modifier
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    documents.forEachIndexed { index, (path, text) ->
                        // Между несколькими документами одной группы — разделитель с отступами.
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(vertical = 16.dp),
                            )
                        }
                        // Markdown рендерим форматированно, .txt — как обычный текст
                        // (с предварительным trim хвостовых переводов строки).
                        if (path.endsWith(".md", ignoreCase = true)) {
                            MarkdownText(
                                markdown = text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        } else {
                            Text(
                                text = text.trim(),
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 1.38.em),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.licenses_close))
            }
        },
    )
}

/**
 * Читает текстовый asset из APK целиком в UTF-8.
 * runCatching вместо try/catch: при отсутствии файла или ошибке ввода-вывода не падаем,
 * а возвращаем сам путь — пользователь увидит хотя бы имя файла, а не краш диалога.
 */
private fun readLicenseAsset(context: Context, path: String): String =
    runCatching {
        context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrElse { path }
