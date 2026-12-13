package com.purereader.app.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.BatteryManager
import android.os.Build
import android.text.TextPaint
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.Scroller
import androidx.core.view.WindowInsetsCompat
import com.purereader.app.data.model.PageTurnMode
import com.purereader.app.data.model.ReaderConfig
import com.purereader.app.data.model.TapMode
import com.purereader.app.engine.pagination.PageElement
import com.purereader.app.engine.pagination.ReaderPage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class ReaderPageView(context: Context) : View(context) {

    data class PageRenderData(
        val page: ReaderPage?,
        val headerTitle: String,
        val pageInChapterText: String,
        val globalProgressText: String,
        val emptyHint: String = ""
    )

    var onRequestPrevPage: (() -> Unit)? = null
    var onRequestNextPage: (() -> Unit)? = null
    var onToggleHud: (() -> Unit)? = null
    var onViewportChanged: ((contentWidthPx: Int, contentHeightPx: Int) -> Unit)? = null
    var imageProvider: ((String) -> Bitmap?)? = null

    private var config: ReaderConfig = ReaderConfig()
    private var prevData: PageRenderData? = null
    private var currData: PageRenderData? = null
    private var nextData: PageRenderData? = null
    private var ttsHighlightStart: Int = -1
    private var ttsHighlightEnd: Int = -1

    private var currBitmap: Bitmap? = null
    private var altBitmap: Bitmap? = null
    private var currDirty = true
    private var altDirty = true
    private var altForNext = true

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVel = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val scroller = Scroller(context, DecelerateInterpolator(1.6f))
    private var velocityTracker: VelocityTracker? = null

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var isDragging = false
    private var dragDirection = 0 // -1 = 去上一页, +1 = 去下一页, 0 = 未确定
    private var animRunning = false
    private var pendingSwitchDir = 0

    // 当前横向位移进度 (0 = 静止; 0..width 为向右拖去上一页; -width..0 为向左拖去下一页)
    private var offsetX = 0f
    private var touchCurY = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val foldBackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private var lastContentW = -1
    private var lastContentH = -1
    private var stableCutoutTopPx = 0
    private var stableStatusBarTopPx = 0
    private var stableNavBarBottomPx = 0
    private var hasRenderedValidPage = false
    private var lastDrawnBgColor = 0

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshStableInsets(rootWindowInsets)
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        refreshStableInsets(insets)
        return super.onApplyWindowInsets(insets)
    }

    private fun refreshStableInsets(insets: WindowInsets?) {
        if (insets == null) return
        val compat = WindowInsetsCompat.toWindowInsetsCompat(insets, this)
        val cutoutTop = compat.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout()).top
        val statusTop = compat.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars()).top
        val navBottom = compat.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()).bottom
        if (cutoutTop != stableCutoutTopPx || statusTop != stableStatusBarTopPx || navBottom != stableNavBarBottomPx) {
            stableCutoutTopPx = cutoutTop
            stableStatusBarTopPx = statusTop
            stableNavBarBottomPx = navBottom
            currDirty = true
            altDirty = true
            if (width > 0 && height > 0) {
                val (cw, ch) = computeContentMetrics(config, width, height)
                if (cw != lastContentW || ch != lastContentH) {
                    lastContentW = cw
                    lastContentH = ch
                    onViewportChanged?.invoke(cw, ch)
                }
                invalidate()
            }
        }
    }

    private fun topSafeInsetPx(cfg: ReaderConfig): Int =
        if (cfg.fullScreenImmersive) stableCutoutTopPx else maxOf(stableCutoutTopPx, stableStatusBarTopPx)

    private fun bottomSafeInsetPx(cfg: ReaderConfig): Int =
        if (cfg.fullScreenImmersive) 0 else stableNavBarBottomPx

    fun updateState(
        config: ReaderConfig,
        prev: PageRenderData?,
        current: PageRenderData?,
        next: PageRenderData?,
        ttsStart: Int,
        ttsEnd: Int
    ) {
        val prevChanged = this.prevData != prev
        val currChanged = this.currData != current || this.config != config ||
            this.ttsHighlightStart != ttsStart || this.ttsHighlightEnd != ttsEnd
        val nextChanged = this.nextData != next || this.config != config

        val prevContentMetrics = computeContentMetrics(this.config, width, height)
        val newContentMetrics = computeContentMetrics(config, width, height)

        this.config = config
        this.prevData = prev
        this.currData = current
        this.nextData = next
        this.ttsHighlightStart = ttsStart
        this.ttsHighlightEnd = ttsEnd

        if (currChanged) currDirty = true
        if (prevChanged || nextChanged || currChanged) altDirty = true

        if (width > 0 && height > 0 && prevContentMetrics != newContentMetrics) {
            onViewportChanged?.invoke(newContentMetrics.first, newContentMetrics.second)
        }
        invalidate()
    }

    private fun computeContentMetrics(cfg: ReaderConfig, w: Int, h: Int): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return 0 to 0
        val d = resources.displayMetrics.density
        val padH = (cfg.marginHorizontalDp * d).toInt()
        val headerReserve = if (cfg.showHeaderFooter) (24 * d).toInt() else 0
        val footerReserve = if (cfg.showHeaderFooter) (24 * d).toInt() else 0
        val topSafe = topSafeInsetPx(cfg)
        val bottomSafe = bottomSafeInsetPx(cfg)
        val padT = topSafe + (cfg.marginTopDp * d).toInt() + headerReserve
        val padB = bottomSafe + (cfg.marginBottomDp * d).toInt() + footerReserve
        return (w - padH * 2).coerceAtLeast(32) to (h - padT - padB).coerceAtLeast(32)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        currBitmap?.recycle()
        altBitmap?.recycle()
        currBitmap = null
        altBitmap = null
        currDirty = true
        altDirty = true

        val (cw, ch) = computeContentMetrics(config, w, h)
        if (cw != lastContentW || ch != lastContentH) {
            lastContentW = cw
            lastContentH = ch
            onViewportChanged?.invoke(cw, ch)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        currBitmap?.recycle()
        altBitmap?.recycle()
        currBitmap = null
        altBitmap = null
    }

    private fun ensureBitmaps(): Boolean {
        if (width <= 0 || height <= 0) return false
        if (currBitmap == null || currBitmap!!.width != width || currBitmap!!.height != height) {
            currBitmap?.recycle()
            currBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            currDirty = true
        }
        if (altBitmap == null || altBitmap!!.width != width || altBitmap!!.height != height) {
            altBitmap?.recycle()
            altBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            altDirty = true
        }
        if (currDirty) {
            val bgInt = config.activeBgColor.toInt()
            val shouldSkipTransientBlank = currData?.page == null && hasRenderedValidPage && lastDrawnBgColor == bgInt
            if (!shouldSkipTransientBlank) {
                currBitmap?.let { drawPageToCanvas(Canvas(it), currData) }
                if (currData?.page != null) {
                    hasRenderedValidPage = true
                    lastDrawnBgColor = bgInt
                }
            }
            currDirty = false
        }
        val needNext = dragDirection >= 0
        if (altDirty || altForNext != needNext) {
            altForNext = needNext
            val targetData = if (needNext) nextData else prevData
            altBitmap?.let { drawPageToCanvas(Canvas(it), targetData) }
            altDirty = false
        }
        return true
    }

    private fun drawPageToCanvas(canvas: Canvas, data: PageRenderData?) {
        val bgColor = config.activeBgColor.toInt()
        val textColor = config.activeTextColor.toInt()
        val subColor = config.activeSubTextColor.toInt()

        bgPaint.color = bgColor
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        if (data == null) return

        val d = resources.displayMetrics.density
        val padH = config.marginHorizontalDp * d
        val headerReserve = if (config.showHeaderFooter) 24f * d else 0f
        val footerReserve = if (config.showHeaderFooter) 24f * d else 0f
        val topSafe = topSafeInsetPx(config)
        val bottomSafe = bottomSafeInsetPx(config)
        val padT = topSafe + config.marginTopDp * d + headerReserve
        val padB = bottomSafe + config.marginBottomDp * d + footerReserve
        val contentW = (width - padH * 2f).coerceAtLeast(32f)

        // 页眉 & 页脚
        if (config.showHeaderFooter) {
            metaPaint.color = subColor
            metaPaint.textSize = 11.5f * resources.displayMetrics.scaledDensity
            val headerY = (topSafe + config.marginTopDp * d * 0.55f + 13f * d).coerceAtLeast(topSafe + 16f * d)
            val truncatedHeader = ellipsizeText(data.headerTitle, metaPaint, contentW)
            canvas.drawText(truncatedHeader, padH, headerY, metaPaint)

            val footerY = height - bottomSafe - (config.marginBottomDp * d * 0.45f).coerceAtLeast(10f * d)
            val batteryPct = getBatteryPercentage()
            val timeStr = timeFormat.format(Date())
            val leftFooter = if (batteryPct >= 0) "$timeStr · 电量 $batteryPct%" else timeStr
            canvas.drawText(leftFooter, padH, footerY, metaPaint)

            val rightFooter = listOf(data.pageInChapterText, data.globalProgressText)
                .filter { it.isNotBlank() }
                .joinToString("  ·  ")
            if (rightFooter.isNotEmpty()) {
                val rw = metaPaint.measureText(rightFooter)
                canvas.drawText(rightFooter, width - padH - rw, footerY, metaPaint)
            }
        }

        val page = data.page
        if (page == null) {
            if (data.emptyHint.isNotBlank()) {
                metaPaint.color = subColor
                metaPaint.textSize = 15f * resources.displayMetrics.scaledDensity
                val hw = metaPaint.measureText(data.emptyHint)
                canvas.drawText(data.emptyHint, (width - hw) / 2f, height / 2f, metaPaint)
            }
            return
        }

        highlightPaint.color = if (config.isDarkTheme) {
            Color.argb(72, 143, 191, 169)
        } else {
            Color.argb(65, 255, 196, 61)
        }

        // 绘制页面内容元素
        val contentTop = padT
        for (el in page.elements) {
            when (el) {
                is PageElement.TextLineSlice -> {
                    val lineTop = el.layout.getLineTop(el.lineIndex)
                    val lineBottom = el.layout.getLineBottom(el.lineIndex)
                    val drawY = contentTop + el.yOffsetInContent

                    if (ttsHighlightStart >= 0 &&
                        ttsHighlightEnd > ttsHighlightStart &&
                        el.endCharInChapter > ttsHighlightStart &&
                        el.startCharInChapter < ttsHighlightEnd
                    ) {
                        val lineW = el.layout.getLineWidth(el.lineIndex)
                        canvas.drawRoundRect(
                            RectF(
                                padH - 4f,
                                drawY,
                                (padH + lineW + 4f).coerceAtMost(padH + contentW),
                                drawY + (lineBottom - lineTop)
                            ),
                            6f, 6f, highlightPaint
                        )
                    }

                    canvas.save()
                    canvas.translate(padH, drawY - lineTop)
                    canvas.clipRect(0f, lineTop.toFloat(), contentW, lineBottom.toFloat())
                    el.layout.draw(canvas)
                    canvas.restore()
                }
                is PageElement.ImageBlock -> {
                    val bmp = imageProvider?.invoke(el.entryPath)
                    val left = padH + (contentW - el.widthPx) / 2f
                    val top = contentTop + el.yOffsetInContent
                    val dst = RectF(left, top, left + el.widthPx, top + el.heightPx)
                    if (bmp != null) {
                        canvas.drawBitmap(bmp, null, dst, null)
                    } else {
                        bgPaint.color = Color.argb(30, Color.red(textColor), Color.green(textColor), Color.blue(textColor))
                        canvas.drawRoundRect(dst, 12f, 12f, bgPaint)
                    }
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!ensureBitmaps()) return
        val curBmp = currBitmap ?: return
        val altBmp = altBitmap ?: return

        if (offsetX == 0f || config.pageTurnMode == PageTurnMode.NONE) {
            canvas.drawBitmap(curBmp, 0f, 0f, null)
            return
        }

        val w = width.toFloat()
        val h = height.toFloat()

        when (config.pageTurnMode) {
            PageTurnMode.SLIDE -> {
                if (offsetX < 0f) {
                    // 向左滑去下一页
                    canvas.drawBitmap(curBmp, offsetX, 0f, null)
                    canvas.drawBitmap(altBmp, w + offsetX, 0f, null)
                } else {
                    // 向右滑去上一页
                    canvas.drawBitmap(curBmp, offsetX, 0f, null)
                    canvas.drawBitmap(altBmp, offsetX - w, 0f, null)
                }
            }
            PageTurnMode.COVER -> {
                if (offsetX < 0f) {
                    // 下一页在底层，当前页向左揭开
                    canvas.drawBitmap(altBmp, 0f, 0f, null)
                    canvas.drawBitmap(curBmp, offsetX, 0f, null)
                    val edgeX = w + offsetX
                    drawEdgeShadow(canvas, edgeX, edgeX + 26f, h)
                } else {
                    // 当前页在底层，上一页从左侧滑入覆盖
                    canvas.drawBitmap(curBmp, 0f, 0f, null)
                    val leftShift = offsetX - w
                    canvas.drawBitmap(altBmp, leftShift, 0f, null)
                    drawEdgeShadow(canvas, offsetX, offsetX + 26f, h)
                }
            }
            PageTurnMode.SIMULATION -> {
                drawSimulationTurn(canvas, curBmp, altBmp, w, h)
            }
            else -> {
                canvas.drawBitmap(curBmp, 0f, 0f, null)
            }
        }
    }

    private fun drawSimulationTurn(
        canvas: Canvas,
        curBmp: Bitmap,
        altBmp: Bitmap,
        w: Float,
        h: Float
    ) {
        if (offsetX < 0f) {
            // 翻向下一页：当前页右边缘被掀起到 foldX
            val foldX = (w + offsetX).coerceIn(0f, w)
            val liftW = (w - foldX).coerceAtLeast(1f)
            val cornerY = touchCurY.coerceIn(h * 0.15f, h * 0.85f)
            val tilt = ((cornerY - h * 0.5f) / (h * 0.5f)) * min(liftW * 0.28f, 68f)

            // 1. 底层露出的下一页（仅可见右侧部分）
            canvas.drawBitmap(altBmp, 0f, 0f, null)
            // 底层阴影
            drawEdgeShadow(canvas, foldX, (foldX + min(42f, liftW * 0.4f)).coerceAtMost(w), h)

            // 2. 上层未掀起的当前页区域
            val frontClip = Path().apply {
                moveTo(0f, 0f)
                lineTo((foldX + tilt * 0.35f).coerceIn(0f, w), 0f)
                quadTo(foldX, cornerY, (foldX - tilt * 0.35f).coerceIn(0f, w), h)
                lineTo(0f, h)
                close()
            }
            canvas.save()
            canvas.clipPath(frontClip)
            canvas.drawBitmap(curBmp, 0f, 0f, null)
            canvas.restore()

            // 3. 掀起的纸背（镜像透出半透明当前页 + 纸张底色 + 折痕高光阴影）
            val backWidth = min(liftW * 0.55f, w * 0.42f)
            val backLeft = (foldX - backWidth).coerceAtLeast(0f)
            val backPath = Path().apply {
                moveTo((foldX + tilt * 0.35f).coerceIn(0f, w), 0f)
                quadTo(foldX, cornerY, (foldX - tilt * 0.35f).coerceIn(0f, w), h)
                lineTo(backLeft, h)
                lineTo(backLeft, 0f)
                close()
            }
            canvas.save()
            canvas.clipPath(backPath)
            // 镜像透字效果
            val mirrorMatrix = Matrix().apply {
                setScale(-1f, 1f)
                postTranslate(foldX * 2f - liftW * 0.12f, 0f)
            }
            foldBackPaint.alpha = 48
            canvas.drawBitmap(curBmp, mirrorMatrix, foldBackPaint)
            // 纸张背面覆盖色
            val baseBg = config.activeBgColor.toInt()
            val tintBg = Color.argb(
                220,
                (Color.red(baseBg) * 0.94f).toInt(),
                (Color.green(baseBg) * 0.94f).toInt(),
                (Color.blue(baseBg) * 0.94f).toInt()
            )
            foldBackPaint.alpha = 255
            foldBackPaint.color = tintBg
            canvas.drawRect(backLeft, 0f, w, h, foldBackPaint)
            // 折背渐变
            shadowPaint.shader = LinearGradient(
                backLeft, 0f, foldX, 0f,
                Color.argb(60, 0, 0, 0),
                Color.argb(12, 0, 0, 0),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(backLeft, 0f, foldX + 12f, h, shadowPaint)
            shadowPaint.shader = null
            canvas.restore()

            // 左侧落影
            drawEdgeShadow(canvas, (backLeft - 18f).coerceAtLeast(0f), backLeft, h, reverse = true)
        } else {
            // 翻回上一页：上一页从左侧卷入覆盖
            val coverRight = offsetX.coerceIn(0f, w)
            canvas.drawBitmap(curBmp, 0f, 0f, null)
            canvas.save()
            canvas.clipRect(0f, 0f, coverRight, h)
            canvas.drawBitmap(altBmp, coverRight - w, 0f, null)
            canvas.restore()
            drawEdgeShadow(canvas, coverRight, (coverRight + 32f).coerceAtMost(w), h)
        }
    }

    private fun drawEdgeShadow(
        canvas: Canvas,
        left: Float,
        right: Float,
        h: Float,
        reverse: Boolean = false
    ) {
        if (right <= left) return
        val startColor = if (reverse) Color.TRANSPARENT else Color.argb(72, 0, 0, 0)
        val endColor = if (reverse) Color.argb(56, 0, 0, 0) else Color.TRANSPARENT
        shadowPaint.shader = LinearGradient(
            left, 0f, right, 0f, startColor, endColor, Shader.TileMode.CLAMP
        )
        canvas.drawRect(left, 0f, right, h, shadowPaint)
        shadowPaint.shader = null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (animRunning) return true
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!scroller.isFinished) scroller.abortAnimation()
                downX = event.x
                downY = event.y
                lastX = event.x
                touchCurY = event.y
                isDragging = false
                dragDirection = 0
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                touchCurY = event.y
                if (!isDragging && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                    if (abs(dx) >= abs(dy) * 0.85f) {
                        isDragging = true
                        dragDirection = if (dx < 0) 1 else -1
                        if (dragDirection > 0 && nextData == null) {
                            dragDirection = 0
                            isDragging = false
                        } else if (dragDirection < 0 && prevData == null) {
                            dragDirection = 0
                            isDragging = false
                        }
                        altDirty = true
                    }
                }
                if (isDragging && config.pageTurnMode != PageTurnMode.NONE) {
                    offsetX = when {
                        dragDirection > 0 -> dx.coerceIn(-width.toFloat(), 0f)
                        dragDirection < 0 -> dx.coerceIn(0f, width.toFloat())
                        else -> 0f
                    }
                    invalidate()
                }
                lastX = event.x
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.xVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null

                if (isDragging) {
                    val threshold = width * 0.22f
                    val shouldFlip = when {
                        dragDirection > 0 -> (-offsetX > threshold || vx < -minFlingVel * 2) && nextData != null
                        dragDirection < 0 -> (offsetX > threshold || vx > minFlingVel * 2) && prevData != null
                        else -> false
                    }
                    finishDragAnimation(shouldFlip)
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    handleTap(event.x, event.y)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleTap(x: Float, y: Float) {
        if (width <= 0 || height <= 0) return
        val nx = x / width.toFloat()
        val ny = y / height.toFloat()

        // 中央区域固定唤起/隐藏 HUD 菜单
        val inCenter = nx in 0.32f..0.68f && ny in 0.26f..0.74f
        if (inCenter) {
            onToggleHud?.invoke()
            return
        }

        when (config.tapMode) {
            TapMode.STANDARD -> {
                if (nx < 0.34f) triggerAnimatedTurn(-1) else triggerAnimatedTurn(1)
            }
            TapMode.LEFT_HAND -> {
                if (nx > 0.66f && ny < 0.45f) triggerAnimatedTurn(-1) else triggerAnimatedTurn(1)
            }
            TapMode.FULL_NEXT -> {
                triggerAnimatedTurn(1)
            }
        }
    }

    fun triggerAnimatedTurn(dir: Int) {
        if (animRunning) return
        if (dir > 0 && nextData == null) {
            onRequestNextPage?.invoke()
            return
        }
        if (dir < 0 && prevData == null) {
            onRequestPrevPage?.invoke()
            return
        }
        if (config.pageTurnMode == PageTurnMode.NONE || width <= 0) {
            if (dir > 0) onRequestNextPage?.invoke() else onRequestPrevPage?.invoke()
            return
        }
        dragDirection = dir
        altDirty = true
        offsetX = 0f
        touchCurY = height * 0.65f
        pendingSwitchDir = dir
        animRunning = true
        val targetX = if (dir > 0) -width else width
        scroller.startScroll(0, 0, targetX, 0, 260)
        invalidate()
    }

    private fun finishDragAnimation(commitFlip: Boolean) {
        if (config.pageTurnMode == PageTurnMode.NONE) {
            offsetX = 0f
            if (commitFlip) {
                if (dragDirection > 0) onRequestNextPage?.invoke() else onRequestPrevPage?.invoke()
            }
            invalidate()
            return
        }
        val startX = offsetX.toInt()
        val targetX = if (commitFlip) {
            if (dragDirection > 0) -width else width
        } else 0
        pendingSwitchDir = if (commitFlip) dragDirection else 0
        animRunning = true
        scroller.startScroll(startX, 0, targetX - startX, 0, 240)
        invalidate()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            offsetX = scroller.currX.toFloat()
            postInvalidateOnAnimation()
        } else if (animRunning) {
            animRunning = false
            offsetX = 0f
            val dir = pendingSwitchDir
            pendingSwitchDir = 0
            dragDirection = 0

            val targetData = when {
                dir > 0 -> nextData
                dir < 0 -> prevData
                else -> null
            }
            if (dir != 0 && targetData != null && currBitmap != null && altBitmap != null && altForNext == (dir > 0)) {
                val tmp = currBitmap
                currBitmap = altBitmap
                altBitmap = tmp
                currData = targetData
                currDirty = false
                altDirty = true
                if (targetData.page != null) {
                    hasRenderedValidPage = true
                    lastDrawnBgColor = config.activeBgColor.toInt()
                }
            }

            if (dir > 0) onRequestNextPage?.invoke()
            else if (dir < 0) onRequestPrevPage?.invoke()
            invalidate()
        }
    }

    private fun ellipsizeText(text: String, paint: TextPaint, maxW: Float): String {
        if (paint.measureText(text) <= maxW) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxW) {
            end--
        }
        return text.substring(0, max(1, end)) + "…"
    }

    private fun getBatteryPercentage(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return -1
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 } ?: -1
    }
}
