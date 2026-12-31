package com.quarktv.app.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quarktv.app.data.Account
import com.quarktv.app.ui.theme.QuarkColors
import com.quarktv.app.ui.theme.RequestFocus
import com.quarktv.app.ui.theme.TvDialog
import com.quarktv.app.ui.theme.TvSurface
import com.quarktv.app.ui.theme.avoidSystemBars

/** 账号选择页：退出当前账号或登录失效后显示。 */
@Composable
fun AccountPickerScreen(
    accounts: List<Account>,
    message: String,
    onSelect: (Account) -> Unit,
    onAdd: () -> Unit,
    onRemove: (Account) -> Unit,
) {
    val addFocus = remember { FocusRequester() }
    var removing by remember { mutableStateOf<Account?>(null) }
    // 打开时、删除账号后都把焦点放到一个确定的位置
    RequestFocus(addFocus, key = accounts.size)

    Column(
        modifier = Modifier.fillMaxSize().avoidSystemBars().verticalScroll(rememberScrollState()).padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("选择账号", color = QuarkColors.TextPrimary, style = MaterialTheme.typography.headlineSmall)
        if (message.isNotEmpty()) Text(message, color = QuarkColors.TextSecondary)
        accounts.forEach { account ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionButton(account.name, Modifier.width(320.dp)) { onSelect(account) }
                ActionButton("删除") { removing = account }
            }
        }
        ActionButton("扫码添加新账号", Modifier.focusRequester(addFocus), onClick = onAdd)
    }

    removing?.let { account ->
        ConfirmDialog(
            text = "删除「${account.name}」？该账号在本机的观看记录和缓存会一并清除。",
            confirmText = "删除",
            onConfirm = { removing = null; onRemove(account) },
            onDismiss = { removing = null },
        )
    }
}

/** 确认弹窗，默认焦点在「取消」。 */
@Composable
fun ConfirmDialog(text: String, confirmText: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val cancelFocus = remember { FocusRequester() }
    TvDialog(onDismiss = onDismiss) {
        RequestFocus(cancelFocus)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.5f)
                .background(QuarkColors.Surface, RoundedCornerShape(20.dp))
                .border(1.dp, QuarkColors.Divider, RoundedCornerShape(20.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(text, color = QuarkColors.TextPrimary, style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionButton("取消", Modifier.focusRequester(cancelFocus), onClick = onDismiss)
                ActionButton(confirmText, onClick = onConfirm)
            }
        }
    }
}

@Composable
fun ActionButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TvSurface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        containerColor = QuarkColors.SurfaceHover,
        focusedColor = QuarkColors.Primary,
        focusScale = 1f,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            color = QuarkColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
