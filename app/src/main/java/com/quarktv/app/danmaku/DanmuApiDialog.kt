package com.quarktv.app.danmaku

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.quarktv.app.ui.theme.PanelTitle
import com.quarktv.app.ui.theme.QuarkColors
import com.quarktv.app.ui.theme.TvSurface
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 自定义弹幕接口地址输入框。只有点「保存」且地址合法才会生效，返回键 = 取消。 */
@Composable
internal fun DanmuApiDialog(
    initialUrl: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var input by remember { mutableStateOf(initialUrl.ifEmpty { "https://" }) }
    var error by remember { mutableStateOf("") }
    val inputFocus = remember { FocusRequester() }

    fun submit() {
        var url = input.trim()
        if (url.isNotEmpty() && !url.contains("://")) url = "https://$url"
        when {
            // network_security_config 禁止明文 HTTP，存了也请求不通
            url.startsWith("http://", ignoreCase = true) -> error = "暂不支持 http 地址，请使用 https"
            !url.startsWith("https://", ignoreCase = true) || url.toHttpUrlOrNull() == null ->
                error = "请输入完整有效的接口地址"
            else -> onSave(url)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // 焦点请求放在弹窗内部，确保输入框已挂载
        val focusManager = LocalFocusManager.current
        LaunchedEffect(Unit) {
            repeat(6) {
                delay(30)
                try { inputFocus.requestFocus(); return@LaunchedEffect } catch (_: Exception) {}
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .background(QuarkColors.Surface, RoundedCornerShape(20.dp))
                .border(1.dp, QuarkColors.Divider, RoundedCornerShape(20.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PanelTitle("自定义弹幕接口")

            OutlinedTextField(
                value = input,
                onValueChange = { input = it; error = "" },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = QuarkColors.Primary,
                    focusedBorderColor = QuarkColors.Primary,
                    unfocusedBorderColor = QuarkColors.TextSecondary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(inputFocus)
                    // 遥控器下键离开输入框，避免焦点困在里面
                    .onPreviewKeyEvent { e ->
                        if (e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown) focusManager.moveFocus(FocusDirection.Down)
                        true
                    },
            )

            if (error.isNotEmpty()) {
                Text(error, color = QuarkColors.Danger, style = MaterialTheme.typography.labelMedium)
            }
            Text(
                "支持 danmu_api 服务地址、以 /danmaku 结尾的搜索接口，或带 {name} {episode} 占位符的链接",
                color = QuarkColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DialogButton("保存") { submit() }
                DialogButton("取消", onDismiss)
            }
        }
    }
}

@Composable
private fun DialogButton(text: String, onClick: () -> Unit) {
    TvSurface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        containerColor = QuarkColors.SurfaceHover,
        focusedColor = QuarkColors.Primary,
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
            color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}
