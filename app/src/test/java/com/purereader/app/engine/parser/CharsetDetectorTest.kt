package com.purereader.app.engine.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class CharsetDetectorTest {

    @Test
    fun detectsUtf8AndUtf8Bom() {
        val sample = "第一章 山雨欲来风满楼\n清风拂面，月落乌啼。".toByteArray(Charsets.UTF_8)
        assertEquals(Charsets.UTF_8, CharsetDetector.detect(sample))

        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample
        assertEquals(Charsets.UTF_8, CharsetDetector.detect(bom))
    }

    @Test
    fun detectsGb18030FromGbkBytes() {
        val gb18030 = Charset.forName("GB18030")
        val text = "楔子 江湖夜雨十年灯\n主角踏入幽谷，只见松涛阵阵，雾气缭绕，远处传来清脆钟声。" +
            "这里有很多中文字符用来保证统计检测和启发式打分准确无误。山重水复疑无路，柳暗花明又一村。"
        val bytes = text.toByteArray(gb18030)
        val detected = CharsetDetector.detect(bytes)
        assertTrue(
            "Expected GB18030/GBK but got ${detected.name()}",
            detected.name().uppercase().contains("GB")
        )
        assertEquals(text, String(bytes, detected))
    }

    @Test
    fun detectsUtf16LeWithAndWithoutBom() {
        val text = "Chapter 1 The Dawn\n第一章 黎明时分"
        val withBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
        assertEquals(Charsets.UTF_16LE, CharsetDetector.detect(withBom))

        val noBom = ("Hello World PureReader Test\n".repeat(4)).toByteArray(Charsets.UTF_16LE)
        assertEquals(Charsets.UTF_16LE, CharsetDetector.detect(noBom))
    }
}
