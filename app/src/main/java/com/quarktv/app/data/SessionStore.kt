package com.quarktv.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

internal val Context.dataStore by preferencesDataStore(name = "quarktv")

/** 偏好设置持久化（所有账号共用）。登录信息见 [AccountStore]。 */
class SessionStore(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // 偏好
    var linkMethod: String = "streaming"   // streaming 转码流（默认，绕开下载限速）/ download 原画
    var preferredResolution: String = ""   // 空=自动；low/normal/high/super/2k/4k

    private val keyLinkMethod = stringPreferencesKey("link_method")
    private val keyResolution = stringPreferencesKey("resolution")

    /** 启动时同步加载（仅启动一次的阻塞读取） */
    fun loadBlocking() = runBlocking {
        val p = context.dataStore.data.first()
        linkMethod = p[keyLinkMethod] ?: "streaming"
        preferredResolution = p[keyResolution] ?: ""
        Unit
    }

    private fun persistRaw(key: String, value: String) {
        scope.launch {
            context.dataStore.edit {
                it[stringPreferencesKey(key)] = value
            }
        }
    }

    fun saveLinkMethod(value: String) {
        linkMethod = value
        persistRaw("link_method", value)
    }

    fun savePreferredResolution(value: String) {
        preferredResolution = value
        persistRaw("resolution", value)
    }
}
