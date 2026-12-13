package com.purereader.app.engine.pagination

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.purereader.app.data.model.BookEntity
import com.purereader.app.data.model.BookFormat
import com.purereader.app.data.model.BuiltinFontOption
import com.purereader.app.data.model.CustomFontEntity
import com.purereader.app.data.model.ReaderConfig
import com.purereader.app.engine.parser.EpubParser
import java.io.File
import java.util.zip.ZipFile

sealed class PageElement {
    data class TextLineSlice(
        val layout: StaticLayout,
        val lineIndex: Int,
        val yOffsetInContent: Float,
        val startCharInChapter: Int,
        val endCharInChapter: Int,
        val lineText: String,
        val isChapterTitle: Boolean
    ) : PageElement()

    data class ImageBlock(
        val entryPath: String,
        val yOffsetInContent: Float,
        val widthPx: Int,
        val heightPx: Int
    ) : PageElement()
}

data class ReaderPage(
    val pageIndex: Int,
    val startCharOffset: Int,
    val endCharOffset: Int,
    val elements: List<PageElement>,
    val plainText: String
)

data class PaginatedChapter(
    val chapterIndex: Int,
    val chapterTitle: String,
    val rawText: String,
    val pages: List<ReaderPage>
) {
    fun findPageForCharOffset(charOffset: Int): Int {
        if (pages.isEmpty()) return 0
        val idx = pages.indexOfFirst { charOffset in it.startCharOffset..it.endCharOffset }
        if (idx >= 0) return idx
        return pages.indexOfLast { it.startCharOffset <= charOffset }.coerceAtLeast(0)
    }
}

object TextPaginator {

    private val imgMarkerRegex = Regex("^\\[\\[IMG:(.+?)]]$")

    fun resolveTypeface(
        config: ReaderConfig,
        customFonts: List<CustomFontEntity>
    ): Typeface {
        val base = when (config.fontId) {
            BuiltinFontOption.SYSTEM_SERIF.id -> Typeface.SERIF
            BuiltinFontOption.SYSTEM_SANS.id -> Typeface.SANS_SERIF
            BuiltinFontOption.SYSTEM_MONO.id -> Typeface.MONOSPACE
            BuiltinFontOption.SYSTEM_DEFAULT.id -> Typeface.DEFAULT
            else -> {
                val custom = customFonts.firstOrNull { it.id == config.fontId }
                if (custom != null && File(custom.filePath).exists()) {
                    runCatching { Typeface.createFromFile(custom.filePath) }.getOrElse { Typeface.SERIF }
                } else {
                    Typeface.SERIF
                }
            }
        }
        return if (config.fontWeightBold) {
            Typeface.create(base, Typeface.BOLD)
        } else {
            base
        }
    }

    fun buildTextPaint(
        context: Context,
        config: ReaderConfig,
        customFonts: List<CustomFontEntity>
    ): TextPaint {
        val density = context.resources.displayMetrics.density
        val scaledDensity = context.resources.displayMetrics.scaledDensity
        val typeface = resolveTypeface(config, customFonts)
        return TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            textSize = config.fontSizeSp * scaledDensity
            color = config.activeTextColor.toInt()
            this.typeface = typeface
            letterSpacing = config.letterSpacingEm
            isSubpixelText = true
            density.let { /* keep density ref clean */ }
        }
    }

    fun paginate(
        context: Context,
        book: BookEntity,
        chapterIndex: Int,
        chapterTitle: String,
        rawText: String,
        config: ReaderConfig,
        customFonts: List<CustomFontEntity>,
        contentWidthPx: Int,
        contentHeightPx: Int
    ): PaginatedChapter {
        if (contentWidthPx <= 32 || contentHeightPx <= 32) {
            return PaginatedChapter(chapterIndex, chapterTitle, rawText, emptyList())
        }

        val density = context.resources.displayMetrics.density
        val bodyPaint = buildTextPaint(context, config, customFonts)
        val titlePaint = TextPaint(bodyPaint).apply {
            textSize = bodyPaint.textSize * 1.24f
            typeface = Typeface.create(bodyPaint.typeface, Typeface.BOLD)
        }
        val paragraphGapPx = config.paragraphSpacingDp * density

        // 预先准备 EPUB zip 尺寸查询以精确预留图片高度
        val epubZip = if (book.format == BookFormat.EPUB && File(book.filePath).exists()) {
            runCatching { ZipFile(book.filePath) }.getOrNull()
        } else null

        val pages = mutableListOf<ReaderPage>()
        var currentElements = mutableListOf<PageElement>()
        var currentY = 0f
        var currentPageStartChar = -1
        var currentPageEndChar = 0
        val currentPagePlain = StringBuilder()

        fun flushPage() {
            if (currentElements.isNotEmpty()) {
                val startC = if (currentPageStartChar >= 0) currentPageStartChar else currentPageEndChar
                pages.add(
                    ReaderPage(
                        pageIndex = pages.size,
                        startCharOffset = startC,
                        endCharOffset = currentPageEndChar.coerceAtLeast(startC),
                        elements = currentElements,
                        plainText = currentPagePlain.toString()
                    )
                )
            }
            currentElements = mutableListOf()
            currentY = 0f
            currentPageStartChar = -1
            currentPagePlain.clear()
        }

        try {
            var charCursor = 0
            val lines = rawText.split('\n')
            val totalLines = lines.size

            for (idx in lines.indices) {
                val rawLine = lines[idx]
                val lineStartInChapter = charCursor
                val lineEndInChapter = charCursor + rawLine.length
                charCursor += rawLine.length + 1

                val trimmed = rawLine.trim()
                if (trimmed.isEmpty()) continue

                val imgMatch = imgMarkerRegex.matchEntire(trimmed)
                if (imgMatch != null) {
                    val entryPath = imgMatch.groupValues[1]
                    val (imgW, imgH) = measureImageSize(epubZip, entryPath, contentWidthPx, contentHeightPx)
                    if (currentY > 0f && currentY + imgH > contentHeightPx) {
                        flushPage()
                    }
                    if (currentPageStartChar < 0) currentPageStartChar = lineStartInChapter
                    currentPageEndChar = lineEndInChapter
                    currentElements.add(
                        PageElement.ImageBlock(
                            entryPath = entryPath,
                            yOffsetInContent = currentY,
                            widthPx = imgW,
                            heightPx = imgH
                        )
                    )
                    currentY += imgH + paragraphGapPx
                    continue
                }

                // 首个非空行且文本等于/接近章节标题时按标题渲染
                val isTitleLine = (idx <= 1 && trimmed == chapterTitle.trim())
                val displayText = if (!isTitleLine && config.firstLineIndent) {
                    "\u3000\u3000$trimmed"
                } else {
                    trimmed
                }
                val indentDelta = if (!isTitleLine && config.firstLineIndent) 2 else 0
                val trimmedLeadingLen = rawLine.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)

                val paint = if (isTitleLine) titlePaint else bodyPaint
                val builder = StaticLayout.Builder.obtain(displayText, 0, displayText.length, paint, contentWidthPx)
                    .setLineSpacing(0f, config.lineSpacingMultiplier)
                    .setIncludePad(false)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !isTitleLine && config.justifyText) {
                    builder.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
                }
                val layout = builder.build()

                for (l in 0 until layout.lineCount) {
                    val lineTop = layout.getLineTop(l)
                    val lineBottom = layout.getLineBottom(l)
                    val lineH = (lineBottom - lineTop).toFloat()

                    if (currentY > 0f && currentY + lineH > contentHeightPx) {
                        flushPage()
                    }

                    val lStart = layout.getLineStart(l)
                    val lEnd = layout.getLineEnd(l)
                    val sliceText = displayText.substring(lStart, lEnd)

                    val mappedStart = (lineStartInChapter + trimmedLeadingLen + (lStart - indentDelta).coerceAtLeast(0))
                        .coerceIn(lineStartInChapter, lineEndInChapter)
                    val mappedEnd = (lineStartInChapter + trimmedLeadingLen + (lEnd - indentDelta).coerceAtLeast(0))
                        .coerceIn(mappedStart, lineEndInChapter)

                    if (currentPageStartChar < 0) currentPageStartChar = mappedStart
                    currentPageEndChar = mappedEnd
                    currentPagePlain.append(sliceText)

                    currentElements.add(
                        PageElement.TextLineSlice(
                            layout = layout,
                            lineIndex = l,
                            yOffsetInContent = currentY,
                            startCharInChapter = mappedStart,
                            endCharInChapter = mappedEnd,
                            lineText = sliceText,
                            isChapterTitle = isTitleLine
                        )
                    )
                    currentY += lineH
                }

                currentY += if (isTitleLine) paragraphGapPx * 1.4f else paragraphGapPx
                if (currentPagePlain.isNotEmpty() && idx < totalLines - 1) {
                    currentPagePlain.append('\n')
                }
            }

            flushPage()
        } finally {
            epubZip?.close()
        }

        if (pages.isEmpty()) {
            pages.add(
                ReaderPage(
                    pageIndex = 0,
                    startCharOffset = 0,
                    endCharOffset = rawText.length,
                    elements = emptyList(),
                    plainText = ""
                )
            )
        }

        return PaginatedChapter(
            chapterIndex = chapterIndex,
            chapterTitle = chapterTitle,
            rawText = rawText,
            pages = pages
        )
    }

    private fun measureImageSize(
        zip: ZipFile?,
        entryPath: String,
        contentWidthPx: Int,
        contentHeightPx: Int
    ): Pair<Int, Int> {
        val defaultW = (contentWidthPx * 0.85f).toInt()
        val defaultH = (contentHeightPx * 0.35f).toInt()
        if (zip == null) return defaultW to defaultH
        val bytes = EpubParser.readZipEntryBytes(zip, entryPath) ?: return defaultW to defaultH
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val rawW = opts.outWidth
        val rawH = opts.outHeight
        if (rawW <= 0 || rawH <= 0) return defaultW to defaultH

        val maxW = contentWidthPx
        val maxH = (contentHeightPx * 0.72f).toInt().coerceAtLeast(160)
        val scale = minOf(maxW.toFloat() / rawW, maxH.toFloat() / rawH, 2.0f)
        return (rawW * scale).toInt().coerceAtLeast(48) to (rawH * scale).toInt().coerceAtLeast(48)
    }
}
