package com.quarktv.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.quarktv.app.quark.QuarkTvClient
import com.quarktv.app.quark.model.UserProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID

/** 一个已保存的账号。[uid] 是网盘返回的用户 ID，取不到时为空。 */
data class Account(
    val id: String,
    val uid: String,
    val name: String,
    val deviceId: String,
    val accessToken: String,
    val refreshToken: String,
) {
    /** 本地缓存 / 观看记录的文件名后缀。旧版单账号沿用原文件名，升级后数据还在。 */
    val fileSuffix: String get() = if (id == LEGACY_ID) "" else "_$id"

    companion object {
        const val LEGACY_ID = "default"
    }
}

/** 客户端使用的单账号会话：续期得到的 token 只会写回它自己的账号。 */
class TokenSession(
    override val deviceId: String,
    override var accessToken: String = "",
    override var refreshToken: String = "",
    private val onUpdate: (String, String) -> Unit = { _, _ -> },
) : QuarkTvClient.SessionProvider {
    override fun onTokensUpdated(accessToken: String, refreshToken: String) =
        onUpdate(accessToken, refreshToken)
}

private fun newDeviceId(): String {
    val bytes = ByteArray(16)
    SecureRandom().nextBytes(bytes)
    return bytes.joinToString("") { "%02x".format(it) }
}

/** 多账号持久化：账号列表 + 当前账号。 */
class AccountStore(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val keyAccounts = stringPreferencesKey("accounts")
    private val keyCurrent = stringPreferencesKey("current_account")

    private val _accounts = MutableStateFlow<List<Account>>(emptyList())
    val accounts: StateFlow<List<Account>> = _accounts.asStateFlow()

    @Volatile
    var currentId: String = ""
        private set

    val current: Account? get() = find(currentId)

    fun find(id: String): Account? = _accounts.value.firstOrNull { it.id == id }

    /** 启动时同步加载。旧版的单账号登录信息自动转成第一个账号。 */
    fun loadBlocking() = runBlocking {
        val p = context.dataStore.data.first()
        val saved = p[keyAccounts]
        if (saved != null) {
            _accounts.value = decode(saved)
            currentId = p[keyCurrent] ?: ""
        } else {
            val refresh = p[stringPreferencesKey("refresh_token")] ?: ""
            if (refresh.isNotEmpty()) {
                _accounts.value = listOf(
                    Account(
                        id = Account.LEGACY_ID,
                        uid = "",
                        name = "账号1",
                        deviceId = p[stringPreferencesKey("device_id")] ?: newDeviceId(),
                        accessToken = p[stringPreferencesKey("access_token")] ?: "",
                        refreshToken = refresh,
                    ),
                )
                currentId = Account.LEGACY_ID
                persist()
            }
        }
    }

    fun sessionFor(account: Account) = TokenSession(
        account.deviceId, account.accessToken, account.refreshToken,
    ) { access, refresh ->
        change(account.id) { it.copy(accessToken = access, refreshToken = refresh) }
    }

    /** 扫码登录用的临时会话，登录成功后交给 [add] 保存。 */
    fun newSession() = TokenSession(newDeviceId())

    /** 保存扫码得到的账号并设为当前账号；同一个网盘账号重复扫码时只更新登录信息。 */
    @Synchronized
    fun add(session: TokenSession, profile: UserProfile): Account {
        val list = _accounts.value
        val old = list.firstOrNull { profile.uid.isNotEmpty() && it.uid == profile.uid }
        val account = Account(
            id = old?.id ?: UUID.randomUUID().toString(),
            uid = profile.uid,
            name = profile.name.ifEmpty { old?.name ?: nextName() },
            deviceId = session.deviceId,
            accessToken = session.accessToken,
            refreshToken = session.refreshToken,
        )
        _accounts.value = if (old == null) list + account else list.map { if (it.id == old.id) account else it }
        currentId = account.id
        persist()
        return account
    }

    private fun nextName(): String {
        val used = _accounts.value.map { it.name }.toSet()
        return generateSequence(1) { it + 1 }.map { "账号$it" }.first { it !in used }
    }

    fun updateProfile(id: String, profile: UserProfile) = change(id) {
        it.copy(uid = profile.uid.ifEmpty { it.uid }, name = profile.name.ifEmpty { it.name })
    }

    @Synchronized
    fun select(id: String) {
        currentId = id
        persist()
    }

    @Synchronized
    fun remove(id: String) {
        _accounts.update { list -> list.filter { it.id != id } }
        if (currentId == id) currentId = ""
        persist()
    }

    /** 账号已删除时什么也不做，迟到的续期结果不会让它复活。 */
    @Synchronized
    private fun change(id: String, transform: (Account) -> Account) {
        _accounts.update { list -> list.map { if (it.id == id) transform(it) else it } }
        persist()
    }

    private fun persist() {
        scope.launch {
            context.dataStore.edit { p ->
                // 写入时才取快照，多次写入即使乱序执行，落盘的也是最新状态
                p[keyAccounts] = encode(_accounts.value)
                p[keyCurrent] = currentId
                p.remove(stringPreferencesKey("refresh_token"))
                p.remove(stringPreferencesKey("access_token"))
            }
        }
    }

    private fun encode(list: List<Account>): String = JSONArray().apply {
        list.forEach {
            put(
                JSONObject()
                    .put("id", it.id).put("uid", it.uid).put("name", it.name)
                    .put("device_id", it.deviceId)
                    .put("access_token", it.accessToken).put("refresh_token", it.refreshToken),
            )
        }
    }.toString()

    private fun decode(text: String): List<Account> = runCatching {
        val array = JSONArray(text)
        List(array.length()) {
            val o = array.getJSONObject(it)
            Account(
                id = o.getString("id"),
                uid = o.optString("uid"),
                name = o.optString("name"),
                deviceId = o.getString("device_id"),
                accessToken = o.optString("access_token"),
                refreshToken = o.optString("refresh_token"),
            )
        }
    }.getOrDefault(emptyList())
}
