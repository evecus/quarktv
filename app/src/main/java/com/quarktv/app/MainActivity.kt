package com.quarktv.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import coil.Coil
import coil.ImageLoader
import com.quarktv.app.data.DirRepository
import com.quarktv.app.data.HistoryStore
import com.quarktv.app.data.SessionStore
import com.quarktv.app.danmaku.DanmuSettings
import com.quarktv.app.quark.QuarkTvClient
import com.quarktv.app.ui.theme.ExitConfirm
import com.quarktv.app.ui.theme.QuarkTheme
import com.quarktv.app.ui.theme.Screen
import com.quarktv.app.ui.browser.BrowserScreen
import com.quarktv.app.ui.login.LoginScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    lateinit var session: SessionStore
    lateinit var client: QuarkTvClient
    private lateinit var dirs: DirRepository
    private lateinit var history: HistoryStore

    // true=已登录（验证通过），false=需登录；null=启动校验中
    private var loggedIn by mutableStateOf<Boolean?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = SessionStore(applicationContext)
        session.loadBlocking()
        DanmuSettings.init(applicationContext)
        client = QuarkTvClient(session = session)
        dirs = DirRepository(applicationContext, client)
        history = HistoryStore(applicationContext)
        // 缩略图地址随目录一起缓存，图片下载过一次就用本地的，不按响应头回源
        Coil.setImageLoader(ImageLoader.Builder(applicationContext).respectCacheHeaders(false).build())

        // 首帧直接出 UI（校验中显示空屏），避免黑屏等待
        setContent {
            QuarkTheme {
                Screen {
                    // 放在页面内容之前，各页面自己的返回处理优先
                    ExitConfirm(onExit = { finish() })
                    when (val state = loggedIn) {
                        null -> androidx.compose.foundation.layout.Box {}
                        false -> LoginScreen(
                            client = client,
                            session = session,
                            onLoginSuccess = {
                                // 可能换了账号，旧目录缓存作废
                                dirs.clear()
                                loggedIn = true
                            },
                        )
                        else -> BrowserScreen(
                            client = client,
                            session = session,
                            dirs = dirs,
                            history = history,
                            onLogout = {
                                lifecycleScope.launch(Dispatchers.IO) {
                                    session.logout()
                                    dirs.clear()
                                    history.clear()
                                    withContext(Dispatchers.Main) { loggedIn = false }
                                }
                            },
                        )
                    }
                }
            }
        }

        // 已有 refresh_token 则后台校验；失败（含 token 彻底过期）回登录页
        if (session.loggedIn) {
            lifecycleScope.launch(Dispatchers.IO) {
                val ok = runCatching { client.checkLogin() }.isSuccess
                withContext(Dispatchers.Main) { loggedIn = ok }
            }
        } else {
            loggedIn = false
        }
    }
}
