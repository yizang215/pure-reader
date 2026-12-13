package com.purereader.app.engine.parser

import com.purereader.app.data.db.ReaderDatabase
import com.purereader.app.data.model.ChapterRuleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.Charset

class ChapterSplitterTest {

    @Test
    fun splitsChineseNovelWithPrologueAndChapters() {
        val tmpSrc = File.createTempFile("novel_gbk", ".txt")
        val tmpUtf8 = File.createTempFile("novel_utf8", ".txt")
        try {
            val content = buildString {
                append("这是一段较长的前言介绍文字，描述了整部小说发生的背景时代、人物关系和世界观设定，字数超过四十个字以确保生成序章。\n\n")
                append("第1章 初出茅庐\n")
                append("少年背起行囊离开了家乡。\n".repeat(40))
                append("第二章 风起云涌\n")
                append("江湖之中早已暗流涌动。\n".repeat(40))
                append("第3章 决战紫禁\n")
                append("月圆之夜，剑气纵横三万里。\n".repeat(40))
            }
            val gb = Charset.forName("GB18030")
            tmpSrc.writeBytes(content.toByteArray(gb))

            val detected = CharsetDetector.detect(tmpSrc)
            ChapterSplitter.normalizeTxtToUtf8File(tmpSrc, detected, tmpUtf8)
            val res = ChapterSplitter.splitUtf8File(
                bookId = "b1",
                utf8File = tmpUtf8,
                rules = ReaderDatabase.BUILTIN_CHAPTER_RULES,
                selectedRuleId = ""
            )

            assertEquals(4, res.chapters.size)
            assertEquals("序章 / 开始", res.chapters[0].title)
            assertEquals("第1章 初出茅庐", res.chapters[1].title)
            assertEquals("第二章 风起云涌", res.chapters[2].title)
            assertEquals("第3章 决战紫禁", res.chapters[3].title)

            // 验证 byte offset 精确可读
            val allBytes = tmpUtf8.readBytes()
            val ch2Text = String(
                allBytes,
                res.chapters[2].startOffset.toInt(),
                (res.chapters[2].endOffset - res.chapters[2].startOffset).toInt(),
                Charsets.UTF_8
            )
            assertTrue(ch2Text.startsWith("第二章 风起云涌"))
        } finally {
            tmpSrc.delete()
            tmpUtf8.delete()
        }
    }

    @Test
    fun splitsEnglishChaptersAndCustomRegex() {
        val tmpUtf8 = File.createTempFile("en_utf8", ".txt")
        try {
            val content = buildString {
                append("Chapter 1 The Beginning\n")
                append("Once upon a time in a faraway kingdom.\n".repeat(25))
                append("Chapter 2 The Journey\n")
                append("They crossed the misty mountains at dawn.\n".repeat(25))
            }
            tmpUtf8.writeText(content, Charsets.UTF_8)

            val autoRes = ChapterSplitter.splitUtf8File(
                bookId = "b2",
                utf8File = tmpUtf8,
                rules = ReaderDatabase.BUILTIN_CHAPTER_RULES,
                selectedRuleId = ""
            )
            assertEquals(2, autoRes.chapters.size)
            assertEquals("Chapter 1 The Beginning", autoRes.chapters[0].title)

            // 自定义规则测试
            val customRule = ChapterRuleEntity(
                id = "custom_star",
                name = "星号分节",
                regexPattern = "^\\s*\\*\\*\\*.+\\*\\*\\*\\s*$"
            )
            val starText = "*** 第一部分 ***\n内容一\n*** 第二部分 ***\n内容二\n"
            tmpUtf8.writeText(starText, Charsets.UTF_8)
            val customRes = ChapterSplitter.splitUtf8File("b3", tmpUtf8, listOf(customRule), "custom_star")
            assertEquals(2, customRes.chapters.size)
            assertEquals("*** 第一部分 ***", customRes.chapters[0].title)
        } finally {
            tmpUtf8.delete()
        }
    }

    @Test
    fun splitsLongUnheadedTextIntoFallbackSections() {
        val tmpUtf8 = File.createTempFile("plain_long", ".txt")
        try {
            val line = "这是一段没有章节标题的纯文本散文段落内容，用于测试超长无标题文本的自动兜底切分逻辑。\n"
            val content = line.repeat(400) // ~16,400 chars > 12,000 threshold
            tmpUtf8.writeText(content, Charsets.UTF_8)

            val res = ChapterSplitter.splitUtf8File("b4", tmpUtf8, ReaderDatabase.BUILTIN_CHAPTER_RULES, "")
            assertTrue("Should split into >=2 fallback sections, got ${res.chapters.size}", res.chapters.size >= 2)
            assertEquals("第 1 节", res.chapters[0].title)
        } finally {
            tmpUtf8.delete()
        }
    }

    @Test
    fun singlePassScanHandlesVeryLongParagraphsAndMergesPrologue() {
        val tmpUtf8 = File.createTempFile("long_para", ".txt")
        try {
            val longPara = "这是一个超过一千字节的超长正文段落，用于验证单遍缓冲扫描跳过长行解码时字符计数和字节偏移依然完全精确。".repeat(30)
            val content = buildString {
                append("楔子 缘起\n")
                append(longPara).append('\n')
                append("第1章 初遇\n")
                append(longPara).append('\n')
                append("第2章 重逢\n")
                append("简短结尾。\n")
            }
            tmpUtf8.writeText(content, Charsets.UTF_8)

            val res = ChapterSplitter.splitUtf8File("b5", tmpUtf8, ReaderDatabase.BUILTIN_CHAPTER_RULES, "")
            assertEquals(3, res.chapters.size)
            assertEquals("楔子 缘起", res.chapters[0].title)
            assertEquals("第1章 初遇", res.chapters[1].title)
            assertEquals("第2章 重逢", res.chapters[2].title)
            assertEquals(content.length.toLong(), res.totalChars)

            val bytes = tmpUtf8.readBytes()
            val ch2 = String(
                bytes,
                res.chapters[2].startOffset.toInt(),
                (res.chapters[2].endOffset - res.chapters[2].startOffset).toInt(),
                Charsets.UTF_8
            )
            assertEquals("第2章 重逢\n简短结尾。\n", ch2)
        } finally {
            tmpUtf8.delete()
        }
    }
}
