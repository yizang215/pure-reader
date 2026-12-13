package com.purereader.app.engine.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MarkdownHtmlFb2ParserTest {

    @Test
    fun parsesMarkdownSections() {
        val src = File.createTempFile("test_md", ".md")
        val out = File.createTempFile("out_md", ".txt")
        try {
            src.writeText(
                """
                # 清阅测试手册
                这是导言段落。
                ## 第一节 安装指南
                将 APK 安装到手机中即可离线阅读。
                ```kotlin
                # 代码块内的井号不应触发分章
                val x = 1
                ```
                ## 第二节 排版特性
                支持自定义字体、行距和颜色。
                """.trimIndent(),
                Charsets.UTF_8
            )
            val res = MarkdownHtmlFb2Parser.parseMarkdown("m1", src, "默认名", out)
            assertEquals("清阅测试手册", res.title)
            assertEquals(3, res.chapters.size)
            assertEquals("清阅测试手册", res.chapters[0].title)
            assertEquals("第一节 安装指南", res.chapters[1].title)
            assertEquals("第二节 排版特性", res.chapters[2].title)
        } finally {
            src.delete()
            out.delete()
        }
    }

    @Test
    fun parsesHtmlAndFb2Books() {
        val htmlSrc = File.createTempFile("test_html", ".html")
        val htmlOut = File.createTempFile("out_html", ".txt")
        val fb2Src = File.createTempFile("test_fb2", ".fb2")
        val fb2Out = File.createTempFile("out_fb2", ".txt")
        try {
            htmlSrc.writeText(
                """
                <html><head><meta charset="utf-8"><title>网页样书</title></head>
                <body>
                <script>console.log('ignored')</script>
                <h1>第一章 云起</h1><p>长风破浪会有时。</p>
                <h2>第二章 沧海</h2><p>直挂云帆济沧海。</p>
                </body></html>
                """.trimIndent(),
                Charsets.UTF_8
            )
            val hRes = MarkdownHtmlFb2Parser.parseHtml("h1", htmlSrc, "fallback", htmlOut)
            assertEquals("网页样书", hRes.title)
            assertEquals(2, hRes.chapters.size)
            assertTrue(htmlOut.readText().contains("长风破浪会有时"))

            fb2Src.writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <FictionBook>
                  <description><title-info>
                    <book-title>星辰大海</book-title>
                    <author><first-name>林</first-name><last-name>墨</last-name></author>
                  </title-info></description>
                  <body>
                    <section><title><p>序幕</p></title><p>夜空静谧深邃。</p></section>
                    <section><title><p>远航</p></title><p>星舰缓缓驶出港湾。</p></section>
                  </body>
                </FictionBook>
                """.trimIndent(),
                Charsets.UTF_8
            )
            val fRes = MarkdownHtmlFb2Parser.parseFb2("f1", fb2Src, "fallback", fb2Out)
            assertEquals("星辰大海", fRes.title)
            assertEquals("林 墨", fRes.author)
            assertEquals(2, fRes.chapters.size)
            assertEquals("序幕", fRes.chapters[0].title)
            assertEquals("远航", fRes.chapters[1].title)
        } finally {
            htmlSrc.delete(); htmlOut.delete()
            fb2Src.delete(); fb2Out.delete()
        }
    }

    @Test
    fun parsesEpubBookWithTocAndCover() {
        val epubFile = File.createTempFile("test_book", ".epub")
        val outUtf8 = File.createTempFile("out_epub", ".txt")
        try {
            val fakeCover = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            ZipOutputStream(epubFile.outputStream()).use { zos ->
                fun put(name: String, content: ByteArray) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(content)
                    zos.closeEntry()
                }
                put("mimetype", "application/epub+zip".toByteArray(Charsets.UTF_8))
                put(
                    "META-INF/container.xml",
                    """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray()
                )
                put("OEBPS/cover.png", fakeCover)
                put(
                    "OEBPS/content.opf",
                    """<?xml version="1.0" encoding="utf-8"?>
                    <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>松风集</dc:title>
                        <dc:creator>清阅测试</dc:creator>
                        <meta name="cover" content="c1"/>
                      </metadata>
                      <manifest>
                        <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                        <item id="c1" href="cover.png" media-type="image/png" properties="cover-image"/>
                        <item id="ch1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine toc="ncx">
                        <itemref idref="ch1"/>
                        <itemref idref="ch2"/>
                      </spine>
                    </package>""".trimIndent().toByteArray()
                )
                put(
                    "OEBPS/toc.ncx",
                    """<?xml version="1.0" encoding="utf-8"?>
                    <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/">
                      <navMap>
                        <navPoint id="n1"><navLabel><text>卷一 听雨</text></navLabel><content src="text/ch1.xhtml"/></navPoint>
                        <navPoint id="n2"><navLabel><text>卷二 踏雪</text></navLabel><content src="text/ch2.xhtml"/></navPoint>
                      </navMap>
                    </ncx>""".trimIndent().toByteArray()
                )
                put(
                    "OEBPS/text/ch1.xhtml",
                    """<html><body><p>春夜喜雨，随风潜入夜。</p><img src="../cover.png"/></body></html>""".toByteArray()
                )
                put(
                    "OEBPS/text/ch2.xhtml",
                    """<html><body><p>晚来天欲雪，能饮一杯无。</p></body></html>""".toByteArray()
                )
            }

            val res = EpubParser.parse("e1", epubFile, "fallback", outUtf8)
            assertEquals("松风集", res.title)
            assertEquals("清阅测试", res.author)
            assertNotNull(res.coverBytes)
            assertEquals(2, res.chapters.size)
            assertEquals("卷一 听雨", res.chapters[0].title)
            assertEquals("卷二 踏雪", res.chapters[1].title)
            val txt = outUtf8.readText(Charsets.UTF_8)
            assertTrue(txt.contains("[[IMG:OEBPS/cover.png]]"))
            assertTrue(txt.contains("春夜喜雨"))
        } finally {
            epubFile.delete()
            outUtf8.delete()
        }
    }
}
