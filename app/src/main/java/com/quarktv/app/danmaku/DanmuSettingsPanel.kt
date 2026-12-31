package com.quarktv.app.danmaku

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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quarktv.app.ui.theme.PanelTitle
import com.quarktv.app.ui.theme.QuarkColors
import com.quarktv.app.ui.theme.TvSurface
import com.quarktv.app.ui.theme.rememberIsTouch

private val SPEEDS = listOf(2.4, 1.8, 1.5, 1.0)
private val SPEED_NAMES = listOf("超慢", "慢", "适中", "快")

/** 弹幕设置区（嵌在设置弹窗里）。所有改动立即生效并持久化。 */
@Composable
fun DanmuSettingsPanel(firstFocus: FocusRequester? = null) {
    var open by remember { mutableStateOf(DanmuSettings.open) }
    var maxLine by remember { mutableStateOf(DanmuSettings.maxLine) }
    var speed by remember { mutableStateOf(DanmuSettings.speed) }
    var size by remember { mutableStateOf(DanmuSettings.textSizePx) }
    var topMargin by remember { mutableStateOf(DanmuSettings.topMarginPx) }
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
            SegChip(
                "开启", open,
                modifier = if (firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier,
            ) { apply { DanmuSettings.setOpen(true); open = true } }
            SegChip("关闭", !open) { apply { DanmuSettings.setOpen(false); open = false } }
        }
        SettingRow("显示行数") {
            Stepper(maxLine, "行", DanmuSettings.LINE_RANGE) {
                apply { DanmuSettings.setMaxLine(it); maxLine = it }
            }
        }
        SettingRow("滚动速度") {
            SPEEDS.zip(SPEED_NAMES).forEach { (v, label) ->
                SegChip(label, speed == v) { apply { DanmuSettings.setSpeed(v); speed = v } }
            }
        }
        SettingRow("字号") {
            Stepper(size, "px", DanmuSettings.TEXT_SIZE_RANGE) {
                apply { DanmuSettings.setTextSizePx(it); size = it }
            }
        }
        SettingRow("顶部边距") {
            Stepper(topMargin, "px", DanmuSettings.TOP_MARGIN_RANGE, DanmuSettings.TOP_MARGIN_STEP) {
                apply { DanmuSettings.setTopMarginPx(it); topMargin = it }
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
        if (customApi.isNotEmpty()) {
            // 当前自定义地址；点「自定义」可修改
            Text(customApi, color = QuarkColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    if (editingApi) {
        DanmuApiDialog(
            initialUrl = customApi.ifEmpty { DanmuSettings.lastCustomApi },
            onDismiss = { editingApi = false },
            onSave = { url ->
                apply { DanmuSettings.setCustomApi(url) }
                customApi = url
                editingApi = false
            },
        )
    }
}

@Composable
private fun SettingRow(label: String, content: @Composable RowScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = QuarkColors.TextSecondary, modifier = Modifier.width(88.dp),
            style = MaterialTheme.typography.labelMedium)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
            content = content,
        )
    }
}

/** 「- 数值 +」调节器。到边界时数值不再变化，按钮保持可聚焦，避免遥控器焦点丢失。 */
@Composable
private fun Stepper(
    value: Int,
    unit: String,
    range: IntRange,
    step: Int = 1,
    onChange: (Int) -> Unit,
) {
    SegChip("  -  ", false) { onChange((value - step).coerceIn(range)) }
    Text(
        "$value$unit",
        color = QuarkColors.TextPrimary,
        style = MaterialTheme.typography.labelMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.width(72.dp),
    )
    SegChip("  +  ", false) { onChange((value + step).coerceIn(range)) }
}

@Composable
private fun SegChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    TvSurface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        containerColor = if (selected) QuarkColors.Primary else QuarkColors.SurfaceHover,
        focusedColor = QuarkColors.Primary,
        focusScale = 1f,
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 10.dp, vertical = if (rememberIsTouch()) 10.dp else 5.dp),
            color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}
