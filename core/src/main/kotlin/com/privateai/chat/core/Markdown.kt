package com.privateai.chat.core

/** Small Markdown subset for AI replies: headings, bullets, numbered lists, code blocks, **bold**, *italic*, `code`. */
data class MdSpan(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false)

sealed interface MdBlock {
    data class Paragraph(val spans: List<MdSpan>) : MdBlock
    data class Heading(val level: Int, val spans: List<MdSpan>) : MdBlock
    /** [marker] is "•" for bullets or "1." etc. for numbered items. */
    data class ListItem(val marker: String, val spans: List<MdSpan>, val indent: Int) : MdBlock
    data class Code(val text: String) : MdBlock
}

object Markdown {
    private val HEADING = Regex("""^(#{1,6})\s+(.*)$""")
    private val BULLET = Regex("""^(\s*)[-*•]\s+(.*)$""")
    private val NUMBERED = Regex("""^(\s*)(\d{1,3})[.)]\s+(.*)$""")

    fun parse(text: String): List<MdBlock> {
        val blocks = mutableListOf<MdBlock>()
        val para = StringBuilder()
        fun flush() {
            if (para.isNotBlank()) blocks += MdBlock.Paragraph(inline(para.toString().trim()))
            para.clear()
        }
        val lines = text.replace("\r\n", "\n").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.trimStart().startsWith("```")) {
                flush()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    if (code.isNotEmpty()) code.append('\n')
                    code.append(lines[i]); i++
                }
                blocks += MdBlock.Code(code.toString())
                i++ // closing fence (or end of a still-streaming block)
                continue
            }
            val h = HEADING.matchEntire(line)
            val b = BULLET.matchEntire(line)
            val n = NUMBERED.matchEntire(line)
            when {
                line.isBlank() -> flush()
                h != null -> { flush(); blocks += MdBlock.Heading(h.groupValues[1].length, inline(h.groupValues[2])) }
                b != null -> { flush(); blocks += MdBlock.ListItem("•", inline(b.groupValues[2]), b.groupValues[1].length / 2) }
                n != null -> { flush(); blocks += MdBlock.ListItem(n.groupValues[2] + ".", inline(n.groupValues[3]), n.groupValues[1].length / 2) }
                else -> { if (para.isNotEmpty()) para.append('\n'); para.append(line) }
            }
            i++
        }
        flush()
        return blocks
    }

    /** Inline styles. Unclosed markers (common while text is still streaming) are shown as plain text. */
    fun inline(text: String): List<MdSpan> {
        val out = mutableListOf<MdSpan>()
        val buf = StringBuilder()
        var bold = false
        var italic = false
        var i = 0
        fun emit() { if (buf.isNotEmpty()) { out += MdSpan(buf.toString(), bold, italic); buf.clear() } }
        while (i < text.length) {
            val c = text[i]
            when {
                c == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i) { emit(); out += MdSpan(text.substring(i + 1, end), code = true); i = end + 1; continue }
                    buf.append(c)
                }
                text.startsWith("**", i) -> {
                    if (bold || text.indexOf("**", i + 2) > 0) { emit(); bold = !bold } else buf.append("**")
                    i += 2; continue
                }
                c == '*' && (italic || hasClosingStar(text, i + 1)) && !(i + 1 < text.length && text[i + 1] == ' ' && !italic) -> {
                    emit(); italic = !italic
                }
                else -> buf.append(c)
            }
            i++
        }
        emit()
        return out.mergeAdjacent()
    }

    private fun hasClosingStar(text: String, from: Int): Boolean {
        var j = from
        while (j < text.length) {
            if (text[j] == '*' && !(j + 1 < text.length && text[j + 1] == '*')) return true
            if (text.startsWith("**", j)) j += 2 else j++
        }
        return false
    }

    private fun List<MdSpan>.mergeAdjacent(): List<MdSpan> {
        val r = mutableListOf<MdSpan>()
        for (s in this) {
            val last = r.lastOrNull()
            if (last != null && last.bold == s.bold && last.italic == s.italic && last.code == s.code) {
                r[r.size - 1] = last.copy(text = last.text + s.text)
            } else r += s
        }
        return r
    }
}
