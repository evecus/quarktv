package com.quarktv.app

import android.content.Context
import com.quarktv.app.ui.theme.fitPhoneDensity
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import coil.Coil
import coil.ImageLoader
import com.quarktv.app.danmaku.DanmuSettings
import com.quarktv.app.data.Account
import com.quarktv.app.data.AccountStore
import com.quarktv.app.data.DirRepository
import com.quarktv.app.data.HistoryStore
import com.quarktv.app.data.SessionStore
import com.quarktv.app.data.TokenSession
import com.quarktv.app.quark.QuarkTvClient
import com.quarktv.app.quark.model.UserProfile
import com.quarktv.app.ui.account.AccountPickerScreen
import com.quarktv.app.ui.browser.BrowserScreen
import com.quarktv.app.ui.login.LoginScreen
import com.quarktv.app.ui.settings.AccountActions
import com.quarktv.app.ui.theme.ExitConfirm
import com.quarktv.app.ui.theme.QuarkColors
import com.quarktv.app.ui.theme.QuarkTheme
import com.quarktv.app.ui.theme.Screen
import com.quarktv.app.ui.theme.avoidSystemBars
import com.quarktv.app.ui.theme.isTouchDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一个账号独占的客户端、目录缓存和观看记录。 */
private class AccountContext(
    val id: String,
    val client: QuarkTvClient,
    val dirs: DirRepository,
    val history: HistoryStore,
)

private sealed class Stage {
    class Loading(val text: String = "") : Stage()
    class Home(val account: AccountContext) : Stage()
    class Picker(val message: String = "") : Stage()

    /** 扫码登录。[back] 为返回键回到的页面，没有任何账号时为 null。 */
    class Login(val session: TokenSession, val back: Stage?) : Stage() {
        val client = QuarkTvClient(session = session)
    }
}

class MainActivity : ComponentActivity() {

    private lateinit var session: SessionStore
    private lateinit var accounts: AccountStore

    // 同一账号只建一份，避免两个实例同时写同一个记录文件
    private val contexts = HashMap<String, AccountContext>()

    private var stage by mutableStateOf<Stage>(Stage.Loading())

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.fitPhoneDensity())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 平板：自己处理系统栏避让，各页面用 avoidSystemBars()，播放页全屏
        if (isTouchDevice()) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
        session = SessionStore(applicationContext)
        session.loadBlocking()
        accounts = AccountStore(applicationContext)
        accounts.loadBlocking()
        DanmuSettings.init(applicationContext.fitPhoneDensity()) // 手机上默认弹幕字号跟着界面缩小
        // 缩略图地址随目录一起缓存，图片下载过一次就用本地的，不按响应头回源
        Coil.setImageLoader(ImageLoader.Builder(applicationContext).respectCacheHeaders(false).build())

        // 首帧直接出 UI（校验中显示空屏），避免黑屏等待
        setContent {
            QuarkTheme {
                Screen {
                    // 放在页面内容之前，各页面自己的返回处理优先
                    ExitConfirm(onExit = { finish() })
                    val list by accounts.accounts.collectAsState()
                    when (val state = stage) {
                        is Stage.Loading -> Box(Modifier.fillMaxSize().avoidSystemBars(), contentAlignment = Alignment.Center) {
                            Text(state.text, color = QuarkColors.TextSecondary)
                        }
                        is Stage.Picker -> AccountPickerScreen(
                            accounts = list,
                            message = state.message,
                            onSelect = { activate(it) },
                            onAdd = { addAccount(back = state) },
                            onRemove = { removeAccount(it) },
                        )
                        is Stage.Login -> key(state) {
                            state.back?.let { back -> BackHandler { stage = back } }
                            LoginScreen(
                                client = state.client,
                                onLoginSuccess = { profile -> onLoggedIn(state.session, profile) },
                            )
                        }
                        is Stage.Home -> key(state.account) {
                            val current = state.account
                            BrowserScreen(
                                client = current.client,
                                session = session,
                                dirs = current.dirs,
                                history = current.history,
                                account = AccountActions(
                                    accounts = list,
                                    currentId = current.id,
                                    onSwitch = { activate(it) },
                                    onAdd = { addAccount(back = state) },
                                    onRemove = { removeAccount(it) },
                                ),
                            )
                        }
                    }
                }
            }
        }

        // 有当前账号则后台校验；失败（含 token 彻底过期）进账号选择页
        val current = accounts.current
        when {
            current != null -> activate(current, loadingText = "")
            accounts.accounts.value.isNotEmpty() -> stage = Stage.Picker()
            else -> addAccount(back = null)
        }
    }

    private fun contextFor(account: Account): AccountContext = contexts.getOrPut(account.id) {
        val client = QuarkTvClient(session = accounts.sessionFor(account))
        AccountContext(
            id = account.id,
            client = client,
            dirs = DirRepository(applicationContext, client, account.fileSuffix),
            history = HistoryStore(applicationContext, account.fileSuffix),
        )
    }

    private fun activate(account: Account, loadingText: String = "正在切换账号…") {
        stage = Stage.Loading(loadingText)
        val target = contextFor(account)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { target.client.checkLogin() } }
            result.onSuccess { profile ->
                accounts.updateProfile(account.id, profile)
                accounts.select(account.id)
                stage = Stage.Home(target)
            }.onFailure {
                // 下次重试时按已保存的登录信息重建客户端
                contexts.remove(account.id)
                stage = Stage.Picker("「${account.name}」登录失败：${it.message}\n可以重试，或扫码重新登录")
            }
        }
    }

    private fun addAccount(back: Stage?) {
        stage = Stage.Login(accounts.newSession(), back)
    }

    private fun onLoggedIn(pending: TokenSession, profile: UserProfile) {
        val account = accounts.add(pending, profile)
        // 重复扫码的账号要用新的登录信息重建
        contexts.remove(account.id)
        stage = Stage.Home(contextFor(account))
    }

    /** 删除账号（含退出当前账号）：本机的记录和缓存一并清除。 */
    private fun removeAccount(account: Account) {
        val target = contextFor(account)
        val wasCurrent = account.id == accounts.currentId
        contexts.remove(account.id)
        accounts.remove(account.id)
        target.history.clear()
        lifecycleScope.launch(Dispatchers.IO) { target.dirs.clear() }
        when {
            accounts.accounts.value.isEmpty() -> addAccount(back = null)
            wasCurrent || stage is Stage.Picker -> stage = Stage.Picker()
        }
    }
}
