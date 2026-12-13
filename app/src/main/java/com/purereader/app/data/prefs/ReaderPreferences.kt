package com.purereader.app.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.purereader.app.data.model.BookshelfSortMode
import com.purereader.app.data.model.BuiltinFontOption
import com.purereader.app.data.model.PageTurnMode
import com.purereader.app.data.model.ReaderConfig
import com.purereader.app.data.model.ReaderThemePreset
import com.purereader.app.data.model.TapMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ReaderPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("pure_reader_prefs", Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<ReaderConfig> = _config.asStateFlow()

    private val _isGridBookshelf = MutableStateFlow(prefs.getBoolean("bookshelf_grid", true))
    val isGridBookshelf: StateFlow<Boolean> = _isGridBookshelf.asStateFlow()

    private val _folderViewMode = MutableStateFlow(prefs.getBoolean("bookshelf_folder_view", true))
    val folderViewMode: StateFlow<Boolean> = _folderViewMode.asStateFlow()

    private val _sortMode = MutableStateFlow(
        BookshelfSortMode.entries.firstOrNull {
            it.name == prefs.getString("bookshelf_sort", BookshelfSortMode.RECENT_READ.name)
        } ?: BookshelfSortMode.RECENT_READ
    )
    val sortMode: StateFlow<BookshelfSortMode> = _sortMode.asStateFlow()

    private fun loadConfig(): ReaderConfig = ReaderConfig(
        themeId = prefs.getString("themeId", ReaderThemePreset.WARM_PARCHMENT.id)
            ?: ReaderThemePreset.WARM_PARCHMENT.id,
        customBgColor = prefs.getLong("customBgColor", 0xFFF3E9D2),
        customTextColor = prefs.getLong("customTextColor", 0xFF3B2E1E),
        useCustomColors = prefs.getBoolean("useCustomColors", false),
        fontSizeSp = prefs.getFloat("fontSizeSp", 19f),
        fontId = prefs.getString("fontId", BuiltinFontOption.SYSTEM_SERIF.id)
            ?: BuiltinFontOption.SYSTEM_SERIF.id,
        fontWeightBold = prefs.getBoolean("fontWeightBold", false),
        lineSpacingMultiplier = prefs.getFloat("lineSpacingMultiplier", 1.55f),
        paragraphSpacingDp = prefs.getFloat("paragraphSpacingDp", 12f),
        letterSpacingEm = prefs.getFloat("letterSpacingEm", 0.02f),
        marginHorizontalDp = prefs.getFloat("marginHorizontalDp", 20f),
        marginTopDp = prefs.getFloat("marginTopDp", 28f),
        marginBottomDp = prefs.getFloat("marginBottomDp", 24f),
        firstLineIndent = prefs.getBoolean("firstLineIndent", true),
        justifyText = prefs.getBoolean("justifyText", true),
        pageTurnMode = PageTurnMode.fromStorage(
            prefs.getString("pageTurnMode", PageTurnMode.COVER.name) ?: PageTurnMode.COVER.name
        ),
        tapMode = TapMode.fromStorage(
            prefs.getString("tapMode", TapMode.STANDARD.name) ?: TapMode.STANDARD.name
        ),
        volumeKeyTurnPage = prefs.getBoolean("volumeKeyTurnPage", true),
        keepScreenOn = prefs.getBoolean("keepScreenOn", true),
        fullScreenImmersive = prefs.getBoolean("fullScreenImmersive", true),
        showHeaderFooter = prefs.getBoolean("showHeaderFooter", true),
        followSystemBrightness = prefs.getBoolean("followSystemBrightness", true),
        manualBrightness = prefs.getFloat("manualBrightness", 0.5f),
        autoScrollSpeedDpPerSec = prefs.getFloat("autoScrollSpeedDpPerSec", 48f),
        ttsSpeechRate = prefs.getFloat("ttsSpeechRate", 1.0f),
        ttsPitch = prefs.getFloat("ttsPitch", 1.0f)
    )

    fun updateConfig(transform: (ReaderConfig) -> ReaderConfig) {
        val updated = transform(_config.value)
        _config.value = updated
        saveConfig(updated)
    }

    fun resetTypographyDefaults() {
        updateConfig { cur ->
            val def = ReaderConfig()
            cur.copy(
                fontSizeSp = def.fontSizeSp,
                fontId = def.fontId,
                fontWeightBold = def.fontWeightBold,
                lineSpacingMultiplier = def.lineSpacingMultiplier,
                paragraphSpacingDp = def.paragraphSpacingDp,
                letterSpacingEm = def.letterSpacingEm,
                marginHorizontalDp = def.marginHorizontalDp,
                marginTopDp = def.marginTopDp,
                marginBottomDp = def.marginBottomDp,
                firstLineIndent = def.firstLineIndent,
                justifyText = def.justifyText
            )
        }
    }

    private fun saveConfig(cfg: ReaderConfig) {
        prefs.edit().apply {
            putString("themeId", cfg.themeId)
            putLong("customBgColor", cfg.customBgColor)
            putLong("customTextColor", cfg.customTextColor)
            putBoolean("useCustomColors", cfg.useCustomColors)
            putFloat("fontSizeSp", cfg.fontSizeSp)
            putString("fontId", cfg.fontId)
            putBoolean("fontWeightBold", cfg.fontWeightBold)
            putFloat("lineSpacingMultiplier", cfg.lineSpacingMultiplier)
            putFloat("paragraphSpacingDp", cfg.paragraphSpacingDp)
            putFloat("letterSpacingEm", cfg.letterSpacingEm)
            putFloat("marginHorizontalDp", cfg.marginHorizontalDp)
            putFloat("marginTopDp", cfg.marginTopDp)
            putFloat("marginBottomDp", cfg.marginBottomDp)
            putBoolean("firstLineIndent", cfg.firstLineIndent)
            putBoolean("justifyText", cfg.justifyText)
            putString("pageTurnMode", cfg.pageTurnMode.name)
            putString("tapMode", cfg.tapMode.name)
            putBoolean("volumeKeyTurnPage", cfg.volumeKeyTurnPage)
            putBoolean("keepScreenOn", cfg.keepScreenOn)
            putBoolean("fullScreenImmersive", cfg.fullScreenImmersive)
            putBoolean("showHeaderFooter", cfg.showHeaderFooter)
            putBoolean("followSystemBrightness", cfg.followSystemBrightness)
            putFloat("manualBrightness", cfg.manualBrightness)
            putFloat("autoScrollSpeedDpPerSec", cfg.autoScrollSpeedDpPerSec)
            putFloat("ttsSpeechRate", cfg.ttsSpeechRate)
            putFloat("ttsPitch", cfg.ttsPitch)
            apply()
        }
    }

    fun setGridBookshelf(grid: Boolean) {
        _isGridBookshelf.value = grid
        prefs.edit().putBoolean("bookshelf_grid", grid).apply()
    }

    fun setFolderViewMode(enabled: Boolean) {
        _folderViewMode.value = enabled
        prefs.edit().putBoolean("bookshelf_folder_view", enabled).apply()
    }

    fun setSortMode(mode: BookshelfSortMode) {
        _sortMode.value = mode
        prefs.edit().putString("bookshelf_sort", mode.name).apply()
    }
}
