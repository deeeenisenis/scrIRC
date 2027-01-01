package com.scrirc.app.ui.common

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {
    @Test
    fun parsesHeadingsAndSetextTitles() {
        val blocks = MarkdownParser.parse(
            """
            # Title

            Subtitle
            ========

            Section
            -------
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                MarkdownBlock.Heading(1, "Title"),
                MarkdownBlock.Heading(1, "Subtitle"),
                MarkdownBlock.Heading(2, "Section"),
            ),
            blocks,
        )
    }

    @Test
    fun parsesListsQuotesCodeAndDividers() {
        val blocks = MarkdownParser.parse(
            """
            Intro line
            continues here.

            - first `code`
            - second

            1. one
            2. two

            > quoted text

            ```kotlin
            val x = 1
            ```

            ---
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                MarkdownBlock.Paragraph("Intro line continues here."),
                MarkdownBlock.Bullet("first `code`"),
                MarkdownBlock.Bullet("second"),
                MarkdownBlock.Numbered("1.", "one"),
                MarkdownBlock.Numbered("2.", "two"),
                MarkdownBlock.Quote("quoted text"),
                MarkdownBlock.Code("val x = 1", "kotlin"),
                MarkdownBlock.Divider,
            ),
            blocks,
        )
    }

    @Test
    fun parsesPipeTablesWithInlineCodeAndAlignment() {
        val blocks = MarkdownParser.parse(
            """
            | Component | License | Used in |
            |:----------|:-------:|--------:|
            | `Kotlin stdlib` | Apache-2.0 | `:app` |
            | A \| B | MIT | `:irc-engine` |
            """.trimIndent(),
        )
        assertEquals(1, blocks.size)
        val table = blocks.single() as MarkdownBlock.Table
        assertEquals(listOf("Component", "License", "Used in"), table.headers)
        assertEquals(
            listOf(
                listOf("`Kotlin stdlib`", "Apache-2.0", "`:app`"),
                listOf("A | B", "MIT", "`:irc-engine`"),
            ),
            table.rows,
        )
    }

    @Test
    fun bundledNoticesDocumentIsEnglishMarkdownWithTables() {
        val file = File("src/main/assets/licenses/THIRD_PARTY_NOTICES.md")
        assertTrue("notices asset missing at ${file.absolutePath}", file.isFile)
        val text = file.readText(Charsets.UTF_8)
        assertFalse("third-party notices must stay in English", Regex("[А-Яа-яЁё]").containsMatchIn(text))
        val tables = MarkdownParser.parse(text).filterIsInstance<MarkdownBlock.Table>()
        assertEquals(3, tables.size)
        assertTrue(tables.all { it.rows.isNotEmpty() && it.headers.size == 4 })
    }
}
