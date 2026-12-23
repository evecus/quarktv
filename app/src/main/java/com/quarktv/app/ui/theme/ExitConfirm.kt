package com.quarktv.app.ui.theme

import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * 按两次返回键退出 App。须放在页面内容之前：后注册的返回处理优先级更高，
 * 只有没有页面要处理返回键时才会走到这里。
 */
@Composable
fun ExitConfirm(onExit: () -> Unit) {
    val context = LocalContext.current
    var lastBackAt by remember { mutableStateOf(0L) }
    BackHandler {
        val now = SystemClock.elapsedRealtime()
        // 2 秒内（提示还在）再按一次才退出
        if (lastBackAt != 0L && now - lastBackAt < 2_000) {
            onExit()
        } else {
            lastBackAt = now
            Toast.makeText(context, "确定要退出应用吗？再按一次返回键退出", Toast.LENGTH_SHORT).show()
        }
    }
}
