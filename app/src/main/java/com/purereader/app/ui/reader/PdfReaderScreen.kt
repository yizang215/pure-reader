package com.purereader.app.ui.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Brightness4
import androidx.compose.material.icons.outlined.Brightness7
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purereader.app.data.db.ReaderDatabase
import com.purereader.app.data.model.BookEntity
import com.purereader.app.data.model.BookmarkEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun PdfReaderScreen(
    book: BookEntity,
    db: ReaderDatabase,
    volumeTurnEvents: MutableSharedFlow<Int>,
    onExit: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var pageIndex by remember(book.id) { mutableIntStateOf(book.currentPdfPage.coerceAtLeast(0)) }
    var totalPages by remember(book.id) { mutableIntStateOf(book.totalPdfPages.coerceAtLeast(1)) }
    var pageBitmap by remember(book.id) { mutableStateOf<Bitmap?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize(1080, 1920)) }
    var nightFilter by remember { mutableStateOf(false) }
    var hudVisible by remember { mutableStateOf(true) }
    var bookmarks by remember(book.id) { mutableStateOf<List<BookmarkEntity>>(emptyList()) }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var sessionStart by remember { mutableStateOf(System.currentTimeMillis()) }

    fun saveProgress(idx: Int, total: Int) {
        val pct = if (total <= 1) 100f else ((idx + 1).toFloat() / total.toFloat() * 100f)
        scope.launch(Dispatchers.IO) {
            db.updateBookProgress(book.id, idx, 0, idx, pct)
        }
    }

    LaunchedEffect(book.id) {
        bookmarks = withContext(Dispatchers.IO) { db.getBookmarks(book.id) }
    }

    LaunchedEffect(volumeTurnEvents) {
        volumeTurnEvents.collect { dir ->
            val next = (pageIndex + dir).coerceIn(0, (totalPages - 1).coerceAtLeast(0))
            if (next != pageIndex) {
                pageIndex = next
                scale = 1f
                offset = Offset.Zero
                saveProgress(next, totalPages)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val sec = ((System.currentTimeMillis() - sessionStart) / 1000L).coerceIn(0L, 3600L)
            if (sec >= 3L) db.addReadingSeconds(book.id, sec)
            saveProgress(pageIndex, totalPages)
        }
    }

    LaunchedEffect(book.id, pageIndex, viewportSize, nightFilter) {
        if (viewportSize.width <= 0) return@LaunchedEffect
        val rendered = withContext(Dispatchers.IO) {
            val file = File(book.filePath)
            if (!file.exists()) return@withContext null
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        totalPages = renderer.pageCount.coerceAtLeast(1)
                        val safeIdx = pageIndex.coerceIn(0, totalPages - 1)
                        renderer.openPage(safeIdx).use { page ->
                            val targetW = viewportSize.width.coerceIn(480, 2200)
                            val targetH = ((page.height.toFloat() / page.width.coerceAtLeast(1)) * targetW)
                                .toInt().coerceIn(320, 3600)
                            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            val c = Canvas(bmp)
                            c.drawColor(AndroidColor.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            if (nightFilter) {
                                val invBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                                val invCanvas = Canvas(invBmp)
                                val paint = Paint().apply {
                                    colorFilter = ColorMatrixColorFilter(
                                        ColorMatrix(
                                            floatArrayOf(
                                                -1f, 0f, 0f, 0f, 255f,
                                                0f, -1f, 0f, 0f, 255f,
                                                0f, 0f, -1f, 0f, 255f,
                                                0f, 0f, 0f, 1f, 0f
                                            )
                                        )
                                    )
                                }
                                invCanvas.drawBitmap(bmp, 0f, 0f, paint)
                                bmp.recycle()
                                invBmp
                            } else {
                                bmp
                            }
                        }
                    }
                }
            }.getOrNull()
        }
        pageBitmap = rendered
    }

    val hasBookmark = bookmarks.any { it.pdfPage == pageIndex }

    BackHandler {
        if (hudVisible) hudVisible = false else onExit()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (nightFilter) Color(0xFF121315) else Color(0xFFEBEAE4))
            .onSizeChanged { viewportSize = it }
            .pointerInput(totalPages) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 4f)
                    scale = newScale
                    if (newScale > 1.02f) {
                        offset += pan
                    } else {
                        offset = Offset.Zero
                    }
                }
            }
            .pointerInput(pageIndex, totalPages) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.1f
                        }
                    },
                    onTap = { pos ->
                        val nx = pos.x / viewportSize.width.coerceAtLeast(1)
                        when {
                            nx < 0.3f -> {
                                if (pageIndex > 0) {
                                    pageIndex--
                                    scale = 1f
                                    offset = Offset.Zero
                                    saveProgress(pageIndex, totalPages)
                                }
                            }
                            nx > 0.7f -> {
                                if (pageIndex + 1 < totalPages) {
                                    pageIndex++
                                    scale = 1f
                                    offset = Offset.Zero
                                    saveProgress(pageIndex, totalPages)
                                }
                            }
                            else -> hudVisible = !hudVisible
                        }
                    }
                )
            }
    ) {
        pageBitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "PDF 第 ${pageIndex + 1} 页",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )
        }

        // 右下角常驻极简页码角标
        Surface(
            color = Color.Black.copy(alpha = 0.45f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(12.dp)
        ) {
            Text(
                text = "${pageIndex + 1} / $totalPages",
                color = Color.White,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }

        AnimatedVisibility(visible = hudVisible, enter = fadeIn(), exit = fadeOut()) {
            Box(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    tonalElevation = 4.dp,
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onExit) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                book.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "PDF 第 ${pageIndex + 1} / $totalPages 页",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { nightFilter = !nightFilter }) {
                            Icon(
                                if (nightFilter) Icons.Outlined.Brightness7 else Icons.Outlined.Brightness4,
                                contentDescription = "夜间反色"
                            )
                        }
                        IconButton(onClick = {
                            scope.launch(Dispatchers.IO) {
                                val existing = bookmarks.firstOrNull { it.pdfPage == pageIndex }
                                if (existing != null) {
                                    db.deleteBookmark(existing.id)
                                } else {
                                    db.insertBookmark(
                                        BookmarkEntity(
                                            bookId = book.id,
                                            chapterIndex = pageIndex,
                                            chapterTitle = "PDF 第 ${pageIndex + 1} 页",
                                            charOffset = 0,
                                            pdfPage = pageIndex,
                                            snippet = "${book.title} · 第 ${pageIndex + 1} 页"
                                        )
                                    )
                                }
                                bookmarks = db.getBookmarks(book.id)
                            }
                        }) {
                            Icon(
                                if (hasBookmark) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "书签"
                            )
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    tonalElevation = 6.dp,
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        var dragVal by remember(pageIndex) { mutableFloatStateOf(pageIndex.toFloat()) }
                        var dragging by remember { mutableStateOf(false) }

                        val shownPage = if (dragging) dragVal.roundToInt() else pageIndex
                        val pct = if (totalPages <= 1) 100f else ((shownPage + 1).toFloat() / totalPages * 100f)
                        Text(
                            text = String.format(Locale.US, "第 %d / %d 页 (%.1f%%) · 双击或双指缩放", shownPage + 1, totalPages, pct),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                enabled = pageIndex > 0,
                                onClick = {
                                    pageIndex--
                                    scale = 1f
                                    offset = Offset.Zero
                                    saveProgress(pageIndex, totalPages)
                                }
                            ) { Text("上一页") }
                            Slider(
                                value = (if (dragging) dragVal else pageIndex.toFloat()),
                                onValueChange = { v ->
                                    dragging = true
                                    dragVal = v
                                },
                                onValueChangeFinished = {
                                    dragging = false
                                    pageIndex = dragVal.roundToInt().coerceIn(0, totalPages - 1)
                                    scale = 1f
                                    offset = Offset.Zero
                                    saveProgress(pageIndex, totalPages)
                                },
                                valueRange = 0f..(totalPages - 1).coerceAtLeast(1).toFloat(),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                enabled = pageIndex + 1 < totalPages,
                                onClick = {
                                    pageIndex++
                                    scale = 1f
                                    offset = Offset.Zero
                                    saveProgress(pageIndex, totalPages)
                                }
                            ) { Text("下一页") }
                        }
                    }
                }
            }
        }
    }
}
