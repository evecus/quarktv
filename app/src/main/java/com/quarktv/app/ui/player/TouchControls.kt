package com.quarktv.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.quarktv.app.ui.theme.QuarkColors
import com.quarktv.app.ui.theme.TvSurface

/** 触屏进度条：点按或拖动定位，拖动中只回调 [onScrub]，抬手时回调 [onCommit]。 */
@Composable
internal fun TouchSeekBar(
    fraction: Float,
    onScrub: (Float) -> Unit,
    onCommit: (Float) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrub by rememberUpdatedState(onScrub)
    val commit by rememberUpdatedState(onCommit)
    val cancel by rememberUpdatedState(onCancel)
    BoxWithConstraints(
        modifier = modifier
            // 触摸区域比看到的轨道高，手指好点中
            .height(48.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                    val down = awaitFirstDown()
                    down.consume()
                    var value = at(down.position.x)
                    scrub(value)
                    var committed = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes
                                .firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed()) {
                                change.consume()
                                commit(value)
                                committed = true
                                break
                            }
                            value = at(change.position.x)
                            change.consume()
                            scrub(value)
                        }
                    } finally {
                        if (!committed) cancel()
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.fillMaxWidth().height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.22f)),
        ) {
            Box(
                Modifier.fillMaxWidth(fraction).fillMaxHeight().background(
                    Brush.horizontalGradient(listOf(QuarkColors.Primary, QuarkColors.FocusBorder)),
                ),
            )
        }
        Box(
            Modifier.offset(x = (maxWidth - 20.dp) * fraction)
                .size(20.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/** 画面中央的圆形播放控制按钮。 */
@Composable
internal fun RoundButton(text: String, size: Dp, onClick: () -> Unit) {
    TvSurface(
        onClick = onClick,
        modifier = Modifier.size(size),
        shape = CircleShape,
        containerColor = Color(0x99111318),
        focusedColor = QuarkColors.Primary,
    ) {
        Text(
            text,
            modifier = Modifier.align(Alignment.Center),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
