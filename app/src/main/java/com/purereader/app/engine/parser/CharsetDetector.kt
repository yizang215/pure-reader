package com.purereader.app.engine.parser

import org.mozilla.universalchardet.UniversalDetector
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

object CharsetDetector {

    fun detect(file: File): Charset {
        val sampleSize = minOf(file.length(), 128L * 1024L).toInt().coerceAtLeast(0)
        val buffer = ByteArray(sampleSize)
        file.inputStream().use { input ->
            var readTotal = 0
            while (readTotal < sampleSize) {
                val n = input.read(buffer, readTotal, sampleSize - readTotal)
                if (n <= 0) break
                readTotal += n
            }
            val actual = if (readTotal == sampleSize) buffer else buffer.copyOf(readTotal)
            return detect(actual)
        }
    }

    fun detect(inputStream: InputStream): Charset {
        val buffer = ByteArray(128 * 1024)
        var readTotal = 0
        while (readTotal < buffer.size) {
            val n = inputStream.read(buffer, readTotal, buffer.size - readTotal)
            if (n <= 0) break
            readTotal += n
        }
        return detect(if (readTotal == buffer.size) buffer else buffer.copyOf(readTotal))
    }

    fun detect(bytes: ByteArray): Charset {
        if (bytes.isEmpty()) return Charsets.UTF_8

        // 1. BOM 探测
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return Charsets.UTF_8
        }
        if (bytes.size >= 4 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xFE.toByte() &&
            bytes[2] == 0x00.toByte() &&
            bytes[3] == 0x00.toByte()
        ) {
            return Charset.forName("UTF-32LE")
        }
        if (bytes.size >= 4 &&
            bytes[0] == 0x00.toByte() &&
            bytes[1] == 0x00.toByte() &&
            bytes[2] == 0xFE.toByte() &&
            bytes[3] == 0xFF.toByte()
        ) {
            return Charset.forName("UTF-32BE")
        }
        if (bytes.size >= 2 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xFE.toByte()
        ) {
            return Charsets.UTF_16LE
        }
        if (bytes.size >= 2 &&
            bytes[0] == 0xFE.toByte() &&
            bytes[1] == 0xFF.toByte()
        ) {
            return Charsets.UTF_16BE
        }

        // 2. 无 BOM 的 UTF-16 启发式检测（大量 0x00 交替）
        if (bytes.size >= 16) {
            var evenZeros = 0
            var oddZeros = 0
            val checkLen = minOf(bytes.size, 2048)
            for (i in 0 until checkLen) {
                if (bytes[i] == 0.toByte()) {
                    if (i % 2 == 0) evenZeros++ else oddZeros++
                }
            }
            if (oddZeros > checkLen / 5 && evenZeros < checkLen / 20) {
                return Charsets.UTF_16LE
            }
            if (evenZeros > checkLen / 5 && oddZeros < checkLen / 20) {
                return Charsets.UTF_16BE
            }
        }

        // 3. 严格 UTF-8 校验（避免截取在多字节末尾导致误判，回退 4 字节）
        val safeLen = findSafeUtf8PrefixLength(bytes)
        val hasHighBit = (0 until safeLen).any { (bytes[it].toInt() and 0x80) != 0 }
        if (!hasHighBit) {
            return Charsets.UTF_8
        }
        if (isValidUtf8(bytes, safeLen)) {
            return Charsets.UTF_8
        }

        // 4. juniversalchardet 检测
        val detector = UniversalDetector(null)
        detector.handleData(bytes, 0, bytes.size)
        detector.dataEnd()
        val detectedName = detector.detectedCharset?.uppercase()
        detector.reset()

        if (!detectedName.isNullOrBlank()) {
            val normalized = when {
                detectedName == "GB2312" || detectedName == "GBK" || detectedName == "GB18030" -> "GB18030"
                detectedName == "BIG5" -> "Big5"
                detectedName == "UTF-8" -> "UTF-8"
                else -> detectedName
            }
            runCatching { return Charset.forName(normalized) }
        }

        // 5. 中文常见编码打分兜底（GB18030 vs Big5）
        val gb18030 = Charset.forName("GB18030")
        val big5 = runCatching { Charset.forName("Big5") }.getOrNull() ?: return gb18030
        val gbScore = scoreDecodedText(String(bytes, gb18030))
        val big5Score = scoreDecodedText(String(bytes, big5))
        return if (big5Score > gbScore * 1.15) big5 else gb18030
    }

    private fun findSafeUtf8PrefixLength(bytes: ByteArray): Int {
        var len = bytes.size
        var back = 0
        while (len > 0 && back < 4 && (bytes[len - 1].toInt() and 0xC0) == 0x80) {
            len--
            back++
        }
        if (len > 0 && (bytes[len - 1].toInt() and 0x80) != 0) {
            // 如果末尾是个未结束的多字节首字节，也回退掉
            val b = bytes[len - 1].toInt() and 0xFF
            val expected = when {
                b and 0xE0 == 0xC0 -> 2
                b and 0xF0 == 0xE0 -> 3
                b and 0xF8 == 0xF0 -> 4
                else -> 1
            }
            if (len - 1 + expected > bytes.size) {
                len--
            }
        }
        return len.coerceAtLeast(0)
    }

    private fun isValidUtf8(bytes: ByteArray, length: Int): Boolean {
        if (length <= 0) return true
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes, 0, length))
            true
        } catch (_: CharacterCodingException) {
            false
        }
    }

    private fun scoreDecodedText(text: String): Double {
        if (text.isEmpty()) return 0.0
        var cjk = 0
        var replacement = 0
        for (ch in text) {
            when {
                ch == '\uFFFD' -> replacement++
                ch in '\u4E00'..'\u9FFF' -> cjk++
            }
        }
        return cjk * 2.0 - replacement * 10.0
    }
}
