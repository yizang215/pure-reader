package com.purereader.app.engine.parser

import com.purereader.app.data.model.ChapterEntity
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipFile

object EpubParser {

    data class EpubParseResult(
        val title: String,
        val author: String,
        val chapters: List<ChapterEntity>,
        val totalChars: Long,
        val coverBytes: ByteArray?
    )

    fun parse(
        bookId: String,
        epubFile: File,
        fallbackTitle: String,
        targetUtf8File: File
    ): EpubParseResult {
        ZipFile(epubFile).use { zip ->
            val containerBytes = readZipEntryBytes(zip, "META-INF/container.xml")
                ?: return fallbackText(bookId, fallbackTitle, targetUtf8File, "无法定位 META-INF/container.xml")
            val containerDoc = Jsoup.parse(String(containerBytes, Charsets.UTF_8), "", Parser.xmlParser())
            val opfPath = containerDoc.selectFirst("rootfile")?.attr("full-path")?.trim()
                ?: return fallbackText(bookId, fallbackTitle, targetUtf8File, "无法定位 OPF 清单路径")

            val opfDir = opfPath.substringBeforeLast('/', "")
            val opfBytes = readZipEntryBytes(zip, opfPath)
                ?: return fallbackText(bookId, fallbackTitle, targetUtf8File, "无法读取 OPF 文件：$opfPath")
            val opfDoc = Jsoup.parse(String(opfBytes, Charsets.UTF_8), "", Parser.xmlParser())

            val title = opfDoc.selectFirst("metadata > title, metadata > dc\\:title, dc\\:title, title")
                ?.text()?.trim()?.ifBlank { null } ?: fallbackTitle
            val author = opfDoc.selectFirst("metadata > creator, metadata > dc\\:creator, dc\\:creator, creator")
                ?.text()?.trim() ?: ""

            // manifest: id -> (href, mediaType, properties)
            data class ManifestItem(val id: String, val href: String, val mediaType: String, val properties: String)
            val manifestById = mutableMapOf<String, ManifestItem>()
            for (item in opfDoc.select("manifest > item")) {
                val id = item.attr("id").trim()
                val href = decodeHref(item.attr("href").trim())
                val mediaType = item.attr("media-type").trim()
                val props = item.attr("properties").trim()
                if (id.isNotEmpty() && href.isNotEmpty()) {
                    manifestById[id] = ManifestItem(id, resolvePath(opfDir, href), mediaType, props)
                }
            }

            // Cover image
            val coverBytes = findCoverBytes(zip, opfDoc, manifestById.values, opfDir)

            // Spine order
            val spineItems = mutableListOf<ManifestItem>()
            for (itemref in opfDoc.select("spine > itemref")) {
                val idref = itemref.attr("idref").trim()
                manifestById[idref]?.let { spineItems.add(it) }
            }
            if (spineItems.isEmpty()) {
                spineItems.addAll(
                    manifestById.values.filter {
                        it.mediaType.contains("html", true) || it.href.endsWith(".xhtml", true) || it.href.endsWith(".html", true)
                    }
                )
            }

            // TOC map: resolvedZipPath -> chapterTitle
            val tocTitleMap = LinkedHashMap<String, String>()
            // 1. Try EPUB3 nav
            val navItem = manifestById.values.firstOrNull {
                it.properties.split(Regex("\\s+")).any { p -> p == "nav" }
            }
            if (navItem != null) {
                parseNavToc(zip, navItem.href, tocTitleMap)
            }
            // 2. Fallback or supplement with EPUB2 NCX
            if (tocTitleMap.isEmpty()) {
                val tocAttr = opfDoc.selectFirst("spine")?.attr("toc")?.trim().orEmpty()
                val ncxItem = manifestById[tocAttr]
                    ?: manifestById.values.firstOrNull { it.mediaType.contains("ncx", true) || it.href.endsWith(".ncx", true) }
                if (ncxItem != null) {
                    parseNcxToc(zip, ncxItem.href, tocTitleMap)
                }
            }

            // Extract sections along spine
            val sections = mutableListOf<Pair<String, StringBuilder>>()
            spineItems.forEachIndexed { idx, item ->
                val rawBytes = readZipEntryBytes(zip, item.href) ?: return@forEachIndexed
                val html = decodeBytesSmart(rawBytes)
                val doc = Jsoup.parse(html)
                doc.select("script, style").remove()

                val docDir = item.href.substringBeforeLast('/', "")
                val extracted = StringBuilder()
                var firstHeading: String? = null

                val body = doc.body()
                if (body != null) {
                    extractHtmlBody(body, docDir, extracted) { h ->
                        if (firstHeading == null && h.isNotBlank()) firstHeading = h
                    }
                }
                val contentText = extracted.toString().trim()
                if (contentText.isEmpty()) return@forEachIndexed

                val tocTitle = tocTitleMap[item.href]
                val docTitle = doc.title().trim().takeIf { it.isNotBlank() && !it.equals("unknown", true) }
                val finalTitle = tocTitle
                    ?: firstHeading
                    ?: docTitle
                    ?: "第 ${sections.size + 1} 节"

                val fullSection = StringBuilder().apply {
                    if (!contentText.startsWith(finalTitle)) {
                        append(finalTitle).append('\n')
                    }
                    append(contentText).append('\n')
                }
                sections.add(finalTitle to fullSection)
            }

            if (sections.isEmpty()) {
                return fallbackText(bookId, title, targetUtf8File, "未能从该 EPUB 解析出可读文本内容（可能是纯扫描图片或加密 DRM 书籍）")
            }

            val (chapters, totalChars) = MarkdownHtmlFb2Parser.writeSectionsToUtf8(bookId, sections, targetUtf8File)
            return EpubParseResult(
                title = title,
                author = author,
                chapters = chapters,
                totalChars = totalChars,
                coverBytes = coverBytes
            )
        }
    }

    private fun extractHtmlBody(
        root: Element,
        docDir: String,
        out: StringBuilder,
        onHeading: (String) -> Unit
    ) {
        fun walk(node: Node) {
            when (node) {
                is TextNode -> {
                    val t = node.text().replace(Regex("[ \\t\\r\\n]+"), " ")
                    if (t.isNotBlank()) {
                        out.append(t)
                    }
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    when (tag) {
                        "img" -> {
                            val src = node.attr("src").trim()
                            if (src.isNotEmpty() && !src.startsWith("data:")) {
                                val resolved = resolvePath(docDir, decodeHref(src))
                                out.append("\n[[IMG:").append(resolved).append("]]\n")
                            }
                        }
                        "image" -> {
                            val src = (node.attr("xlink:href").ifBlank { node.attr("href") }).trim()
                            if (src.isNotEmpty()) {
                                val resolved = resolvePath(docDir, decodeHref(src))
                                out.append("\n[[IMG:").append(resolved).append("]]\n")
                            }
                        }
                        "br" -> out.append('\n')
                        "h1", "h2", "h3", "h4" -> {
                            val hText = node.text().trim()
                            if (hText.isNotEmpty()) {
                                onHeading(hText)
                                if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
                                out.append(hText).append('\n')
                            }
                        }
                        "p", "div", "li", "blockquote", "section", "article", "tr" -> {
                            val hasBlockChildren = node.children().any {
                                it.tagName().lowercase() in setOf(
                                    "p", "div", "h1", "h2", "h3", "h4", "ul", "ol", "li", "blockquote", "section", "table"
                                )
                            }
                            if (hasBlockChildren) {
                                for (child in node.childNodes()) walk(child)
                                if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
                            } else {
                                // Check if contains img inside inline wrapper
                                if (node.selectFirst("img, image") != null) {
                                    for (child in node.childNodes()) walk(child)
                                    if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
                                } else {
                                    val txt = node.text().trim()
                                    if (txt.isNotEmpty()) {
                                        if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
                                        out.append(txt).append('\n')
                                    }
                                }
                            }
                        }
                        else -> {
                            for (child in node.childNodes()) walk(child)
                        }
                    }
                }
            }
        }
        walk(root)
    }

    private fun parseNavToc(zip: ZipFile, navPath: String, out: LinkedHashMap<String, String>) {
        val bytes = readZipEntryBytes(zip, navPath) ?: return
        val navDir = navPath.substringBeforeLast('/', "")
        val doc = Jsoup.parse(decodeBytesSmart(bytes))
        val navEl = doc.selectFirst("nav[epub|type=toc], nav[type=toc], nav#toc, nav") ?: return
        for (a in navEl.select("a[href]")) {
            val href = decodeHref(a.attr("href").trim()).substringBefore('#')
            val label = a.text().trim()
            if (href.isNotEmpty() && label.isNotEmpty()) {
                val resolved = resolvePath(navDir, href)
                out.putIfAbsent(resolved, label)
            }
        }
    }

    private fun parseNcxToc(zip: ZipFile, ncxPath: String, out: LinkedHashMap<String, String>) {
        val bytes = readZipEntryBytes(zip, ncxPath) ?: return
        val ncxDir = ncxPath.substringBeforeLast('/', "")
        val doc = Jsoup.parse(decodeBytesSmart(bytes), "", Parser.xmlParser())
        for (np in doc.select("navPoint")) {
            val label = np.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
            val src = decodeHref(np.selectFirst("content")?.attr("src")?.trim().orEmpty()).substringBefore('#')
            if (label.isNotEmpty() && src.isNotEmpty()) {
                val resolved = resolvePath(ncxDir, src)
                out.putIfAbsent(resolved, label)
            }
        }
    }

    private fun <T> findCoverBytes(
        zip: ZipFile,
        opfDoc: org.jsoup.nodes.Document,
        items: Collection<T>,
        opfDir: String
    ): ByteArray? {
        // 1. EPUB3 properties="cover-image"
        for (item in opfDoc.select("manifest > item")) {
            val props = item.attr("properties")
            if (props.contains("cover-image")) {
                val path = resolvePath(opfDir, decodeHref(item.attr("href")))
                readZipEntryBytes(zip, path)?.let { return it }
            }
        }
        // 2. EPUB2 <meta name="cover" content="cover-id"/>
        val metaCoverId = opfDoc.selectFirst("metadata > meta[name=cover]")?.attr("content")?.trim()
        if (!metaCoverId.isNullOrBlank()) {
            val item = opfDoc.selectFirst("manifest > item[id=$metaCoverId]")
            if (item != null) {
                val path = resolvePath(opfDir, decodeHref(item.attr("href")))
                readZipEntryBytes(zip, path)?.let { return it }
            }
        }
        // 3. Fallback: manifest item whose id or href contains "cover" and is an image
        for (item in opfDoc.select("manifest > item")) {
            val id = item.attr("id").lowercase()
            val href = item.attr("href").lowercase()
            val mt = item.attr("media-type").lowercase()
            if ((mt.startsWith("image/") || href.endsWith(".jpg") || href.endsWith(".jpeg") || href.endsWith(".png")) &&
                (id.contains("cover") || href.contains("cover"))
            ) {
                val path = resolvePath(opfDir, decodeHref(item.attr("href")))
                readZipEntryBytes(zip, path)?.let { return it }
            }
        }
        return null
    }

    fun readZipEntryBytes(zip: ZipFile, path: String): ByteArray? {
        val clean = path.trimStart('/')
        val entry = zip.getEntry(clean)
            ?: zip.entries().asSequence().firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?: return null
        return zip.getInputStream(entry).use { it.readBytes() }
    }

    private fun decodeBytesSmart(bytes: ByteArray): String {
        val cs = CharsetDetector.detect(bytes)
        return String(bytes, cs)
    }

    private fun decodeHref(href: String): String {
        return runCatching { URLDecoder.decode(href, "UTF-8") }.getOrDefault(href)
    }

    internal fun resolvePath(baseDir: String, relative: String): String {
        val combined = if (baseDir.isBlank() || relative.startsWith("/")) {
            relative.trimStart('/')
        } else {
            "$baseDir/$relative"
        }
        val parts = ArrayDeque<String>()
        for (seg in combined.split('/')) {
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun fallbackText(
        bookId: String,
        title: String,
        targetUtf8File: File,
        msg: String
    ): EpubParseResult {
        val (chapters, totalChars) = MarkdownHtmlFb2Parser.writeSectionsToUtf8(
            bookId,
            listOf("提示" to StringBuilder(msg)),
            targetUtf8File
        )
        return EpubParseResult(title, "", chapters, totalChars, null)
    }
}
