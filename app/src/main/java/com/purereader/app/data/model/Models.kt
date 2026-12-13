package com.purereader.app.data.model

import java.util.UUID

enum class BookFormat(val label: String, val extensions: List<String>) {
    TXT("TXT", listOf("txt")),
    EPUB("EPUB", listOf("epub")),
    PDF("PDF", listOf("pdf")),
    MARKDOWN("MD", listOf("md", "markdown")),
    HTML("HTML", listOf("html", "htm", "xhtml")),
    FB2("FB2", listOf("fb2"));

    companion object {
        fun fromExtension(ext: String): BookFormat? {
            val lower = ext.lowercase().trimStart('.')
            return entries.firstOrNull { lower in it.extensions }
        }

        fun fromStorage(name: String): BookFormat {
            return entries.firstOrNull { it.name == name } ?: TXT
        }
    }
}

enum class PageTurnMode(val label: String) {
    SIMULATION("仿真翻页"),
    COVER("覆盖翻页"),
    SLIDE("平移翻页"),
    NONE("无动画"),
    SCROLL("上下滚动");

    companion object {
        fun fromStorage(name: String): PageTurnMode =
            entries.firstOrNull { it.name == name } ?: COVER
    }
}

enum class TapMode(val label: String, val desc: String) {
    STANDARD("标准模式", "左1/3上一页，中1/3菜单，右1/3下一页"),
    LEFT_HAND("左手单手", "左/下大区下一页，中菜单，右上上一页"),
    FULL_NEXT("全屏下一页", "除中央菜单外点击任意处下一页");

    companion object {
        fun fromStorage(name: String): TapMode =
            entries.firstOrNull { it.name == name } ?: STANDARD
    }
}

enum class ReaderThemePreset(
    val id: String,
    val label: String,
    val bgColor: Long,
    val textColor: Long,
    val subTextColor: Long,
    val isDark: Boolean
) {
    PAPER_WHITE("paper", "纸白", 0xFFFAF9F5, 0xFF2C2A29, 0xFF7B7770, false),
    WARM_PARCHMENT("parchment", "暖羊皮", 0xFFF3E9D2, 0xFF3B2E1E, 0xFF7C6B53, false),
    EYE_GREEN("green", "护眼绿", 0xFFCCE8CF, 0xFF1F3524, 0xFF56735C, false),
    SOFT_GRAY("gray", "浅灰纸", 0xFFE8EAE6, 0xFF262A27, 0xFF6B716C, false),
    NIGHT_DARK("night", "夜色灰", 0xFF1E1F22, 0xFFC8CCD4, 0xFF7B818C, true),
    AMOLED_BLACK("amoled", "纯黑", 0xFF000000, 0xFFA6ABB2, 0xFF61666D, true);

    companion object {
        fun fromId(id: String): ReaderThemePreset? = entries.firstOrNull { it.id == id }
    }
}

enum class BuiltinFontOption(val id: String, val label: String) {
    SYSTEM_SERIF("serif", "衬线默认"),
    SYSTEM_SANS("sans", "无衬线默认"),
    SYSTEM_MONO("mono", "等宽字体"),
    SYSTEM_DEFAULT("default", "系统默认");
}

enum class BookshelfSortMode(val label: String) {
    RECENT_READ("最近阅读"),
    ADDED_TIME("最近导入"),
    TITLE("书名排序"),
    PROGRESS("阅读进度")
}

data class BookGroupEntity(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val sortOrder: Int = 0,
    val parentId: String = ""
)

data class BookEntity(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val author: String = "",
    val format: BookFormat,
    val filePath: String,
    val sourceUri: String = "",
    val fileHash: String,
    val fileSize: Long,
    val encoding: String = "UTF-8",
    val coverPath: String = "",
    val coverColor: Long = 0xFF9C7B5C,
    val groupId: String = "",
    val totalChapters: Int = 0,
    val totalChars: Long = 0,
    val currentChapterIndex: Int = 0,
    val currentCharOffset: Int = 0,
    val currentPdfPage: Int = 0,
    val totalPdfPages: Int = 0,
    val progressPercent: Float = 0f,
    val chapterRuleId: String = "",
    val lastReadAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val totalReadSeconds: Long = 0L
)

data class ChapterEntity(
    val id: Long = 0L,
    val bookId: String,
    val chapterIndex: Int,
    val title: String,
    val startOffset: Long,
    val endOffset: Long,
    val charCount: Int,
    val level: Int = 1
)

data class BookmarkEntity(
    val id: String = UUID.randomUUID().toString(),
    val bookId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val pdfPage: Int = 0,
    val snippet: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class ChapterRuleEntity(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val regexPattern: String,
    val enabled: Boolean = true,
    val isBuiltin: Boolean = false,
    val example: String = ""
)

data class CustomFontEntity(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val filePath: String,
    val addedAt: Long = System.currentTimeMillis()
)

data class DailyReadingStat(
    val dateStr: String,
    val totalSeconds: Long
)

data class SearchMatch(
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val snippet: String,
    val highlightStart: Int,
    val highlightEnd: Int
)

data class ReaderConfig(
    val themeId: String = ReaderThemePreset.WARM_PARCHMENT.id,
    val customBgColor: Long = 0xFFF3E9D2,
    val customTextColor: Long = 0xFF3B2E1E,
    val useCustomColors: Boolean = false,
    val fontSizeSp: Float = 19f,
    val fontId: String = BuiltinFontOption.SYSTEM_SERIF.id,
    val fontWeightBold: Boolean = false,
    val lineSpacingMultiplier: Float = 1.55f,
    val paragraphSpacingDp: Float = 12f,
    val letterSpacingEm: Float = 0.02f,
    val marginHorizontalDp: Float = 20f,
    val marginTopDp: Float = 28f,
    val marginBottomDp: Float = 24f,
    val firstLineIndent: Boolean = true,
    val justifyText: Boolean = true,
    val pageTurnMode: PageTurnMode = PageTurnMode.COVER,
    val tapMode: TapMode = TapMode.STANDARD,
    val volumeKeyTurnPage: Boolean = true,
    val keepScreenOn: Boolean = true,
    val fullScreenImmersive: Boolean = true,
    val showHeaderFooter: Boolean = true,
    val followSystemBrightness: Boolean = true,
    val manualBrightness: Float = 0.5f,
    val autoScrollSpeedDpPerSec: Float = 48f,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f
) {
    val activeBgColor: Long
        get() = if (useCustomColors) customBgColor
        else (ReaderThemePreset.fromId(themeId)?.bgColor ?: ReaderThemePreset.WARM_PARCHMENT.bgColor)

    val activeTextColor: Long
        get() = if (useCustomColors) customTextColor
        else (ReaderThemePreset.fromId(themeId)?.textColor ?: ReaderThemePreset.WARM_PARCHMENT.textColor)

    val activeSubTextColor: Long
        get() {
            if (!useCustomColors) {
                return ReaderThemePreset.fromId(themeId)?.subTextColor
                    ?: ReaderThemePreset.WARM_PARCHMENT.subTextColor
            }
            val r = ((activeBgColor shr 16) and 0xFF)
            val g = ((activeBgColor shr 8) and 0xFF)
            val b = (activeBgColor and 0xFF)
            val luma = 0.299 * r + 0.587 * g + 0.114 * b
            return if (luma < 128) 0xFF8A8F98 else 0xFF757068
        }

    val isDarkTheme: Boolean
        get() {
            if (!useCustomColors) {
                return ReaderThemePreset.fromId(themeId)?.isDark ?: false
            }
            val r = ((activeBgColor shr 16) and 0xFF)
            val g = ((activeBgColor shr 8) and 0xFF)
            val b = (activeBgColor and 0xFF)
            return (0.299 * r + 0.587 * g + 0.114 * b) < 128
        }
}
