package br.com.helena

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMarkdownTest {
    private fun render(source: String) = renderChatMarkdown(source, Color.Blue, Color.LightGray).text

    @Test
    fun tablesRenderAsAlignedRowsWithoutPipes() {
        val text = render("| Projeto | Estado |\n|---|---|\n| Cyberfield | ativo |\n| Aurora | pausado |")
        val lines = text.lines()
        assertEquals(4, lines.size)
        assertTrue(lines[0].startsWith("Projeto"))
        assertTrue(lines[1].contains("┼"))
        assertTrue(lines[2].startsWith("Cyberfield │ ativo"))
        assertFalse(text.contains("|---"))
    }

    @Test
    fun emphasisAndListsDropMarkers() {
        val text = render("**Resumo**\n\n- um\n- *dois*")
        assertEquals("Resumo\n\n• um\n• dois", text)
    }
}
