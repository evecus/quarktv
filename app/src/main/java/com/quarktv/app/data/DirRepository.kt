package com.quarktv.app.data

import android.content.Context
import com.quarktv.app.quark.QuarkTvClient
import com.quarktv.app.quark.model.QuarkFile
import org.json.JSONArray
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 目录列表缓存（内存 + 磁盘）：有缓存就不请求网盘，减少风控风险。
 * 缓存不过期，靠页面上的「刷新」或设置里的「清除网盘缓存」更新。
 * [list] 会阻塞（网络/磁盘），请在 IO 线程调用。
 */
class DirRepository(context: Context, private val client: QuarkTvClient, suffix: String = "") {

    private val dir = File(context.filesDir, "dir_cache$suffix")
    private val memory = ConcurrentHashMap<String, List<QuarkFile>>()

    // 清缓存后，清之前发出的请求不再写回
    private var generation = 0

    fun list(fid: String, forceRefresh: Boolean = false): List<QuarkFile> {
        if (!forceRefresh) cached(fid)?.let { return it }
        val startedAt = synchronized(this) { generation }
        val files = client.list(fid)
        synchronized(this) {
            if (startedAt == generation) save(fid, files)
        }
        return files
    }

    @Synchronized
    private fun cached(fid: String): List<QuarkFile>? = memory[fid] ?: runCatching {
        val array = JSONArray(File(dir, "$fid.json").readText())
        List(array.length()) { QuarkFile.from(array.getJSONObject(it)) }
    }.getOrNull()?.also { memory[fid] = it }

    /** 空结果不缓存，避免一次异常返回让目录一直显示为空。 */
    private fun save(fid: String, files: List<QuarkFile>) {
        val target = File(dir, "$fid.json")
        if (files.isEmpty()) {
            memory.remove(fid)
            target.delete()
            return
        }
        memory[fid] = files
        runCatching {
            dir.mkdirs()
            val array = JSONArray()
            files.forEach { array.put(it.toJson()) }
            writeAtomically(target, array.toString())
        }
    }

    @Synchronized
    fun clear() {
        generation++
        memory.clear()
        dir.deleteRecursively()
    }
}

/** 先写临时文件再改名，中途被杀不会留下半截内容。 */
internal fun writeAtomically(target: File, text: String) {
    val tmp = File(target.path + ".tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(target)) {
        target.writeText(text)
        tmp.delete()
    }
}
