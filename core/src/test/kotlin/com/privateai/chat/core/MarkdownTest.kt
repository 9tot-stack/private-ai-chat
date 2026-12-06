package com.privateai.chat.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownTest {
    @Test
    fun inlineStyles() {
        assertEquals(
            listOf(MdSpan("Plants "), MdSpan("need", bold = true), MdSpan(" "), MdSpan("light", italic = true), MdSpan(" and "), MdSpan("H2O", code = true)),
            Markdown.inline("Plants **need** *light* and `H2O`"),
        )
    }

    @Test
    fun unclosedMarkersStayPlainWhileStreaming() {
        assertEquals(listOf(MdSpan("This is **bol")), Markdown.inline("This is **bol"))
        assertEquals(listOf(MdSpan("2 * 3 = 6")), Markdown.inline("2 * 3 = 6"))
    }

    @Test
    fun blocks() {
        val md = "# Title\nSome text\nmore text\n\n- one\n- **two**\n1. first\n```\nval x = 1\n```"
        val blocks = Markdown.parse(md)
        assertEquals(MdBlock.Heading(1, listOf(MdSpan("Title"))), blocks[0])
        assertEquals(MdBlock.Paragraph(listOf(MdSpan("Some text\nmore text"))), blocks[1])
        assertEquals(MdBlock.ListItem("•", listOf(MdSpan("one")), 0), blocks[2])
        assertEquals(MdBlock.ListItem("•", listOf(MdSpan("two", bold = true)), 0), blocks[3])
        assertEquals(MdBlock.ListItem("1.", listOf(MdSpan("first")), 0), blocks[4])
        assertEquals(MdBlock.Code("val x = 1"), blocks[5])
    }
}
