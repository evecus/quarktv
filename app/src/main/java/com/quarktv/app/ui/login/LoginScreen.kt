package com.quarktv.app.ui.login

import com.quarktv.app.ui.theme.isPhone
import androidx.compose.ui.platform.LocalContext
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.quarktv.app.quark.QuarkTvClient
import com.quarktv.app.quark.model.UserProfile
import com.quarktv.app.ui.theme.QuarkColors
import com.quarktv.app.ui.theme.Screen
import com.quarktv.app.ui.theme.avoidSystemBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 扫码登录页：TV 全屏显示二维码，手机夸克 App 扫码确认。
 * 3s 轮询 code，成功后换取 token 并回调。
 */
@Composable
fun LoginScreen(
    client: QuarkTvClient,
    onLoginSuccess: (UserProfile) -> Unit,
) {
    var qrImage by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("正在获取二维码…") }

    // 手机屏幕矮，缩小二维码和间距，保证整屏放得下、能直接截图
    val context = LocalContext.current
    val phone = remember(context) { context.isPhone() }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching {
                val (qrBase64, queryToken) = client.getLoginQr()
                val pure = qrBase64.substringAfter("base64,", qrBase64)
                val bytes = Base64.decode(pure, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                withContext(Dispatchers.Main) {
                    qrImage = bmp
                    status = "请用手机夸克 App 扫码登录"
                }
                // 轮询：未扫码/未确认时接口报错，视为继续等待
                val deadline = System.currentTimeMillis() + 120_000
                while (System.currentTimeMillis() < deadline) {
                    delay(3_000)
                    val code = runCatching { client.pollLoginCode(queryToken) }.getOrNull()
                    if (!code.isNullOrEmpty()) {
                        withContext(Dispatchers.Main) { status = "登录成功，正在进入…" }
                        client.exchangeToken(code, isRefresh = false)
                        // 账号信息取不到不影响登录
                        val profile = runCatching { client.checkLogin() }.getOrDefault(UserProfile())
                        withContext(Dispatchers.Main) { onLoginSuccess(profile) }
                        return@withContext
                    }
                }
                withContext(Dispatchers.Main) { status = "二维码已过期，请返回后重试" }
            }.onFailure { e ->
                withContext(Dispatchers.Main) { status = "登录失败：${e.message}" }
            }
        }
    }

    Screen(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (phone) 12.dp else 28.dp),
            modifier = Modifier.avoidSystemBars().verticalScroll(rememberScrollState()).padding(if (phone) 16.dp else 48.dp),
        ) {
            // 品牌区：夸克蓝圆点 + 标题
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(QuarkColors.Primary),
                )
                Text(
                    "夸克网盘",
                    modifier = Modifier.padding(start = 14.dp),
                    style = MaterialTheme.typography.displaySmall,
                    color = QuarkColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }

            // 二维码卡片：Surface 底色 + 细描边 + 更大圆角
            Box(
                modifier = Modifier
                    .size(if (phone) 240.dp else 420.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(QuarkColors.Surface)
                    .border(1.dp, QuarkColors.Divider, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = qrImage
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "登录二维码",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(if (phone) 216.dp else 372.dp),
                    )
                } else {
                    CircularProgressIndicator(color = QuarkColors.Primary)
                    Text(
                        "二维码加载中…",
                        color = QuarkColors.TextSecondary,
                        modifier = Modifier.padding(top = 90.dp),
                    )
                }
            }

            Text(
                status,
                color = QuarkColors.TextSecondary,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}
