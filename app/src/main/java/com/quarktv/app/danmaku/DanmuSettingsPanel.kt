package com.quarktv.app.danmaku

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quarktv.app.ui.theme.PanelTitle
import com.quarktv.app.ui.theme.QuarkColors
import com.quarktv.app.ui.theme.TvSurface

private val SPEEDS = listOf(2.4, 1.8, 1.5, 1.0)
private val SPEED_NAMES = listOf("超慢", "慢", "适中", "快")
private val SIZES = listOf(0.8, 1.0, 1.2, 1.5, 2.0)

/** 弹幕设置区（嵌在设置弹窗里）。所有改动立即生效并持久化。 */
@Composable
fun DanmuSettingsPanel() {
    var open by remember { mutableStateOf(DanmuSettings.open) }
    var maxLine by remember { mutableStateOf(DanmuSettings.maxLine) }
    var speed by remember { mutableStateOf(DanmuSettings.speed) }
    var size by remember { mutableStateOf(DanmuSettings.sizeScale) }
    var alpha by remember { mutableStateOf(DanmuSettings.alpha) }
    var randomColor by remember { mutableStateOf(DanmuSettings.randomColor) }
    var customApi by remember { mutableStateOf(DanmuSettings.customApi) }
    var editingApi by remember { mutableStateOf(false) }

    fun apply(block: () -> Unit) {
        block()
        DanmakuManager.applySettings()
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PanelTitle("弹幕设置", color = QuarkColors.TextPrimary)

        SettingRow("弹幕开关") {
            SegChip("开启", open) { apply { DanmuSettings.setOpen(true); open = true } }
            SegChip("关闭", !open) { apply { DanmuSettings.setOpen(false); open = false } }
        }
        SettingRow("显示行数") {
            listOf(1, 2, 3, 4, 6, 8).forEach { n ->
                SegChip("$n", maxLine == n) { apply { DanmuSettings.setMaxLine(n); maxLine = n } }
            }
        }
        SettingRow("滚动速度") {
            SPEEDS.zip(SPEED_NAMES).forEach { (v, label) ->
                SegChip(label, speed == v) { apply { DanmuSettings.setSpeed(v); speed = v } }
            }
        }
        SettingRow("字号") {
            SIZES.forEach { v ->
                SegChip("${v}x", size == v) { apply { DanmuSettings.setSizeScale(v); size = v } }
            }
        }
        SettingRow("透明度") {
            listOf(0.5, 0.7, 0.9, 1.0).forEach { v ->
                SegChip("$v", alpha == v) { apply { DanmuSettings.setAlpha(v); alpha = v } }
            }
        }
        SettingRow("随机颜色") {
            SegChip("开", randomColor) { apply { DanmuSettings.setRandomColor(true); randomColor = true } }
            SegChip("关", !randomColor) { apply { DanmuSettings.setRandomColor(false); randomColor = false } }
        }
        SettingRow("弹幕接口") {
            SegChip("内置", customApi.isEmpty()) {
                apply { DanmuSettings.setCustomApi(""); customApi = "" }
            }
            SegChip("自定义", customApi.isNotEmpty()) { editingApi = true }
        }
        Text(
            "当前接口：" + customApi.ifEmpty { "内置（不可用时请选“自定义”）" },
            color = QuarkColors.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    if (editingApi) {
        ApiInputDialog(
            initial = DanmuSettings.lastCustomApi,
            onDismiss = { editingApi = false },
            onSave = { input ->
                apply { DanmuSettings.setCustomApi(input) }
                customApi = DanmuSettings.customApi
                editingApi = false
            },
        )
    }
}

/** 弹幕接口地址输入框。单独开 Dialog 窗口，遥控器焦点与返回键不会落到下层页面。 */
@Composable
private fun ApiInputDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val inputFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { runCatching { inputFocus.requestFocus() } }
        Column(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .background(QuarkColors.Surface, RoundedCornerShape(20.dp))
                .border(1.dp, QuarkColors.Divider, RoundedCornerShape(20.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PanelTitle("弹幕接口地址", color = QuarkColors.TextPrimary)
            Text(
                "兼容弹弹play的接口（如自建 danmu_api）：https://域名/TOKEN。留空则用内置接口。",
                color = QuarkColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text("例如 http://192.168.1.2:9321/TOKEN") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(text.text) }),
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
                    // 单行输入框会吞掉遥控器下键，手动把焦点移到按钮上
                    .onPreviewKeyEvent {
                        if (it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown) {
                            focusManager.moveFocus(FocusDirection.Down)
                        } else false
                    },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SegChip("保存", false) { onSave(text.text) }
                SegChip("清空", false) { text = TextFieldValue("") }
                SegChip("取消", false, onDismiss)
            }
        }
    }
}

@Composable
private fun SettingRow(label: String, content: @Composable RowScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = QuarkColors.TextSecondary, modifier = Modifier.width(88.dp),
            style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f), content = content)
    }
}

@Composable
private fun SegChip(text: String, selected: Boolean, onClick: () -> Unit) {
    TvSurface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        containerColor = if (selected) QuarkColors.Primary else QuarkColors.SurfaceHover,
        focusedColor = QuarkColors.Primary,
        focusScale = 1f,
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}
