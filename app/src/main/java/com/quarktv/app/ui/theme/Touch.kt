package com.quarktv.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** 平板等触屏设备。电视/盒子返回 false，保持原有的遥控器交互。 */
fun Context.isTouchDevice(): Boolean {
    val pm = packageManager
    val television = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
        Configuration.UI_MODE_TYPE_TELEVISION
    return !television &&
        !pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
        pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
}

/** 手机：触屏且短边不足 600dp。 */
fun Context.isPhone(): Boolean {
    val m = resources.displayMetrics
    return isTouchDevice() && minOf(m.widthPixels, m.heightPixels) / m.density < 600f
}

/**
 * 手机横屏只有约 400dp 高，直接用 TV 布局会很挤：按比例调低密度，让整个界面（含弹窗）缩小。
 * 目标画布至少 960×480dp；平板、电视原样返回。
 */
fun Context.fitPhoneDensity(): Context {
    if (!isPhone()) return this
    val m = resources.displayMetrics
    val long = maxOf(m.widthPixels, m.heightPixels) / m.density
    val short = minOf(m.widthPixels, m.heightPixels) / m.density
    val scale = minOf(1f, long / 960f, short / 480f)
    val config = Configuration(resources.configuration)
    config.densityDpi = (config.densityDpi * scale).toInt()
    return createConfigurationContext(config)
}

@Composable
fun rememberIsTouch(): Boolean {
    val context = LocalContext.current
    return remember(context) { context.isTouchDevice() }
}

/** 触屏设备上让内容避开状态栏、导航栏和挖孔；背景仍可铺满。 */
@Composable
fun Modifier.avoidSystemBars(): Modifier =
    if (rememberIsTouch()) windowInsetsPadding(WindowInsets.safeDrawing) else this

/** 吞掉空白处的点击，避免穿透到下层。子控件的点击不受影响。 */
fun Modifier.blockTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/** 隐藏状态栏和导航栏；从屏幕边缘滑动可临时呼出。 */
fun hideSystemBars(window: Window) {
    WindowCompat.getInsetsController(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}

/** 播放页全屏：离开页面时恢复系统栏。仅触屏设备生效。 */
@Composable
fun FullscreenEffect() {
    if (!rememberIsTouch()) return
    val window = (LocalContext.current as? Activity)?.window ?: return

    DisposableEffect(window) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setCutoutMode(window, fullscreen = true)
        hideSystemBars(window)
        onDispose {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            setCutoutMode(window, fullscreen = false)
            WindowCompat.getInsetsController(window, window.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // 弹窗关闭、从后台返回后重新隐藏
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (focused) hideSystemBars(window) }
}

/** 让画面延伸进挖孔区域。 */
private fun setCutoutMode(window: Window, fullscreen: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
    window.attributes = window.attributes.apply {
        layoutInDisplayCutoutMode = if (fullscreen) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        }
    }
}
