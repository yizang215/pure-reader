package com.purereader.app.engine.parser

import com.purereader.app.data.model.ChapterEntity
import com.purereader.app.data.model.ChapterRuleEntity
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset

data class SplitPreviewResult(
    val usedRuleName: String,
    val totalChapters: Int,
    val sampleTitles: List<String>
)

data class SplitResult(
    val chapters: List<ChapterEntity>,
    val totalChars: Long,
    val usedRuleId: String,
    val usedRuleName: String
)

object ChapterSplitter {

    private const val FALLBACK_CHUNK_CHARS = 12000
    private const val MAX_TITLE_LENGTH = 56

    /**
     * 将原始 TXT 按探测编码流式转为规范 UTF-8（统一 LF 换行、剥离 BOM），返回总字符数。
     */
    fun normalizeTxtToUtf8File(sourceFile: File, charset: Charset, targetUtf8File: File): Long {
        var totalChars = 0L
        var firstChunk = true
        sourceFile.bufferedReader(charset, 64 * 1024).use { reader ->
            targetUtf8File.bufferedWriter(Charsets.UTF_8, 64 * 1024).use { writer ->
                var line: String? = reader.readLine()
                while (line != null) {
                    var clean = line
                    if (firstChunk) {
                        clean = clean.removePrefix("\uFEFF")
                        firstChunk = false
                    }
                    // 清理控制字符但保留 Tab
                    val sb = StringBuilder(clean.length)
                    for (ch in clean) {
                        if (ch == '\t' || ch.code >= 0x20) {
                            sb.append(ch)
                        }
                    }
                    val normalizedLine = sb.toString().trimEnd()
                    writer.write(normalizedLine)
                    writer.write('\n'.code)
                    totalChars += normalizedLine.length + 1
                    line = reader.readLine()
                }
            }
        }
        return totalChars
    }

    /**
     * 对已经是规范 UTF-8 的文件进行智能或指定规则分章。
     * @param selectedRuleId 为空或 "auto" 时启用智能自动识别。
     */
    fun splitUtf8File(
        bookId: String,
        utf8File: File,
        rules: List<ChapterRuleEntity>,
        selectedRuleId: String = ""
    ): SplitResult {
        val fileLen = utf8File.length()
        if (fileLen <= 0L) {
            return SplitResult(
                chapters = listOf(
                    ChapterEntity(
                        bookId = bookId,
                        chapterIndex = 0,
                        title = "正文",
                        startOffset = 0L,
                        endOffset = 0L,
                        charCount = 0
                    )
                ),
                totalChars = 0L,
                usedRuleId = "empty",
                usedRuleName = "单章全文"
            )
        }

        val activeRules = rules.filter { it.enabled }
        val specificRule = if (selectedRuleId.isNotBlank() && selectedRuleId != "auto") {
            rules.firstOrNull { it.id == selectedRuleId }
        } else null

        if (specificRule != null) {
            val regex = runCatching { Regex(specificRule.regexPattern) }.getOrNull()
            if (regex != null) {
                val (hits, totalChars) = scanMatches(utf8File, listOf(regex))
                val chapters = buildChaptersFromHits(bookId, fileLen, totalChars, hits, utf8File)
                return SplitResult(chapters, totalChars, specificRule.id, specificRule.name)
            }
        }

        // 智能自动识别：先评估每条启用规则的匹配质量，再决定单规则或联合规则，或长文本兜底分段
        data class Candidate(
            val rule: ChapterRuleEntity,
            val hits: List<Hit>,
            val totalChars: Long,
            val score: Double
        )

        var measuredTotalChars = 0L
        val candidates = mutableListOf<Candidate>()
        for (rule in activeRules) {
            val regex = runCatching { Regex(rule.regexPattern) }.getOrNull() ?: continue
            val (rawHits, totalChars) = scanMatches(utf8File, listOf(regex))
            measuredTotalChars = totalChars
            val filtered = filterFakeTocHits(rawHits)
            if (filtered.isNotEmpty()) {
                val score = evaluateCandidateScore(filtered, totalChars)
                candidates.add(Candidate(rule, filtered, totalChars, score))
            }
        }

        if (measuredTotalChars == 0L) {
            measuredTotalChars = countChars(utf8File)
        }

        // 优先尝试最合适主规则 + 特殊头尾章规则（如序章/番外）合并
        val best = candidates.maxByOrNull { it.score }
        if (best != null && best.hits.size >= 2) {
            // 如果最佳规则不是“序章/楔子”规则，尝试叠加特殊头尾章（仅允许匹配前序/尾声等）
            val specialRule = activeRules.firstOrNull { it.id == "rule_cn_brackets_special" }
            val mergedHits = if (specialRule != null && best.rule.id != specialRule.id) {
                val bestRegex = Regex(best.rule.regexPattern)
                val spRegex = Regex(specialRule.regexPattern)
                val (combinedRaw, tc) = scanMatches(utf8File, listOf(bestRegex, spRegex))
                measuredTotalChars = tc
                val combinedFiltered = filterFakeTocHits(combinedRaw)
                if (combinedFiltered.size >= best.hits.size) combinedFiltered else best.hits
            } else {
                best.hits
            }
            val chapters = buildChaptersFromHits(bookId, fileLen, measuredTotalChars, mergedHits, utf8File)
            return SplitResult(chapters, measuredTotalChars, best.rule.id, best.rule.name)
        }

        // 若单章无命中，兜底按字数在自然段落处切分
        val fallbackChapters = splitByCharBudget(bookId, utf8File, fileLen, measuredTotalChars)
        return SplitResult(fallbackChapters, measuredTotalChars, "fallback_chunk", "智能分段（无章节标题）")
    }

    fun previewSplit(
        utf8File: File,
        rules: List<ChapterRuleEntity>,
        selectedRuleId: String
    ): SplitPreviewResult {
        val result = splitUtf8File("preview", utf8File, rules, selectedRuleId)
        return SplitPreviewResult(
            usedRuleName = result.usedRuleName,
            totalChapters = result.chapters.size,
            sampleTitles = result.chapters.take(15).map { it.title }
        )
    }

    private data class Hit(
        val byteOffset: Long,
        val charOffset: Int,
        val title: String
    )

    private fun scanMatches(utf8File: File, regexes: List<Regex>): Pair<List<Hit>, Long> {
        val hits = mutableListOf<Hit>()
        var bytePos = 0L
        var charPos = 0L
        val lineBuf = ByteArrayOutputStream(256)

        BufferedInputStream(utf8File.inputStream(), 64 * 1024).use { input ->
            var lineStartByte = 0L
            var lineStartChar = 0L
            var lineCharCount = 0L
            while (true) {
                val b = input.read()
                if (b == -1) {
                    if (lineBuf.size() > 0) {
                        val lineStr = lineBuf.toString(Charsets.UTF_8.name())
                        checkLineMatch(lineStr, lineStartByte, lineStartChar, regexes, hits)
                        charPos += lineCharCount
                    }
                    break
                }
                bytePos++
                if (b == '\n'.code) {
                    val lineStr = lineBuf.toString(Charsets.UTF_8.name())
                    checkLineMatch(lineStr, lineStartByte, lineStartChar, regexes, hits)
                    charPos += lineCharCount + 1
                    lineBuf.reset()
                    lineCharCount = 0L
                    lineStartByte = bytePos
                    lineStartChar = charPos
                } else {
                    if ((b and 0xC0) != 0x80) {
                        lineCharCount++
                    }
                    if (lineBuf.size() < 512) {
                        lineBuf.write(b)
                    }
                }
            }
        }
        return hits to charPos
    }

    private fun checkLineMatch(
        line: String,
        byteOffset: Long,
        charOffset: Long,
        regexes: List<Regex>,
        out: MutableList<Hit>
    ) {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_TITLE_LENGTH) return
        // 排除末尾是句子标点符号且过长的正文句
        if (trimmed.length > 32 && (trimmed.endsWith("。") || trimmed.endsWith("”") || trimmed.endsWith("！"))) {
            return
        }
        for (regex in regexes) {
            if (regex.matches(trimmed)) {
                out.add(Hit(byteOffset, charOffset.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), trimmed))
                break
            }
        }
    }

    /**
     * 过滤假目录：连续多行间距极短（< 45 字符）的标题群保留最后一条或全部合并排除。
     */
    private fun filterFakeTocHits(rawHits: List<Hit>): List<Hit> {
        if (rawHits.size <= 2) return rawHits
        val result = mutableListOf<Hit>()
        var i = 0
        while (i < rawHits.size) {
            val cur = rawHits[i]
            // 如果连续 >=4 条标题彼此之间距离都小于 60 个字符，极可能是文本开头的目录列表
            var runEnd = i
            while (runEnd + 1 < rawHits.size &&
                (rawHits[runEnd + 1].charOffset - rawHits[runEnd].charOffset) < 60
            ) {
                runEnd++
            }
            if (runEnd - i >= 3) {
                // 跳过这一段伪目录
                i = runEnd + 1
            } else {
                result.add(cur)
                i++
            }
        }
        return result
    }

    private fun evaluateCandidateScore(hits: List<Hit>, totalChars: Long): Double {
        if (hits.size < 2 || totalChars <= 0) return -1.0
        val avgLen = totalChars.toDouble() / hits.size
        // 正常网络/出版小说平均每章通常在 800 ~ 12000 字
        val lenScore = when {
            avgLen in 600.0..15000.0 -> 100.0
            avgLen in 200.0..600.0 -> 50.0
            avgLen in 15000.0..40000.0 -> 40.0
            else -> 10.0
        }
        val countBonus = minOf(hits.size, 300) * 0.25
        return lenScore + countBonus
    }

    private fun buildChaptersFromHits(
        bookId: String,
        fileByteLength: Long,
        totalChars: Long,
        hits: List<Hit>,
        utf8File: File
    ): List<ChapterEntity> {
        if (hits.isEmpty()) {
            return splitByCharBudget(bookId, utf8File, fileByteLength, totalChars)
        }
        val chapters = mutableListOf<ChapterEntity>()
        var index = 0
        val first = hits.first()
        // 如果第一章前面有较长内容（> 40 字符），生成“序章 / 开始”
        if (first.byteOffset > 0 && first.charOffset > 40) {
            chapters.add(
                ChapterEntity(
                    bookId = bookId,
                    chapterIndex = index++,
                    title = "序章 / 开始",
                    startOffset = 0L,
                    endOffset = first.byteOffset,
                    charCount = first.charOffset
                )
            )
        }
        for (i in hits.indices) {
            val cur = hits[i]
            val next = hits.getOrNull(i + 1)
            val endByte = next?.byteOffset ?: fileByteLength
            val endChar = next?.charOffset?.toLong() ?: totalChars
            val chars = (endChar - cur.charOffset).coerceAtLeast(1L).toInt()
            chapters.add(
                ChapterEntity(
                    bookId = bookId,
                    chapterIndex = index++,
                    title = cur.title,
                    startOffset = cur.byteOffset,
                    endOffset = endByte,
                    charCount = chars
                )
            )
        }
        return chapters
    }

    private fun splitByCharBudget(
        bookId: String,
        utf8File: File,
        fileByteLength: Long,
        totalChars: Long
    ): List<ChapterEntity> {
        if (totalChars <= FALLBACK_CHUNK_CHARS * 1.2) {
            return listOf(
                ChapterEntity(
                    bookId = bookId,
                    chapterIndex = 0,
                    title = "正文",
                    startOffset = 0L,
                    endOffset = fileByteLength,
                    charCount = totalChars.coerceAtLeast(1L).toInt()
                )
            )
        }
        val chapters = mutableListOf<ChapterEntity>()
        var sectionIdx = 1
        var curStartByte = 0L
        var curStartChar = 0L
        var bytePos = 0L
        var charPos = 0L
        val lineBuf = ByteArrayOutputStream(256)

        BufferedInputStream(utf8File.inputStream(), 64 * 1024).use { input ->
            while (true) {
                val b = input.read()
                if (b == -1) {
                    if (lineBuf.size() > 0) {
                        charPos += lineBuf.toString(Charsets.UTF_8.name()).length
                    }
                    break
                }
                bytePos++
                if (b == '\n'.code) {
                    val lineLen = lineBuf.toString(Charsets.UTF_8.name()).length
                    charPos += lineLen + 1
                    lineBuf.reset()
                    if (charPos - curStartChar >= FALLBACK_CHUNK_CHARS) {
                        chapters.add(
                            ChapterEntity(
                                bookId = bookId,
                                chapterIndex = chapters.size,
                                title = "第 $sectionIdx 节",
                                startOffset = curStartByte,
                                endOffset = bytePos,
                                charCount = (charPos - curStartChar).toInt()
                            )
                        )
                        sectionIdx++
                        curStartByte = bytePos
                        curStartChar = charPos
                    }
                } else {
                    lineBuf.write(b)
                }
            }
        }
        if (curStartByte < fileByteLength || chapters.isEmpty()) {
            chapters.add(
                ChapterEntity(
                    bookId = bookId,
                    chapterIndex = chapters.size,
                    title = "第 $sectionIdx 节",
                    startOffset = curStartByte,
                    endOffset = fileByteLength,
                    charCount = (charPos - curStartChar).coerceAtLeast(1L).toInt()
                )
            )
        }
        return chapters
    }

    private fun countChars(utf8File: File): Long {
        var total = 0L
        utf8File.bufferedReader(Charsets.UTF_8).use { reader ->
            val buf = CharArray(8192)
            while (true) {
                val n = reader.read(buf)
                if (n <= 0) break
                total += n
            }
        }
        return total
    }
}
