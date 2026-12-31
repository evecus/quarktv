package com.quarktv.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * TV 弹层：独立窗口，遥控器焦点不会跑到后面的页面；返回键触发 [onDismiss]。
 * 内容里需用 [RequestFocus] 指定打开时的默认焦点。
 */
@Composable
fun TvDialog(
    onDismiss: () -> Unit,
    contentAlignment: Alignment = Alignment.Center,
    scrim: Color = Color(0xCC000000),
    content: @Composable () -> Unit,
) {
    val touch = rememberIsTouch()
    val hostView = LocalView.current
    // 播放页全屏时弹窗是独立窗口，需要同样隐藏系统栏
    val fullscreen = remember {
        ViewCompat.getRootWindowInsets(hostView)
            ?.isVisible(WindowInsetsCompat.Type.statusBars()) == false
    }
    val dismiss by rememberUpdatedState(onDismiss)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        if (touch && fullscreen && window != null) {
            SideEffect { hideSystemBars(window) }
        }
        val outsideTap = if (touch) {
            Modifier.pointerInput(Unit) { detectTapGestures { dismiss() } }
        } else Modifier
        Box(
            modifier = Modifier.fillMaxSize().background(scrim).then(outsideTap),
            contentAlignment = contentAlignment,
        ) {
            Box(if (touch) Modifier.blockTaps() else Modifier) { content() }
        }
    }
}

/** 等所在窗口拿到焦点、目标挂载后，把焦点交给 [requester]。[key] 变化时重新执行。 */
@Composable
fun RequestFocus(requester: FocusRequester, key: Any? = Unit) {
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(key) {
        withTimeoutOrNull(1_000) { snapshotFlow { windowInfo.isWindowFocused }.first { it } }
        requestFocusWhenReady(requester)
    }
}

/** 目标可能还没挂载（requestFocus 会抛异常），逐帧重试。 */
suspend fun requestFocusWhenReady(requester: FocusRequester) {
    repeat(10) {
        withFrameNanos { }
        if (runCatching { requester.requestFocus() }.isSuccess) return
    }
}
