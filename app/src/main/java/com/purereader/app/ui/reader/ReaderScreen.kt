package com.purereader.app.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.net.Uri
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.purereader.app.data.db.ReaderDatabase
import com.purereader.app.data.model.BookEntity
import com.purereader.app.data.model.BookFormat
import com.purereader.app.data.model.BookmarkEntity
import com.purereader.app.data.model.BuiltinFontOption
import com.purereader.app.data.model.ChapterEntity
import com.purereader.app.data.model.ChapterRuleEntity
import com.purereader.app.data.model.CustomFontEntity
import com.purereader.app.data.model.PageTurnMode
import com.purereader.app.data.model.ReaderConfig
import com.purereader.app.data.model.ReaderThemePreset
import com.purereader.app.data.model.SearchMatch
import com.purereader.app.data.model.TapMode
import com.purereader.app.data.prefs.ReaderPreferences
import com.purereader.app.engine.pagination.PaginatedChapter
import com.purereader.app.engine.pagination.TextPaginator
import com.purereader.app.engine.parser.BookContentRepository
import com.purereader.app.engine.parser.ChapterSplitter
import com.purereader.app.engine.parser.SplitPreviewResult
import com.purereader.app.engine.tts.TtsReadAloudManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ReaderHudPanel {
    NONE, TOC, TYPOGRAPHY, THEME, TTS, MORE
}

@Composable
fun ReaderScreen(
    book: BookEntity,
    db: ReaderDatabase,
    prefs: ReaderPreferences,
    repo: BookContentRepository,
    volumeTurnEvents: MutableSharedFlow<Int>,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val config by prefs.config.collectAsState()
    val isSystemDark = isSystemInDarkTheme()
    val safeBars = rememberStableSystemBarPadding()

    var currentBook by remember(book.id) { mutableStateOf(book) }
    var chapters by remember(book.id) { mutableStateOf<List<ChapterEntity>>(emptyList()) }
    var bookmarks by remember(book.id) { mutableStateOf<List<BookmarkEntity>>(emptyList()) }
    var customFonts by remember { mutableStateOf<List<CustomFontEntity>>(emptyList()) }
    var chapterRules by remember { mutableStateOf<List<ChapterRuleEntity>>(emptyList()) }

    var currentChapterIdx by remember(book.id) { mutableIntStateOf(book.currentChapterIndex.coerceAtLeast(0)) }
    var anchorCharOffset by remember(book.id) { mutableIntStateOf(book.currentCharOffset.coerceAtLeast(0)) }
    var currentPageIdx by remember(book.id) { mutableIntStateOf(0) }

    var contentW by remember { mutableIntStateOf(0) }
    var contentH by remember { mutableIntStateOf(0) }

    val paginatedCache = remember(book.id) { mutableStateMapOf<Int, PaginatedChapter>() }
    val rawChapterCache = remember(book.id) { mutableStateMapOf<Int, String>() }

    var hudVisible by remember { mutableStateOf(false) }
    var activePanel by remember { mutableStateOf(ReaderHudPanel.NONE) }
    var undoSnapshot by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    var showSearchDialog by remember { mutableStateOf(false) }
    var showResplitDialog by remember { mutableStateOf(false) }
    var showCustomColorDialog by remember { mutableStateOf(false) }

    var autoScrollActive by remember { mutableStateOf(false) }
    val scrollListState = rememberLazyListState()

    val ttsManager = remember { TtsReadAloudManager(context) }
    val ttsState by ttsManager.state.collectAsState()

    var pageViewRef by remember { mutableStateOf<ReaderPageView?>(null) }

    // 阅读时长计时
    var sessionStartMillis by remember(book.id) { mutableStateOf(System.currentTimeMillis()) }

    fun flushReadingTime() {
        val now = System.currentTimeMillis()
        val deltaSec = ((now - sessionStartMillis) / 1000L).coerceIn(0L, 3600L)
        if (deltaSec >= 3L) {
            db.addReadingSeconds(currentBook.id, deltaSec)
        }
        sessionStartMillis = now
    }

    // 初始加载书籍章节、书签、字体、规则
    LaunchedEffect(book.id) {
        withContext(Dispatchers.IO) {
            chapters = db.getChapters(book.id)
            bookmarks = db.getBookmarks(book.id)
            customFonts = db.getCustomFonts()
            chapterRules = db.getChapterRules()
            currentBook = db.getBookById(book.id) ?: book
            currentChapterIdx = currentBook.currentChapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
            anchorCharOffset = currentBook.currentCharOffset.coerceAtLeast(0)
        }
    }

    // 窗口属性拆分：A) 仅控制常亮与亮度（不随 hudVisible 变动重设 win.attributes）
    DisposableEffect(config.keepScreenOn, config.followSystemBrightness, config.manualBrightness) {
        val win = activity?.window
        if (win != null) {
            if (config.keepScreenOn) win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            val lp = win.attributes
            lp.screenBrightness = if (config.followSystemBrightness) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                config.manualBrightness.coerceIn(0.03f, 1f)
            }
            win.attributes = lp
        }
        onDispose { }
    }

    // 窗口属性拆分：B) 仅切换 Edge-to-Edge 系统栏显隐与图标深浅色（不改变视口大小）
    DisposableEffect(config.fullScreenImmersive, hudVisible, config.isDarkTheme, isSystemDark) {
        val win = activity?.window
        if (win != null) {
            val controller = WindowCompat.getInsetsController(win, win.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (config.fullScreenImmersive && !hudVisible) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
            val useDarkBackground = if (hudVisible) isSystemDark else config.isDarkTheme
            controller.isAppearanceLightStatusBars = !useDarkBackground
            controller.isAppearanceLightNavigationBars = !useDarkBackground
        }
        onDispose { }
    }

    DisposableEffect(Unit) {
        onDispose {
            flushReadingTime()
            ttsManager.release()
            activity?.window?.let { win ->
                win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val lp = win.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                win.attributes = lp
                val controller = WindowCompat.getInsetsController(win, win.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
                val isNightUi = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                controller.isAppearanceLightStatusBars = !isNightUi
                controller.isAppearanceLightNavigationBars = !isNightUi
            }
        }
    }

    // 排版配置或视口大小改变时清除分页缓存并按当前 anchorCharOffset 重新定位
    val paginationSignature = remember(
        config.fontSizeSp,
        config.fontId,
        config.fontWeightBold,
        config.lineSpacingMultiplier,
        config.paragraphSpacingDp,
        config.letterSpacingEm,
        config.marginHorizontalDp,
        config.marginTopDp,
        config.marginBottomDp,
        config.firstLineIndent,
        config.justifyText,
        config.showHeaderFooter,
        config.activeTextColor,
        contentW,
        contentH,
        chapters.size
    ) {
        "${config.fontSizeSp}_${config.fontId}_${config.fontWeightBold}_${config.lineSpacingMultiplier}_" +
            "${config.paragraphSpacingDp}_${config.letterSpacingEm}_${config.marginHorizontalDp}_" +
            "${config.marginTopDp}_${config.marginBottomDp}_${config.firstLineIndent}_" +
            "${config.justifyText}_${config.showHeaderFooter}_${config.activeTextColor}_" +
            "${contentW}x${contentH}_${chapters.size}"
    }

    var cachedSignature by remember(book.id) { mutableStateOf("") }

    // 分页加载当前及相邻章节：仅在签名真正改变时在后台算完新当前章后原子替换，切章不清空缓存
    LaunchedEffect(currentChapterIdx, paginationSignature) {
        if (chapters.isEmpty() || contentW <= 0 || contentH <= 0) return@LaunchedEffect

        suspend fun paginateChapter(idx: Int): PaginatedChapter? {
            if (idx !in chapters.indices) return null
            val ch = chapters[idx]
            val raw = rawChapterCache[idx] ?: repo.loadChapterText(currentBook, ch).also {
                rawChapterCache[idx] = it
            }
            return withContext(Dispatchers.Default) {
                TextPaginator.paginate(
                    context = context,
                    book = currentBook,
                    chapterIndex = idx,
                    chapterTitle = ch.title,
                    rawText = raw,
                    config = config,
                    customFonts = customFonts,
                    contentWidthPx = contentW,
                    contentHeightPx = contentH
                )
            }
        }

        if (cachedSignature != paginationSignature) {
            val newCur = paginateChapter(currentChapterIdx)
            paginatedCache.clear()
            if (newCur != null) {
                paginatedCache[currentChapterIdx] = newCur
                currentPageIdx = newCur.findPageForCharOffset(anchorCharOffset)
            }
            cachedSignature = paginationSignature
        } else {
            val curPaged = paginatedCache[currentChapterIdx] ?: paginateChapter(currentChapterIdx)?.also {
                paginatedCache[currentChapterIdx] = it
            }
            if (curPaged != null) {
                currentPageIdx = curPaged.findPageForCharOffset(anchorCharOffset)
            }
            val staleKeys = paginatedCache.keys.filter { abs(it - currentChapterIdx) > 3 }
            staleKeys.forEach { paginatedCache.remove(it) }
        }

        // 预加载前后章（若尚未在缓存中）
        if (currentChapterIdx - 1 in chapters.indices && paginatedCache[currentChapterIdx - 1] == null) {
            paginateChapter(currentChapterIdx - 1)?.let { paginatedCache[currentChapterIdx - 1] = it }
        }
        if (currentChapterIdx + 1 in chapters.indices && paginatedCache[currentChapterIdx + 1] == null) {
            paginateChapter(currentChapterIdx + 1)?.let { paginatedCache[currentChapterIdx + 1] = it }
        }
    }

    // 滚动模式加载当前章原文
    LaunchedEffect(currentChapterIdx, config.pageTurnMode, chapters.size) {
        if (config.pageTurnMode == PageTurnMode.SCROLL && currentChapterIdx in chapters.indices) {
            if (rawChapterCache[currentChapterIdx] == null) {
                rawChapterCache[currentChapterIdx] = repo.loadChapterText(currentBook, chapters[currentChapterIdx])
            }
            if (currentChapterIdx + 1 in chapters.indices && rawChapterCache[currentChapterIdx + 1] == null) {
                rawChapterCache[currentChapterIdx + 1] = repo.loadChapterText(currentBook, chapters[currentChapterIdx + 1])
            }
        }
    }

    fun computeGlobalProgress(chapIdx: Int, charOffInChap: Int): Float {
        if (chapters.isEmpty()) return 0f
        val total = currentBook.totalChars.coerceAtLeast(1L)
        var charsBefore = 0L
        for (i in 0 until chapIdx.coerceIn(0, chapters.size)) {
            charsBefore += chapters[i].charCount
        }
        val pos = (charsBefore + charOffInChap).coerceIn(0L, total)
        return (pos.toDouble() / total.toDouble() * 100.0).toFloat().coerceIn(0f, 100f)
    }

    fun persistProgress(chapIdx: Int, charOff: Int) {
        val pct = computeGlobalProgress(chapIdx, charOff)
        scope.launch(Dispatchers.IO) {
            db.updateBookProgress(currentBook.id, chapIdx, charOff, 0, pct)
        }
    }

    fun jumpTo(targetChapterIdx: Int, targetCharOffset: Int, recordUndo: Boolean = false) {
        if (chapters.isEmpty()) return
        val clampedChap = targetChapterIdx.coerceIn(0, chapters.lastIndex)
        if (recordUndo && (clampedChap != currentChapterIdx || targetCharOffset != anchorCharOffset)) {
            undoSnapshot = currentChapterIdx to anchorCharOffset
        }
        currentChapterIdx = clampedChap
        anchorCharOffset = targetCharOffset.coerceAtLeast(0)
        val paged = paginatedCache[clampedChap]
        if (paged != null) {
            currentPageIdx = paged.findPageForCharOffset(anchorCharOffset)
        } else {
            currentPageIdx = 0
        }
        persistProgress(currentChapterIdx, anchorCharOffset)
    }

    fun goNextPage() {
        val curPaged = paginatedCache[currentChapterIdx] ?: return
        if (currentPageIdx + 1 < curPaged.pages.size) {
            currentPageIdx++
            anchorCharOffset = curPaged.pages[currentPageIdx].startCharOffset
            persistProgress(currentChapterIdx, anchorCharOffset)
        } else if (currentChapterIdx + 1 < chapters.size) {
            currentChapterIdx++
            anchorCharOffset = 0
            currentPageIdx = 0
            persistProgress(currentChapterIdx, 0)
        }
    }

    fun goPrevPage() {
        val curPaged = paginatedCache[currentChapterIdx] ?: return
        if (currentPageIdx > 0) {
            currentPageIdx--
            anchorCharOffset = curPaged.pages[currentPageIdx].startCharOffset
            persistProgress(currentChapterIdx, anchorCharOffset)
        } else if (currentChapterIdx > 0) {
            val prevIdx = currentChapterIdx - 1
            val prevPaged = paginatedCache[prevIdx]
            currentChapterIdx = prevIdx
            if (prevPaged != null && prevPaged.pages.isNotEmpty()) {
                currentPageIdx = prevPaged.pages.lastIndex
                anchorCharOffset = prevPaged.pages[currentPageIdx].startCharOffset
            } else {
                currentPageIdx = 0
                anchorCharOffset = Int.MAX_VALUE
            }
            persistProgress(currentChapterIdx, anchorCharOffset)
        }
    }

    // 音量键翻页监听
    LaunchedEffect(config.volumeKeyTurnPage, config.pageTurnMode) {
        volumeTurnEvents.collect { dir ->
            if (!config.volumeKeyTurnPage) return@collect
            if (config.pageTurnMode == PageTurnMode.SCROLL) {
                val delta = if (dir > 0) 420f else -420f
                scrollListState.scrollBy(delta)
            } else {
                pageViewRef?.triggerAnimatedTurn(dir) ?: run {
                    if (dir > 0) goNextPage() else goPrevPage()
                }
            }
        }
    }

    // 自动滚屏协程
    LaunchedEffect(autoScrollActive, config.autoScrollSpeedDpPerSec, config.pageTurnMode) {
        if (autoScrollActive && config.pageTurnMode == PageTurnMode.SCROLL) {
            val density = context.resources.displayMetrics.density
            while (autoScrollActive) {
                val pxPerFrame = config.autoScrollSpeedDpPerSec * density / 60f
                val scrolled = scrollListState.scrollBy(pxPerFrame)
                if (scrolled <= 0.1f && currentChapterIdx + 1 < chapters.size) {
                    jumpTo(currentChapterIdx + 1, 0)
                    delay(300)
                }
                delay(16L)
            }
        }
    }

    // 构造 prev/curr/next 渲染数据（在跨多章跳转短时分页期间保留上一有效页，避免空白闪现）
    val curChap = chapters.getOrNull(currentChapterIdx)
    val curPaged = paginatedCache[currentChapterIdx]
    val curPageObj = curPaged?.pages?.getOrNull(currentPageIdx)
    var lastValidRenderData by remember(book.id) { mutableStateOf<ReaderPageView.PageRenderData?>(null) }

    val currentRenderData = remember(curChap, curPaged, curPageObj, currentPageIdx, chapters.size, lastValidRenderData) {
        if (curPageObj != null) {
            val totalPages = curPaged.pages.size.coerceAtLeast(1)
            val pct = computeGlobalProgress(currentChapterIdx, curPageObj.startCharOffset)
            val fresh = ReaderPageView.PageRenderData(
                page = curPageObj,
                headerTitle = if (currentChapterIdx == 0) currentBook.title else (curChap?.title ?: currentBook.title),
                pageInChapterText = "第 ${currentPageIdx + 1}/$totalPages 页",
                globalProgressText = String.format(Locale.US, "%.1f%%", pct),
                emptyHint = ""
            )
            lastValidRenderData = fresh
            fresh
        } else {
            lastValidRenderData ?: ReaderPageView.PageRenderData(
                page = null,
                headerTitle = if (currentChapterIdx == 0) currentBook.title else (curChap?.title ?: currentBook.title),
                pageInChapterText = "第 1/1 页",
                globalProgressText = String.format(Locale.US, "%.1f%%", computeGlobalProgress(currentChapterIdx, anchorCharOffset)),
                emptyHint = if (chapters.isEmpty()) "正在解析章节…" else "正在排版…"
            )
        }
    }

    val prevRenderData = remember(currentChapterIdx, currentPageIdx, curPaged, paginatedCache[currentChapterIdx - 1]) {
        when {
            curPaged != null && currentPageIdx > 0 -> {
                val p = curPaged.pages[currentPageIdx - 1]
                val pct = computeGlobalProgress(currentChapterIdx, p.startCharOffset)
                ReaderPageView.PageRenderData(
                    page = p,
                    headerTitle = if (currentChapterIdx == 0) currentBook.title else (curChap?.title ?: currentBook.title),
                    pageInChapterText = "第 $currentPageIdx/${curPaged.pages.size} 页",
                    globalProgressText = String.format(Locale.US, "%.1f%%", pct)
                )
            }
            currentChapterIdx > 0 -> {
                val prevChap = chapters.getOrNull(currentChapterIdx - 1)
                val prevPaged = paginatedCache[currentChapterIdx - 1]
                val lastPage = prevPaged?.pages?.lastOrNull()
                if (lastPage != null && prevChap != null) {
                    val pct = computeGlobalProgress(currentChapterIdx - 1, lastPage.startCharOffset)
                    ReaderPageView.PageRenderData(
                        page = lastPage,
                        headerTitle = if (currentChapterIdx - 1 == 0) currentBook.title else prevChap.title,
                        pageInChapterText = "第 ${prevPaged.pages.size}/${prevPaged.pages.size} 页",
                        globalProgressText = String.format(Locale.US, "%.1f%%", pct)
                    )
                } else null
            }
            else -> null
        }
    }

    val nextRenderData = remember(currentChapterIdx, currentPageIdx, curPaged, paginatedCache[currentChapterIdx + 1]) {
        when {
            curPaged != null && currentPageIdx + 1 < curPaged.pages.size -> {
                val p = curPaged.pages[currentPageIdx + 1]
                val pct = computeGlobalProgress(currentChapterIdx, p.startCharOffset)
                ReaderPageView.PageRenderData(
                    page = p,
                    headerTitle = if (currentChapterIdx == 0) currentBook.title else (curChap?.title ?: currentBook.title),
                    pageInChapterText = "第 ${currentPageIdx + 2}/${curPaged.pages.size} 页",
                    globalProgressText = String.format(Locale.US, "%.1f%%", pct)
                )
            }
            currentChapterIdx + 1 < chapters.size -> {
                val nextChap = chapters.getOrNull(currentChapterIdx + 1)
                val nextPaged = paginatedCache[currentChapterIdx + 1]
                val firstPage = nextPaged?.pages?.firstOrNull()
                if (firstPage != null && nextChap != null) {
                    val pct = computeGlobalProgress(currentChapterIdx + 1, firstPage.startCharOffset)
                    ReaderPageView.PageRenderData(
                        page = firstPage,
                        headerTitle = nextChap.title,
                        pageInChapterText = "第 1/${nextPaged.pages.size} 页",
                        globalProgressText = String.format(Locale.US, "%.1f%%", pct)
                    )
                } else null
            }
            else -> null
        }
    }

    val currentPageHasBookmark = remember(bookmarks, currentChapterIdx, curPageObj) {
        val start = curPageObj?.startCharOffset ?: anchorCharOffset
        val end = curPageObj?.endCharOffset ?: (anchorCharOffset + 50)
        bookmarks.any { it.chapterIndex == currentChapterIdx && it.charOffset in start..end }
    }

    fun toggleBookmark() {
        val start = curPageObj?.startCharOffset ?: anchorCharOffset
        val end = curPageObj?.endCharOffset ?: (anchorCharOffset + 50)
        val existing = bookmarks.firstOrNull { it.chapterIndex == currentChapterIdx && it.charOffset in start..end }
        if (existing != null) {
            scope.launch(Dispatchers.IO) {
                db.deleteBookmark(existing.id)
                bookmarks = db.getBookmarks(currentBook.id)
            }
        } else {
            val snippet = (curPageObj?.plainText ?: rawChapterCache[currentChapterIdx]?.drop(anchorCharOffset) ?: "")
                .replace('\n', ' ')
                .trim()
                .take(48)
                .ifBlank { curChap?.title ?: "书签" }
            val bm = BookmarkEntity(
                bookId = currentBook.id,
                chapterIndex = currentChapterIdx,
                chapterTitle = curChap?.title ?: "第 ${currentChapterIdx + 1} 章",
                charOffset = start,
                snippet = snippet
            )
            scope.launch(Dispatchers.IO) {
                db.insertBookmark(bm)
                bookmarks = db.getBookmarks(currentBook.id)
            }
        }
    }

    fun startOrToggleTts() {
        if (ttsState.isPlaying) {
            ttsManager.pause()
            return
        }
        scope.launch {
            val ch = chapters.getOrNull(currentChapterIdx) ?: return@launch
            val raw = rawChapterCache[currentChapterIdx] ?: repo.loadChapterText(currentBook, ch).also {
                rawChapterCache[currentChapterIdx] = it
            }
            ttsManager.startChapter(
                chapterIndex = currentChapterIdx,
                rawText = raw,
                startCharOffset = anchorCharOffset,
                rate = config.ttsSpeechRate,
                pitchValue = config.ttsPitch,
                onSentenceChanged = { sChar, _ ->
                    val paged = paginatedCache[currentChapterIdx]
                    if (paged != null) {
                        val targetPage = paged.findPageForCharOffset(sChar)
                        if (targetPage != currentPageIdx) {
                            currentPageIdx = targetPage
                            anchorCharOffset = paged.pages[targetPage].startCharOffset
                            persistProgress(currentChapterIdx, anchorCharOffset)
                        }
                    }
                },
                onFinishedChapter = {
                    if (currentChapterIdx + 1 < chapters.size) {
                        val nextIdx = currentChapterIdx + 1
                        jumpTo(nextIdx, 0)
                        scope.launch {
                            val nextCh = chapters[nextIdx]
                            val nextRaw = rawChapterCache[nextIdx] ?: repo.loadChapterText(currentBook, nextCh)
                            rawChapterCache[nextIdx] = nextRaw
                            ttsManager.startChapter(
                                chapterIndex = nextIdx,
                                rawText = nextRaw,
                                startCharOffset = 0,
                                rate = config.ttsSpeechRate,
                                pitchValue = config.ttsPitch,
                                onSentenceChanged = { sc, _ ->
                                    paginatedCache[nextIdx]?.let { pg ->
                                        val tp = pg.findPageForCharOffset(sc)
                                        if (tp != currentPageIdx) {
                                            currentPageIdx = tp
                                            anchorCharOffset = pg.pages[tp].startCharOffset
                                        }
                                    }
                                },
                                onFinishedChapter = {
                                    ttsManager.stop()
                                }
                            )
                        }
                    } else {
                        ttsManager.stop()
                    }
                }
            )
        }
    }

    BackHandler {
        when {
            activePanel != ReaderHudPanel.NONE -> activePanel = ReaderHudPanel.NONE
            hudVisible -> hudVisible = false
            else -> {
                flushReadingTime()
                persistProgress(currentChapterIdx, anchorCharOffset)
                onExit()
            }
        }
    }

    val bgColorCompose = Color(config.activeBgColor)
    val textColorCompose = Color(config.activeTextColor)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColorCompose)
    ) {
        if (config.pageTurnMode == PageTurnMode.SCROLL) {
            // 上下滚动模式
            val rawText = rawChapterCache[currentChapterIdx] ?: ""
            val lines = remember(rawText) { rawText.split('\n') }
            val fontFamily = remember(config.fontId) {
                when (config.fontId) {
                    BuiltinFontOption.SYSTEM_SERIF.id -> FontFamily.Serif
                    BuiltinFontOption.SYSTEM_SANS.id -> FontFamily.SansSerif
                    BuiltinFontOption.SYSTEM_MONO.id -> FontFamily.Monospace
                    else -> FontFamily.Default
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (activePanel != ReaderHudPanel.NONE) activePanel = ReaderHudPanel.NONE
                        else hudVisible = !hudVisible
                    }
            ) {
                if (config.showHeaderFooter) {
                    Text(
                        text = curChap?.title ?: currentBook.title,
                        color = Color(config.activeSubTextColor),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = safeBars.top)
                            .padding(horizontal = config.marginHorizontalDp.dp, vertical = 6.dp)
                    )
                }

                LazyColumn(
                    state = scrollListState,
                    contentPadding = PaddingValues(
                        start = config.marginHorizontalDp.dp,
                        end = config.marginHorizontalDp.dp,
                        top = 10.dp,
                        bottom = 48.dp + safeBars.bottom
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    itemsIndexed(lines) { idx, line ->
                        val trimmed = line.trim()
                        if (trimmed.isEmpty()) return@itemsIndexed
                        if (trimmed.startsWith("[[IMG:") && trimmed.endsWith("]]")) {
                            val entry = trimmed.removePrefix("[[IMG:").removeSuffix("]]")
                            val bmp = remember(entry) { repo.loadEpubImageSync(currentBook, entry) }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 420.dp)
                                        .padding(vertical = 8.dp)
                                )
                            }
                        } else {
                            val isTitle = idx <= 1 && trimmed == curChap?.title?.trim()
                            val display = if (!isTitle && config.firstLineIndent) "\u3000\u3000$trimmed" else trimmed
                            Text(
                                text = display,
                                color = textColorCompose,
                                fontSize = if (isTitle) (config.fontSizeSp * 1.24f).sp else config.fontSizeSp.sp,
                                fontWeight = if (isTitle || config.fontWeightBold) FontWeight.Bold else FontWeight.Normal,
                                fontFamily = fontFamily,
                                lineHeight = (config.fontSizeSp * config.lineSpacingMultiplier).sp,
                                letterSpacing = config.letterSpacingEm.sp,
                                textAlign = if (!isTitle && config.justifyText) TextAlign.Justify else TextAlign.Start,
                                modifier = Modifier.padding(bottom = config.paragraphSpacingDp.dp)
                            )
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            OutlinedButton(
                                enabled = currentChapterIdx > 0,
                                onClick = { jumpTo(currentChapterIdx - 1, 0) }
                            ) { Text("上一章") }
                            Button(
                                enabled = currentChapterIdx + 1 < chapters.size,
                                onClick = { jumpTo(currentChapterIdx + 1, 0) }
                            ) { Text("下一章") }
                        }
                    }
                }
            }
        } else {
            // 翻页渲染视图（仿真 / 覆盖 / 平移 / 无动画）
            AndroidView(
                factory = { ctx ->
                    ReaderPageView(ctx).apply {
                        pageViewRef = this
                        onRequestPrevPage = { goPrevPage() }
                        onRequestNextPage = { goNextPage() }
                        onToggleHud = {
                            if (activePanel != ReaderHudPanel.NONE) {
                                activePanel = ReaderHudPanel.NONE
                            } else {
                                hudVisible = !hudVisible
                            }
                        }
                        onViewportChanged = { cw, ch ->
                            contentW = cw
                            contentH = ch
                        }
                        imageProvider = { path -> repo.loadEpubImageSync(currentBook, path) }
                    }
                },
                update = { view ->
                    pageViewRef = view
                    val ttsStart = if (ttsState.isPlaying && ttsState.currentChapterIndex == currentChapterIdx) {
                        ttsState.highlightStartChar
                    } else -1
                    val ttsEnd = if (ttsState.isPlaying && ttsState.currentChapterIndex == currentChapterIdx) {
                        ttsState.highlightEndChar
                    } else -1
                    view.updateState(
                        config = config,
                        prev = prevRenderData,
                        current = currentRenderData,
                        next = nextRenderData,
                        ttsStart = ttsStart,
                        ttsEnd = ttsEnd
                    )
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 自动滚屏控制浮条
        if (autoScrollActive && config.pageTurnMode == PageTurnMode.SCROLL) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = safeBars.bottom)
                    .padding(bottom = 20.dp, start = 20.dp, end = 20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("自动滚屏", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Slider(
                        value = config.autoScrollSpeedDpPerSec,
                        onValueChange = { spd -> prefs.updateConfig { it.copy(autoScrollSpeedDpPerSec = spd) } },
                        valueRange = 16f..140f,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    )
                    IconButton(onClick = { autoScrollActive = false }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "停止滚屏")
                    }
                }
            }
        }

        // 沉浸式 HUD 菜单遮罩
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 顶部栏
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = safeBars.top)
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            flushReadingTime()
                            persistProgress(currentChapterIdx, anchorCharOffset)
                            onExit()
                        }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回书架")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentBook.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = curChap?.title ?: "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (currentBook.format == BookFormat.TXT) {
                            IconButton(onClick = { showResplitDialog = true }) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = "重新分章")
                            }
                        }
                        IconButton(onClick = { showSearchDialog = true }) {
                            Icon(Icons.Outlined.Search, contentDescription = "全书搜索")
                        }
                        IconButton(onClick = { toggleBookmark() }) {
                            Icon(
                                if (currentPageHasBookmark) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "书签",
                                tint = if (currentPageHasBookmark) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // 底部主控面板 + 子抽屉
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = safeBars.bottom)
                    ) {
                        // 子面板内容区
                        when (activePanel) {
                            ReaderHudPanel.TOC -> TocBookmarkPanel(
                                chapters = chapters,
                                bookmarks = bookmarks,
                                currentChapterIdx = currentChapterIdx,
                                onSelectChapter = { idx ->
                                    jumpTo(idx, 0, recordUndo = true)
                                    activePanel = ReaderHudPanel.NONE
                                    hudVisible = false
                                },
                                onSelectBookmark = { bm ->
                                    jumpTo(bm.chapterIndex, bm.charOffset, recordUndo = true)
                                    activePanel = ReaderHudPanel.NONE
                                    hudVisible = false
                                },
                                onDeleteBookmark = { bm ->
                                    scope.launch(Dispatchers.IO) {
                                        db.deleteBookmark(bm.id)
                                        bookmarks = db.getBookmarks(currentBook.id)
                                    }
                                }
                            )
                            ReaderHudPanel.TYPOGRAPHY -> TypographyPanel(
                                config = config,
                                customFonts = customFonts,
                                onUpdateConfig = { prefs.updateConfig(it) },
                                onReset = { prefs.resetTypographyDefaults() },
                                onImportFont = { uri ->
                                    scope.launch(Dispatchers.IO) {
                                        val imported = importFontFromUri(context, db, uri)
                                        customFonts = db.getCustomFonts()
                                        if (imported != null) {
                                            prefs.updateConfig { it.copy(fontId = imported.id) }
                                        }
                                    }
                                }
                            )
                            ReaderHudPanel.THEME -> ThemeColorPanel(
                                config = config,
                                onUpdateConfig = { prefs.updateConfig(it) },
                                onOpenCustomColor = { showCustomColorDialog = true }
                            )
                            ReaderHudPanel.TTS -> TtsPanel(
                                ttsState = ttsState,
                                config = config,
                                onTogglePlay = { startOrToggleTts() },
                                onStop = { ttsManager.stop() },
                                onRateChange = { r ->
                                    prefs.updateConfig { it.copy(ttsSpeechRate = r) }
                                    ttsManager.updateRateAndPitch(r, config.ttsPitch)
                                },
                                onPitchChange = { p ->
                                    prefs.updateConfig { it.copy(ttsPitch = p) }
                                    ttsManager.updateRateAndPitch(config.ttsSpeechRate, p)
                                },
                                onSleepMinutes = { m -> ttsManager.setSleepTimerMinutes(m) },
                                onStopAfterChapter = { ttsManager.setStopAfterChapter(true) }
                            )
                            ReaderHudPanel.MORE -> MoreSettingsPanel(
                                config = config,
                                autoScrollActive = autoScrollActive,
                                onUpdateConfig = { prefs.updateConfig(it) },
                                onToggleAutoScroll = {
                                    if (config.pageTurnMode != PageTurnMode.SCROLL) {
                                        prefs.updateConfig { it.copy(pageTurnMode = PageTurnMode.SCROLL) }
                                    }
                                    autoScrollActive = !autoScrollActive
                                    if (autoScrollActive) {
                                        activePanel = ReaderHudPanel.NONE
                                        hudVisible = false
                                    }
                                }
                            )
                            ReaderHudPanel.NONE -> Unit
                        }

                        if (activePanel != ReaderHudPanel.NONE) {
                            HorizontalDivider()
                        }

                        // 进度控制区（章节/全书双模式滑动条 + 气泡预览 + 撤销跳转）
                        ProgressControlBar(
                            chapters = chapters,
                            currentChapterIdx = currentChapterIdx,
                            currentPageIdx = currentPageIdx,
                            totalPagesInChapter = curPaged?.pages?.size ?: 1,
                            globalProgressPct = computeGlobalProgress(currentChapterIdx, curPageObj?.startCharOffset ?: anchorCharOffset),
                            undoSnapshot = undoSnapshot,
                            onUndo = {
                                undoSnapshot?.let { (cIdx, cOff) ->
                                    undoSnapshot = null
                                    jumpTo(cIdx, cOff, recordUndo = false)
                                }
                            },
                            onPrevChapter = { jumpTo(currentChapterIdx - 1, 0, recordUndo = true) },
                            onNextChapter = { jumpTo(currentChapterIdx + 1, 0, recordUndo = true) },
                            onSeekChapter = { idx -> jumpTo(idx, 0, recordUndo = true) },
                            onSeekPageInChapter = { pIdx ->
                                val targetP = curPaged?.pages?.getOrNull(pIdx)
                                if (targetP != null) {
                                    undoSnapshot = currentChapterIdx to anchorCharOffset
                                    currentPageIdx = pIdx
                                    anchorCharOffset = targetP.startCharOffset
                                    persistProgress(currentChapterIdx, anchorCharOffset)
                                }
                            }
                        )

                        // 底部 5 大功能图标栏
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            HudTabIcon(
                                icon = Icons.Outlined.FormatListBulleted,
                                label = "目录",
                                selected = activePanel == ReaderHudPanel.TOC,
                                onClick = {
                                    activePanel = if (activePanel == ReaderHudPanel.TOC) ReaderHudPanel.NONE else ReaderHudPanel.TOC
                                }
                            )
                            HudTabIcon(
                                icon = Icons.Outlined.FormatSize,
                                label = "排版",
                                selected = activePanel == ReaderHudPanel.TYPOGRAPHY,
                                onClick = {
                                    activePanel = if (activePanel == ReaderHudPanel.TYPOGRAPHY) ReaderHudPanel.NONE else ReaderHudPanel.TYPOGRAPHY
                                }
                            )
                            HudTabIcon(
                                icon = Icons.Outlined.ColorLens,
                                label = "主题",
                                selected = activePanel == ReaderHudPanel.THEME,
                                onClick = {
                                    activePanel = if (activePanel == ReaderHudPanel.THEME) ReaderHudPanel.NONE else ReaderHudPanel.THEME
                                }
                            )
                            HudTabIcon(
                                icon = Icons.Outlined.Headphones,
                                label = if (ttsState.isPlaying) "朗读中" else "听书",
                                selected = activePanel == ReaderHudPanel.TTS || ttsState.isPlaying,
                                onClick = {
                                    activePanel = if (activePanel == ReaderHudPanel.TTS) ReaderHudPanel.NONE else ReaderHudPanel.TTS
                                }
                            )
                            HudTabIcon(
                                icon = Icons.Outlined.Settings,
                                label = "更多",
                                selected = activePanel == ReaderHudPanel.MORE,
                                onClick = {
                                    activePanel = if (activePanel == ReaderHudPanel.MORE) ReaderHudPanel.NONE else ReaderHudPanel.MORE
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSearchDialog) {
        BookSearchDialog(
            book = currentBook,
            chapters = chapters,
            repo = repo,
            onDismiss = { showSearchDialog = false },
            onNavigateMatch = { match ->
                showSearchDialog = false
                hudVisible = false
                activePanel = ReaderHudPanel.NONE
                jumpTo(match.chapterIndex, match.charOffset, recordUndo = true)
            }
        )
    }

    if (showResplitDialog) {
        ResplitChaptersDialog(
            book = currentBook,
            rules = chapterRules,
            repo = repo,
            onDismiss = { showResplitDialog = false },
            onApplyResplit = { ruleId ->
                scope.launch {
                    val res = repo.resplitTxtBook(currentBook, ruleId)
                    chapters = res.chapters
                    currentBook = withContext(Dispatchers.IO) { db.getBookById(currentBook.id) } ?: currentBook
                    paginatedCache.clear()
                    rawChapterCache.clear()
                    currentChapterIdx = 0
                    anchorCharOffset = 0
                    currentPageIdx = 0
                    showResplitDialog = false
                }
            }
        )
    }

    if (showCustomColorDialog) {
        CustomColorPickerDialog(
            initialBg = config.customBgColor,
            initialText = config.customTextColor,
            onDismiss = { showCustomColorDialog = false },
            onApply = { bg, txt ->
                prefs.updateConfig {
                    it.copy(
                        useCustomColors = true,
                        customBgColor = bg,
                        customTextColor = txt
                    )
                }
                showCustomColorDialog = false
            }
        )
    }
}

@Composable
private fun ProgressControlBar(
    chapters: List<ChapterEntity>,
    currentChapterIdx: Int,
    currentPageIdx: Int,
    totalPagesInChapter: Int,
    globalProgressPct: Float,
    undoSnapshot: Pair<Int, Int>?,
    onUndo: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSeekChapter: (Int) -> Unit,
    onSeekPageInChapter: (Int) -> Unit
) {
    var byChapterMode by remember { mutableStateOf(false) } // false=全书进度(章节级), true=本章页码
    var isDragging by remember { mutableStateOf(false) }
    var dragRatio by remember { mutableFloatStateOf(0f) }

    val totalChaps = chapters.size.coerceAtLeast(1)
    val baseRatio = if (byChapterMode) {
        if (totalPagesInChapter <= 1) 0f else currentPageIdx.toFloat() / (totalPagesInChapter - 1)
    } else {
        if (totalChaps <= 1) 0f else currentChapterIdx.toFloat() / (totalChaps - 1)
    }
    val displayRatio = if (isDragging) dragRatio else baseRatio

    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        // 拖动时上方实时气泡预览
        if (isDragging) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 6.dp)
            ) {
                val previewText = if (byChapterMode) {
                    val targetPage = (dragRatio * (totalPagesInChapter - 1)).roundToInt()
                        .coerceIn(0, (totalPagesInChapter - 1).coerceAtLeast(0))
                    "本章进度 · 第 ${targetPage + 1} / $totalPagesInChapter 页"
                } else {
                    val targetChap = (dragRatio * (totalChaps - 1)).roundToInt()
                        .coerceIn(0, totalChaps - 1)
                    val title = chapters.getOrNull(targetChap)?.title ?: "第 ${targetChap + 1} 章"
                    val pct = if (totalChaps <= 1) 0f else targetChap.toFloat() / (totalChaps - 1) * 100f
                    String.format(Locale.US, "%s  (%.1f%%)", title, pct)
                }
                Text(
                    text = previewText,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = !byChapterMode,
                    onClick = { byChapterMode = false },
                    label = { Text("全书 ${String.format(Locale.US, "%.1f%%", globalProgressPct)}", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = byChapterMode,
                    onClick = { byChapterMode = true },
                    label = { Text("本章 ${currentPageIdx + 1}/$totalPagesInChapter", fontSize = 11.sp) }
                )
            }
            if (undoSnapshot != null) {
                TextButton(
                    onClick = onUndo,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Icon(Icons.Outlined.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("撤销跳转", fontSize = 12.sp)
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            TextButton(
                enabled = currentChapterIdx > 0,
                onClick = onPrevChapter,
                contentPadding = PaddingValues(horizontal = 6.dp)
            ) { Text("上一章", fontSize = 13.sp) }

            Slider(
                value = displayRatio.coerceIn(0f, 1f),
                onValueChange = { v ->
                    isDragging = true
                    dragRatio = v
                },
                onValueChangeFinished = {
                    if (byChapterMode) {
                        val targetPage = (dragRatio * (totalPagesInChapter - 1)).roundToInt()
                            .coerceIn(0, (totalPagesInChapter - 1).coerceAtLeast(0))
                        onSeekPageInChapter(targetPage)
                    } else {
                        val targetChap = (dragRatio * (totalChaps - 1)).roundToInt()
                            .coerceIn(0, totalChaps - 1)
                        onSeekChapter(targetChap)
                    }
                    isDragging = false
                },
                modifier = Modifier.weight(1f)
            )

            TextButton(
                enabled = currentChapterIdx + 1 < totalChaps,
                onClick = onNextChapter,
                contentPadding = PaddingValues(horizontal = 6.dp)
            ) { Text("下一章", fontSize = 13.sp) }
        }
    }
}

@Composable
private fun HudTabIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, color = tint)
    }
}

@Composable
private fun TocBookmarkPanel(
    chapters: List<ChapterEntity>,
    bookmarks: List<BookmarkEntity>,
    currentChapterIdx: Int,
    onSelectChapter: (Int) -> Unit,
    onSelectBookmark: (BookmarkEntity) -> Unit,
    onDeleteBookmark: (BookmarkEntity) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var reverseOrder by remember { mutableStateOf(false) }
    var filterQuery by remember { mutableStateOf("") }
    val tocState = rememberLazyListState()

    LaunchedEffect(tab, chapters.size, reverseOrder) {
        if (tab == 0 && !reverseOrder && filterQuery.isBlank() && currentChapterIdx in chapters.indices) {
            tocState.scrollToItem((currentChapterIdx - 2).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
    ) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("目录 (${chapters.size})") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("书签 (${bookmarks.size})") })
        }

        if (tab == 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text("筛选章节名称…", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { reverseOrder = !reverseOrder }) {
                    Text(if (reverseOrder) "正序" else "倒序")
                }
            }
            val displayList = remember(chapters, filterQuery, reverseOrder) {
                val base = if (filterQuery.isBlank()) chapters else {
                    val q = filterQuery.trim().lowercase()
                    chapters.filter { it.title.lowercase().contains(q) }
                }
                if (reverseOrder) base.reversed() else base
            }
            LazyColumn(state = tocState, modifier = Modifier.fillMaxSize()) {
                items(displayList, key = { it.chapterIndex }) { ch ->
                    val isCurr = ch.chapterIndex == currentChapterIdx
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectChapter(ch.chapterIndex) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = ch.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurr) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurr) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (isCurr) {
                            Text("当前", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp)
                }
            }
        } else {
            if (bookmarks.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无书签，点击右上角书签图标即可添加", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(bookmarks, key = { it.id }) { bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectBookmark(bm) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bm.chapterTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = bm.snippet,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = fmt.format(Date(bm.createdAt)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteBookmark(bm) }) {
                                Icon(Icons.Outlined.Close, contentDescription = "删除书签", modifier = Modifier.size(18.dp))
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TypographyPanel(
    config: ReaderConfig,
    customFonts: List<CustomFontEntity>,
    onUpdateConfig: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onReset: () -> Unit,
    onImportFont: (Uri) -> Unit
) {
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportFont(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 字号
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("字号", modifier = Modifier.width(58.dp), fontSize = 13.sp)
            OutlinedButton(
                onClick = { onUpdateConfig { it.copy(fontSizeSp = (it.fontSizeSp - 1f).coerceAtLeast(12f)) } },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
            ) { Text("A-") }
            Text(
                "${config.fontSizeSp.toInt()} sp",
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = 13.sp
            )
            OutlinedButton(
                onClick = { onUpdateConfig { it.copy(fontSizeSp = (it.fontSizeSp + 1f).coerceAtMost(36f)) } },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
            ) { Text("A+") }
        }

        // 字体选择 + 自定义 TTF/OTF 导入
        Text("字体样式", fontSize = 13.sp)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BuiltinFontOption.entries.forEach { opt ->
                FilterChip(
                    selected = config.fontId == opt.id,
                    onClick = { onUpdateConfig { it.copy(fontId = opt.id) } },
                    label = { Text(opt.label, fontSize = 12.sp) }
                )
            }
            customFonts.forEach { cf ->
                FilterChip(
                    selected = config.fontId == cf.id,
                    onClick = { onUpdateConfig { it.copy(fontId = cf.id) } },
                    label = { Text(cf.name, fontSize = 12.sp) }
                )
            }
            OutlinedButton(
                onClick = { fontPicker.launch(arrayOf("font/*", "application/x-font-ttf", "application/octet-stream", "*/*")) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
            ) {
                Text("+ 导入TTF/OTF", fontSize = 12.sp)
            }
        }

        // 行距 / 段距 / 字距 / 页边距
        SliderRow(
            label = "行间距",
            valueText = String.format(Locale.US, "%.2fx", config.lineSpacingMultiplier),
            value = config.lineSpacingMultiplier,
            range = 1.1f..2.6f,
            onChange = { v -> onUpdateConfig { it.copy(lineSpacingMultiplier = v) } }
        )
        SliderRow(
            label = "段间距",
            valueText = "${config.paragraphSpacingDp.toInt()}dp",
            value = config.paragraphSpacingDp,
            range = 0f..32f,
            onChange = { v -> onUpdateConfig { it.copy(paragraphSpacingDp = v) } }
        )
        SliderRow(
            label = "字间距",
            valueText = String.format(Locale.US, "%.2f", config.letterSpacingEm),
            value = config.letterSpacingEm,
            range = -0.02f..0.25f,
            onChange = { v -> onUpdateConfig { it.copy(letterSpacingEm = v) } }
        )
        SliderRow(
            label = "左右边距",
            valueText = "${config.marginHorizontalDp.toInt()}dp",
            value = config.marginHorizontalDp,
            range = 8f..48f,
            onChange = { v -> onUpdateConfig { it.copy(marginHorizontalDp = v) } }
        )
        SliderRow(
            label = "上下边距",
            valueText = "${config.marginTopDp.toInt()}dp",
            value = config.marginTopDp,
            range = 10f..56f,
            onChange = { v -> onUpdateConfig { it.copy(marginTopDp = v, marginBottomDp = (v * 0.85f).coerceAtLeast(10f)) } }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("首行缩进", fontSize = 13.sp)
                Spacer(Modifier.width(6.dp))
                Switch(
                    checked = config.firstLineIndent,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(firstLineIndent = c) } }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("两端对齐", fontSize = 13.sp)
                Spacer(Modifier.width(6.dp))
                Switch(
                    checked = config.justifyText,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(justifyText = c) } }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("字体加粗", fontSize = 13.sp)
                Spacer(Modifier.width(6.dp))
                Switch(
                    checked = config.fontWeightBold,
                    onCheckedChange = { c -> onUpdateConfig { it.copy(fontWeightBold = c) } }
                )
            }
            TextButton(onClick = onReset) {
                Text("恢复默认排版")
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(62.dp), fontSize = 13.sp)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f)
        )
        Text(
            valueText,
            modifier = Modifier.width(54.dp),
            textAlign = TextAlign.End,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun ThemeColorPanel(
    config: ReaderConfig,
    onUpdateConfig: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onOpenCustomColor: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("屏幕亮度", fontSize = 13.sp, modifier = Modifier.width(64.dp))
            Slider(
                value = config.manualBrightness,
                enabled = !config.followSystemBrightness,
                onValueChange = { b -> onUpdateConfig { it.copy(manualBrightness = b) } },
                valueRange = 0.05f..1f,
                modifier = Modifier.weight(1f)
            )
            Text("跟随系统", fontSize = 12.sp)
            Spacer(Modifier.width(4.dp))
            Switch(
                checked = config.followSystemBrightness,
                onCheckedChange = { f -> onUpdateConfig { it.copy(followSystemBrightness = f) } }
            )
        }

        Text("页面背景与文字配色", fontSize = 13.sp)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ReaderThemePreset.entries.forEach { preset ->
                val active = !config.useCustomColors && config.themeId == preset.id
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(preset.bgColor))
                            .border(
                                width = if (active) 2.5.dp else 1.dp,
                                color = if (active) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.4f),
                                shape = CircleShape
                            )
                            .clickable {
                                onUpdateConfig {
                                    it.copy(themeId = preset.id, useCustomColors = false)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("文", color = Color(preset.textColor), fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        preset.label,
                        fontSize = 11.sp,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (config.useCustomColors) Color(config.customBgColor)
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .border(
                            width = if (config.useCustomColors) 2.5.dp else 1.dp,
                            color = if (config.useCustomColors) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.5f),
                            shape = CircleShape
                        )
                        .clickable(onClick = onOpenCustomColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "调色",
                        fontSize = 11.sp,
                        color = if (config.useCustomColors) Color(config.customTextColor)
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text("自定义", fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun TtsPanel(
    ttsState: com.purereader.app.engine.tts.TtsState,
    config: ReaderConfig,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    onRateChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onSleepMinutes: (Int) -> Unit,
    onStopAfterChapter: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ttsState.errorMsg?.let { err ->
            Text(err, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onTogglePlay) {
                    Icon(
                        if (ttsState.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (ttsState.isPlaying) "暂停朗读" else "开始听书")
                }
                if (ttsState.isPlaying) {
                    OutlinedButton(onClick = onStop) {
                        Icon(Icons.Outlined.Stop, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("停止")
                    }
                }
            }
            Text(
                when {
                    ttsState.stopAfterCurrentChapter -> "本章读完停"
                    ttsState.sleepRemainingMinutes > 0 -> "定时 ${ttsState.sleepRemainingMinutes} 分"
                    else -> "持续连播"
                },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }

        SliderRow(
            label = "语速",
            valueText = String.format(Locale.US, "%.1fx", config.ttsSpeechRate),
            value = config.ttsSpeechRate,
            range = 0.6f..2.2f,
            onChange = onRateChange
        )
        SliderRow(
            label = "音调",
            valueText = String.format(Locale.US, "%.1f", config.ttsPitch),
            value = config.ttsPitch,
            range = 0.7f..1.5f,
            onChange = onPitchChange
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(0 to "不定时", 15 to "15分钟", 30 to "30分钟", 60 to "60分钟").forEach { (m, label) ->
                FilterChip(
                    selected = !ttsState.stopAfterCurrentChapter && ttsState.sleepRemainingMinutes == m,
                    onClick = { onSleepMinutes(m) },
                    label = { Text(label, fontSize = 12.sp) }
                )
            }
            FilterChip(
                selected = ttsState.stopAfterCurrentChapter,
                onClick = onStopAfterChapter,
                label = { Text("读完本章", fontSize = 12.sp) }
            )
        }
    }
}

@Composable
private fun MoreSettingsPanel(
    config: ReaderConfig,
    autoScrollActive: Boolean,
    onUpdateConfig: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onToggleAutoScroll: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 320.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("翻页动画模式", fontSize = 13.sp)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PageTurnMode.entries.forEach { mode ->
                FilterChip(
                    selected = config.pageTurnMode == mode,
                    onClick = { onUpdateConfig { it.copy(pageTurnMode = mode) } },
                    label = { Text(mode.label, fontSize = 12.sp) }
                )
            }
        }

        Text("点击翻页区域", fontSize = 13.sp)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TapMode.entries.forEach { tm ->
                FilterChip(
                    selected = config.tapMode == tm,
                    onClick = { onUpdateConfig { it.copy(tapMode = tm) } },
                    label = { Text(tm.label, fontSize = 12.sp) }
                )
            }
        }

        ToggleRow("自动滚屏阅读", autoScrollActive) { onToggleAutoScroll() }
        ToggleRow("音量键翻页", config.volumeKeyTurnPage) { v ->
            onUpdateConfig { it.copy(volumeKeyTurnPage = v) }
        }
        ToggleRow("阅读时屏幕常亮", config.keepScreenOn) { v ->
            onUpdateConfig { it.copy(keepScreenOn = v) }
        }
        ToggleRow("沉浸式隐藏状态栏", config.fullScreenImmersive) { v ->
            onUpdateConfig { it.copy(fullScreenImmersive = v) }
        }
        ToggleRow("显示页眉与页脚信息", config.showHeaderFooter) { v ->
            onUpdateConfig { it.copy(showHeaderFooter = v) }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = onChanged)
    }
}

@Composable
private fun BookSearchDialog(
    book: BookEntity,
    chapters: List<ChapterEntity>,
    repo: BookContentRepository,
    onDismiss: () -> Unit,
    onNavigateMatch: (SearchMatch) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<SearchMatch>>(emptyList()) }
    var hasSearched by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("全书内容搜索") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("输入关键词…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = query.isNotBlank() && !searching,
                        onClick = {
                            scope.launch {
                                searching = true
                                results = repo.searchInBook(book, chapters, query)
                                hasSearched = true
                                searching = false
                            }
                        }
                    ) { Text("搜") }
                }
                Spacer(Modifier.height(10.dp))
                when {
                    searching -> Text("正在检索全书…", style = MaterialTheme.typography.bodySmall)
                    hasSearched && results.isEmpty() -> Text("未找到包含“$query”的内容", style = MaterialTheme.typography.bodySmall)
                    results.isNotEmpty() -> {
                        Text("共找到 ${results.size} 处（最多显示80处）：", style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.height(6.dp))
                        LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                            items(results) { m ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onNavigateMatch(m) }
                                        .padding(vertical = 8.dp)
                                ) {
                                    Text(
                                        m.chapterTitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    val annotated = buildAnnotatedString {
                                        val s = m.snippet
                                        val hs = m.highlightStart.coerceIn(0, s.length)
                                        val he = m.highlightEnd.coerceIn(hs, s.length)
                                        append(s.substring(0, hs))
                                        withStyle(SpanStyle(color = Color(0xFFB3261E), fontWeight = FontWeight.Bold)) {
                                            append(s.substring(hs, he))
                                        }
                                        append(s.substring(he))
                                    }
                                    Text(annotated, style = MaterialTheme.typography.bodySmall)
                                }
                                HorizontalDivider(thickness = 0.5.dp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun ResplitChaptersDialog(
    book: BookEntity,
    rules: List<ChapterRuleEntity>,
    repo: BookContentRepository,
    onDismiss: () -> Unit,
    onApplyResplit: (String) -> Unit
) {
    var selectedRuleId by remember { mutableStateOf(book.chapterRuleId.ifBlank { "auto" }) }
    var preview by remember { mutableStateOf<SplitPreviewResult?>(null) }

    LaunchedEffect(selectedRuleId) {
        preview = withContext(Dispatchers.IO) {
            ChapterSplitter.previewSplit(repo.getUtf8ContentFile(book), rules, selectedRuleId)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("智能重新分章") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("选择分章规则（预览结果实时更新）：", style = MaterialTheme.typography.bodySmall)
                FilterChip(
                    selected = selectedRuleId == "auto",
                    onClick = { selectedRuleId = "auto" },
                    label = { Text("智能自动识别（推荐）") }
                )
                rules.forEach { r ->
                    FilterChip(
                        selected = selectedRuleId == r.id,
                        onClick = { selectedRuleId = r.id },
                        label = { Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }

                preview?.let { pv ->
                    HorizontalDivider()
                    Text(
                        "识别结果：${pv.usedRuleName} · 共 ${pv.totalChapters} 章",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    pv.sampleTitles.forEachIndexed { idx, t ->
                        Text("${idx + 1}. $t", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApplyResplit(selectedRuleId) }) {
                Text("应用新目录")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun CustomColorPickerDialog(
    initialBg: Long,
    initialText: Long,
    onDismiss: () -> Unit,
    onApply: (bgColor: Long, textColor: Long) -> Unit
) {
    val bgPresets = listOf(0xFFFAF9F5, 0xFFF3E9D2, 0xFFCCE8CF, 0xFFE3EEF8, 0xFFF6E7EB, 0xFF232529, 0xFF15181C, 0xFF000000)
    val textPresets = listOf(0xFF2C2A29, 0xFF3B2E1E, 0xFF1F3524, 0xFF1C2D42, 0xFFC8CCD4, 0xFFA6ABB2, 0xFFD9C7A3, 0xFFFFFFFF)

    var bgColor by remember { mutableStateOf(initialBg) }
    var textColor by remember { mutableStateOf(initialText) }

    var bgR by remember { mutableFloatStateOf(((initialBg shr 16) and 0xFF).toFloat()) }
    var bgG by remember { mutableFloatStateOf(((initialBg shr 8) and 0xFF).toFloat()) }
    var bgB by remember { mutableFloatStateOf((initialBg and 0xFF).toFloat()) }

    fun syncBgFromRgb() {
        bgColor = (0xFFL shl 24) or
            ((bgR.roundToInt().coerceIn(0, 255).toLong()) shl 16) or
            ((bgG.roundToInt().coerceIn(0, 255).toLong()) shl 8) or
            (bgB.roundToInt().coerceIn(0, 255).toLong())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义页面配色") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 预览卡片
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(bgColor))
                        .border(1.dp, Color.Gray.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        "山高月小，水落石出。清阅陪你静心读书。",
                        color = Color(textColor),
                        fontSize = 14.sp
                    )
                }

                Text("背景底色预设与 RGB 精调：", fontSize = 12.sp)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    bgPresets.forEach { c ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(
                                    if (bgColor == c) 2.dp else 1.dp,
                                    if (bgColor == c) MaterialTheme.colorScheme.primary else Color.Gray,
                                    CircleShape
                                )
                                .clickable {
                                    bgColor = c
                                    bgR = ((c shr 16) and 0xFF).toFloat()
                                    bgG = ((c shr 8) and 0xFF).toFloat()
                                    bgB = (c and 0xFF).toFloat()
                                }
                        )
                    }
                }
                SliderRow("红 R", "${bgR.roundToInt()}", bgR, 0f..255f) { bgR = it; syncBgFromRgb() }
                SliderRow("绿 G", "${bgG.roundToInt()}", bgG, 0f..255f) { bgG = it; syncBgFromRgb() }
                SliderRow("蓝 B", "${bgB.roundToInt()}", bgB, 0f..255f) { bgB = it; syncBgFromRgb() }

                Text("文字颜色：", fontSize = 12.sp)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    textPresets.forEach { c ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(
                                    if (textColor == c) 2.5.dp else 1.dp,
                                    if (textColor == c) MaterialTheme.colorScheme.primary else Color.Gray,
                                    CircleShape
                                )
                                .clickable { textColor = c },
                            contentAlignment = Alignment.Center
                        ) {
                            if (textColor == c) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = if (c == 0xFFFFFFFF || c == 0xFFC8CCD4) Color.Black else Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(bgColor, textColor) }) { Text("应用配色") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

fun importFontFromUri(context: Context, db: ReaderDatabase, uri: Uri): CustomFontEntity? {
    val fontsDir = File(context.filesDir, "fonts").apply { mkdirs() }
    var fileName = "custom_font.ttf"
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) fileName = c.getString(idx)
        }
    }
    val lower = fileName.lowercase()
    if (!lower.endsWith(".ttf") && !lower.endsWith(".otf") && !lower.endsWith(".ttc")) {
        return null
    }
    val id = UUID.randomUUID().toString()
    val dest = File(fontsDir, "${id}_$fileName")
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { out -> input.copyTo(out) }
        } ?: return null
        // 校验字体文件是否可加载
        android.graphics.Typeface.createFromFile(dest)
        val entity = CustomFontEntity(
            id = id,
            name = fileName.substringBeforeLast('.').take(18),
            filePath = dest.absolutePath
        )
        db.insertCustomFont(entity)
        entity
    }.getOrElse {
        dest.delete()
        null
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
