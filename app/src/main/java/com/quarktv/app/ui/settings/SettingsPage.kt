package com.quarktv.app.ui.settings

import android.widget.Toast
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.quarktv.app.danmaku.DanmuSettingsPanel
import com.quarktv.app.data.Account
import com.quarktv.app.data.SessionStore
import com.quarktv.app.ui.account.ActionButton
import com.quarktv.app.ui.account.ConfirmDialog
import com.quarktv.app.ui.theme.PanelTitle
import com.quarktv.app.ui.theme.QuarkColors
import com.quarktv.app.ui.theme.RequestFocus
import com.quarktv.app.ui.theme.TvDialog
import com.quarktv.app.ui.theme.TvSurface
import com.quarktv.app.ui.theme.rememberIsTouch
import com.quarktv.app.ui.theme.requestFocusWhenReady
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设置页需要的账号数据和操作。 */
class AccountActions(
    val accounts: List<Account>,
    val currentId: String,
    val onSwitch: (Account) -> Unit,
    val onAdd: () -> Unit,
    /** 删除账号；传入当前账号即退出登录 */
    val onRemove: (Account) -> Unit,
)

/** 设置页：播放方式、清晰度、弹幕、清除缓存/记录、账号管理。 */
@OptIn(ExperimentalCoilApi::class)
@Composable
fun SettingsPage(
    session: SessionStore,
    onClearCache: () -> Unit,
    onClearHistory: () -> Unit,
    account: AccountActions,
) {
    var linkMethod by remember { mutableStateOf(session.linkMethod) }
    var resolution by remember { mutableStateOf(session.preferredResolution) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Account?>(null) }
    val addFocus = remember { FocusRequester() }
    val resolutions = listOf(
        "" to "自动", "low" to "流畅", "normal" to "标清",
        "high" to "高清", "super" to "超清", "2k" to "2K", "4k" to "4K",
    )
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PanelTitle("播放设置")

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("播放方式", color = QuarkColors.TextSecondary,
                modifier = Modifier.width(120.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(
                    text = "转码流（推荐）",
                    selected = linkMethod == "streaming",
                    onClick = {
                        linkMethod = "streaming"
                        session.saveLinkMethod(linkMethod)
                    },
                )
                Chip(
                    text = "原画直链",
                    selected = linkMethod == "download",
                    onClick = {
                        linkMethod = "download"
                        session.saveLinkMethod(linkMethod)
                    },
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("清晰度", color = QuarkColors.TextSecondary,
                modifier = Modifier.width(120.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                resolutions.forEach { (value, label) ->
                    Chip(
                        text = label,
                        selected = resolution == value,
                        onClick = {
                            resolution = value
                            session.savePreferredResolution(value)
                        },
                    )
                }
            }
        }

        DanmuSettingsPanel()

        PanelTitle("数据")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionButton("清除网盘缓存") {
                onClearCache()
                // 缩略图缓存一并清掉
                scope.launch {
                    withContext(Dispatchers.IO) {
                        context.imageLoader.memoryCache?.clear()
                        context.imageLoader.diskCache?.clear()
                    }
                    toast("网盘缓存已清除")
                }
            }
            ActionButton("清除观看记录") { confirmClearHistory = true }
        }

        PanelTitle("账号管理")
        account.accounts.forEach { item ->
            val current = item.id == account.currentId
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    item.name,
                    color = QuarkColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(240.dp),
                )
                if (current) {
                    ActionButton("退出当前账号") { removing = item }
                } else {
                    ActionButton("切换") { account.onSwitch(item) }
                    ActionButton("删除") { removing = item }
                }
            }
        }
        ActionButton("扫码添加新账号", Modifier.focusRequester(addFocus), onClick = account.onAdd)
    }

    removing?.let { item ->
        val current = item.id == account.currentId
        val action = if (current) "退出" else "删除"
        ConfirmDialog(
            text = "$action「${item.name}」？该账号在本机的观看记录和缓存会一并清除。",
            confirmText = action,
            onConfirm = {
                removing = null
                account.onRemove(item)
                // 删掉的那一行带走了焦点，挪到添加按钮上
                if (!current) scope.launch { requestFocusWhenReady(addFocus) }
            },
            onDismiss = { removing = null },
        )
    }

    if (confirmClearHistory) {
        val cancelFocus = remember { FocusRequester() }
        TvDialog(onDismiss = { confirmClearHistory = false }) {
            RequestFocus(cancelFocus)
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.5f)
                    .background(QuarkColors.Surface, RoundedCornerShape(20.dp))
                    .border(1.dp, QuarkColors.Divider, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("清除全部观看记录和播放进度？", color = QuarkColors.TextPrimary,
                    style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionButton("取消", Modifier.focusRequester(cancelFocus)) {
                        confirmClearHistory = false
                    }
                    ActionButton("清除") {
                        onClearHistory()
                        confirmClearHistory = false
                        toast("观看记录已清除")
                    }
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    TvSurface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        containerColor = if (selected) QuarkColors.Primary else QuarkColors.SurfaceHover,
        focusedColor = QuarkColors.Primary,
        focusScale = 1f,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = if (rememberIsTouch()) 11.dp else 6.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
