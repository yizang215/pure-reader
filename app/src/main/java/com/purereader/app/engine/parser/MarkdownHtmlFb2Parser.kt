package com.purereader.app.engine.parser

import com.purereader.app.data.model.ChapterEntity
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.File
import java.nio.charset.Charset

data class ParsedTextBook(
    val title: String,
    val author: String,
    val chapters: List<ChapterEntity>,
    val totalChars: Long,
    val coverBytes: ByteArray? = null
)

object MarkdownHtmlFb2Parser {

    fun parseMarkdown(
        bookId: String,
        sourceFile: File,
        fallbackTitle: String,
        targetUtf8File: File
    ): ParsedTextBook {
        val charset = CharsetDetector.detect(sourceFile)
        val lines = sourceFile.readLines(charset)
        val sections = mutableListOf<Pair<String, StringBuilder>>()
        var currentTitle = "正文"
        var currentBuf = StringBuilder()
        var inCodeBlock = false
        var detectedTitle: String? = null

        val headingRegex = Regex("^(#{1,3})\\s+(.+?)\\s*#*$")
        for (rawLine in lines) {
            val line = rawLine.removePrefix("\uFEFF")
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) {
                inCodeBlock = !inCodeBlock
                currentBuf.append(line).append('\n')
                continue
            }
            if (!inCodeBlock) {
                val match = headingRegex.matchEntire(trimmed)
                if (match != null) {
                    val level = match.groupValues[1].length
                    val hTitle = cleanMarkdownInline(match.groupValues[2])
                    if (detectedTitle == null && level == 1) {
                        detectedTitle = hTitle
                    }
                    if (currentBuf.isNotBlank() || sections.isNotEmpty()) {
                        sections.add(currentTitle to currentBuf)
                        currentBuf = StringBuilder()
                    }
                    currentTitle = hTitle
                    currentBuf.append(hTitle).append('\n')
                    continue
                }
            }
            currentBuf.append(cleanMarkdownInline(line)).append('\n')
        }
        if (currentBuf.isNotBlank() || sections.isEmpty()) {
            sections.add(currentTitle to currentBuf)
        }

        val (chapters, totalChars) = writeSectionsToUtf8(bookId, sections, targetUtf8File)
        return ParsedTextBook(
            title = detectedTitle?.ifBlank { null } ?: fallbackTitle,
            author = "",
            chapters = chapters,
            totalChars = totalChars
        )
    }

    private fun cleanMarkdownInline(line: String): String {
        var s = line
        s = s.replace(Regex("!\\[([^\\]]*)]\\([^)]*\\)"), "[图片: $1]")
        s = s.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
        s = s.replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
        s = s.replace(Regex("__([^_]+)__"), "$1")
        s = s.replace(Regex("`([^`]+)`"), "$1")
        if (s.trimStart().startsWith("> ")) {
            s = s.trimStart().removePrefix("> ")
        }
        return s
    }

    fun parseHtml(
        bookId: String,
        sourceFile: File,
        fallbackTitle: String,
        targetUtf8File: File
    ): ParsedTextBook {
        val bytes = sourceFile.readBytes()
        val charset = detectHtmlCharset(bytes)
        val html = String(bytes, charset)
        val doc = Jsoup.parse(html)
        doc.select("script, style, nav, header, footer, noscript").remove()

        val title = doc.title().trim().ifBlank { fallbackTitle }
        val sections = mutableListOf<Pair<String, StringBuilder>>()
        var currentTitle = "正文"
        var currentBuf = StringBuilder()

        val body = doc.body()
        if (body != null) {
            fun traverse(node: org.jsoup.nodes.Node) {
                when (node) {
                    is TextNode -> {
                        val txt = node.text().trim()
                        if (txt.isNotEmpty()) {
                            currentBuf.append(txt)
                        }
                    }
                    is Element -> {
                        val tag = node.tagName().lowercase()
                        if (tag == "h1" || tag == "h2") {
                            val hText = node.text().trim()
                            if (hText.isNotEmpty()) {
                                if (currentBuf.isNotBlank()) {
                                    sections.add(currentTitle to currentBuf)
                                    currentBuf = StringBuilder()
                                }
                                currentTitle = hText
                                currentBuf.append(hText).append('\n')
                            }
                        } else if (tag in setOf("p", "div", "li", "blockquote", "h3", "h4", "pre", "tr")) {
                            val blockText = node.wholeText().trim().replace(Regex("[ \\t]+"), " ")
                            if (node.select("h1,h2,p,div,li,blockquote").size <= 1) {
                                if (blockText.isNotEmpty()) {
                                    currentBuf.append(blockText).append('\n')
                                }
                            } else {
                                for (child in node.childNodes()) traverse(child)
                            }
                        } else if (tag == "br") {
                            currentBuf.append('\n')
                        } else {
                            for (child in node.childNodes()) traverse(child)
                        }
                    }
                }
            }
            traverse(body)
        }
        if (currentBuf.isNotBlank() || sections.isEmpty()) {
            sections.add(currentTitle to currentBuf)
        }
        val (chapters, totalChars) = writeSectionsToUtf8(bookId, sections, targetUtf8File)
        return ParsedTextBook(title = title, author = "", chapters = chapters, totalChars = totalChars)
    }

    private fun detectHtmlCharset(bytes: ByteArray): Charset {
        val headPreview = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
        val metaMatch = Regex("charset=[\"']?([A-Za-z0-9_\\-]+)", RegexOption.IGNORE_CASE).find(headPreview)
        if (metaMatch != null) {
            val cs = runCatching { Charset.forName(metaMatch.groupValues[1]) }.getOrNull()
            if (cs != null) return cs
        }
        return CharsetDetector.detect(bytes)
    }

    fun parseFb2(
        bookId: String,
        sourceFile: File,
        fallbackTitle: String,
        targetUtf8File: File
    ): ParsedTextBook {
        val bytes = sourceFile.readBytes()
        val charset = detectXmlCharset(bytes)
        val xml = String(bytes, charset).removePrefix("\uFEFF")

        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val bookTitle = doc.selectFirst("description > title-info > book-title")?.text()?.trim().orEmpty()
        val authorEl = doc.selectFirst("description > title-info > author")
        val author = if (authorEl != null) {
            listOf("first-name", "middle-name", "last-name", "nickname")
                .mapNotNull { tag -> authorEl.selectFirst(tag)?.text()?.trim()?.takeIf { it.isNotEmpty() } }
                .joinToString(" ")
        } else ""

        val coverHref = doc.selectFirst("description > title-info > coverpage > image")?.let { img ->
            img.attr("l:href").ifBlank { img.attr("xlink:href") }.ifBlank { img.attr("href") }
        }?.removePrefix("#")?.trim().orEmpty()

        val coverBytes = if (coverHref.isNotBlank()) {
            val b64 = doc.selectFirst("binary[id=$coverHref]")?.text()?.trim()
            if (!b64.isNullOrBlank()) {
                runCatching { java.util.Base64.getMimeDecoder().decode(b64) }.getOrNull()
            } else null
        } else null

        val sections = mutableListOf<Pair<String, StringBuilder>>()
        val mainBody = doc.selectFirst("body")
        val topSections = mainBody?.children()?.asSequence()
            ?.filter { it.tagName().equals("section", ignoreCase = true) }
            ?.toList().orEmpty()

        if (topSections.isNotEmpty()) {
            topSections.forEachIndexed { idx, sec ->
                val titleText = sec.selectFirst("> title")?.text()?.trim()
                    ?.ifBlank { null } ?: "第 ${idx + 1} 节"
                val buf = StringBuilder()
                buf.append(titleText).append('\n')
                for (child in sec.children()) {
                    if (child.tagName().equals("title", ignoreCase = true)) continue
                    appendFb2ElementText(child, buf)
                }
                if (buf.isNotBlank()) {
                    sections.add(titleText to buf)
                }
            }
        } else if (mainBody != null) {
            val buf = StringBuilder()
            appendFb2ElementText(mainBody, buf)
            if (buf.isNotBlank()) sections.add("正文" to buf)
        }

        if (sections.isEmpty()) {
            sections.add("正文" to StringBuilder("（未能从该 FB2 文件提取到正文内容）\n"))
        }

        val (chapters, totalChars) = writeSectionsToUtf8(bookId, sections, targetUtf8File)
        return ParsedTextBook(
            title = bookTitle.ifBlank { fallbackTitle },
            author = author,
            chapters = chapters,
            totalChars = totalChars,
            coverBytes = coverBytes
        )
    }

    private fun appendFb2ElementText(el: Element, out: StringBuilder) {
        val tag = el.tagName().lowercase()
        when (tag) {
            "p", "v", "subtitle", "text-author" -> {
                val txt = el.text().trim()
                if (txt.isNotEmpty()) out.append(txt).append('\n')
            }
            "empty-line" -> out.append('\n')
            "title" -> {
                val txt = el.text().trim()
                if (txt.isNotEmpty()) out.append(txt).append('\n')
            }
            else -> {
                for (c in el.children()) appendFb2ElementText(c, out)
            }
        }
    }

    private fun detectXmlCharset(bytes: ByteArray): Charset {
        val head = String(bytes, 0, minOf(bytes.size, 512), Charsets.ISO_8859_1)
        val m = Regex("encoding=[\"']([A-Za-z0-9_\\-]+)[\"']", RegexOption.IGNORE_CASE).find(head)
        if (m != null) {
            val cs = runCatching { Charset.forName(m.groupValues[1]) }.getOrNull()
            if (cs != null) return cs
        }
        return CharsetDetector.detect(bytes)
    }

    internal fun writeSectionsToUtf8(
        bookId: String,
        sections: List<Pair<String, StringBuilder>>,
        targetUtf8File: File
    ): Pair<List<ChapterEntity>, Long> {
        val chapters = mutableListOf<ChapterEntity>()
        var byteOffset = 0L
        var totalChars = 0L

        targetUtf8File.outputStream().buffered(64 * 1024).use { out ->
            sections.forEachIndexed { idx, (rawTitle, buf) ->
                val title = rawTitle.trim().ifBlank { "第 ${idx + 1} 节" }
                val text = buf.toString().replace("\r\n", "\n").replace('\r', '\n').trimEnd() + "\n"
                val bytes = text.toByteArray(Charsets.UTF_8)
                out.write(bytes)
                chapters.add(
                    ChapterEntity(
                        bookId = bookId,
                        chapterIndex = idx,
                        title = title,
                        startOffset = byteOffset,
                        endOffset = byteOffset + bytes.size,
                        charCount = text.length
                    )
                )
                byteOffset += bytes.size
                totalChars += text.length
            }
        }
        return chapters to totalChars
    }
}
