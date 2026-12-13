package com.purereader.app.ui.reader

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

@Immutable
data class StableSystemBarPadding(
    val top: Dp,
    val bottom: Dp,
    val cutoutTop: Dp
)

/**
 * 读取忽略系统栏瞬时隐藏状态的稳定安全区边距。
 * 注意：禁止对 LocalView.current 调用 setOnApplyWindowInsetsListener，以免覆盖 Compose 自身监听。
 */
@Composable
fun rememberStableSystemBarPadding(): StableSystemBarPadding {
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current

    // 订阅 Compose 可见 insets，确保旋转或系统导航模式切换时能触发重组
    val visibleStatusTop = WindowInsets.statusBars.getTop(density)
    val visibleCutoutTop = WindowInsets.displayCutout.getTop(density)
    val visibleNavBottom = WindowInsets.navigationBars.getBottom(density)

    val rootCompat = ViewCompat.getRootWindowInsets(view)
    val stableStatusTop = rootCompat?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars())?.top ?: 0
    val stableCutoutTop = rootCompat?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout())?.top ?: 0
    val stableNavBottom = rootCompat?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0

    val fallbackStatusTop = remember(context) {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (resId > 0) context.resources.getDimensionPixelSize(resId) else 0
    }

    val cutoutPx = maxOf(visibleCutoutTop, stableCutoutTop)
    val topPx = maxOf(visibleStatusTop, stableStatusTop, cutoutPx).let {
        if (it > 0) it else fallbackStatusTop
    }
    val bottomPx = maxOf(visibleNavBottom, stableNavBottom)

    return with(density) {
        StableSystemBarPadding(
            top = topPx.toDp(),
            bottom = bottomPx.toDp(),
            cutoutTop = cutoutPx.toDp()
        )
    }
}
