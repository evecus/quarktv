package com.quarktv.app.data

import android.content.Context
import com.quarktv.app.quark.model.QuarkFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** 一条观看记录。[folderName] 供弹幕云搜预填，根目录下的视频为空串。 */
data class HistoryItem(
    val file: QuarkFile,
    val folderName: String,
    val positionMs: Long,
    val durationMs: Long,
    val watchedAt: Long,
)

/** 续播起点：刚开头或已经看到结尾的从头播。 */
fun resumePosition(positionMs: Long, durationMs: Long): Long {
    if (positionMs < 5_000) return 0
    if (durationMs > 0 && positionMs >= durationMs - maxOf(15_000L, durationMs * 3 / 100)) return 0
    return positionMs
}

/** 本机观看记录，最近观看的排最前，最多保留 [MAX_ITEMS] 条。 */
class HistoryStore(context: Context, suffix: String = "") {

    private val target = File(context.filesDir, "watch_history$suffix.json")
    private val writer = Executors.newSingleThreadExecutor()
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<HistoryItem>> = _items.asStateFlow()

    fun find(fid: String): HistoryItem? = _items.value.firstOrNull { it.file.fid == fid }

    /** 开始观看：记录置顶，保留已有进度。 */
    @Synchronized
    fun touch(file: QuarkFile, folderName: String) {
        val old = find(file.fid)
        val item = HistoryItem(
            file = file,
            folderName = folderName,
            positionMs = old?.positionMs ?: 0,
            durationMs = old?.durationMs ?: (file.duration * 1000),
            watchedAt = System.currentTimeMillis(),
        )
        update((listOf(item) + _items.value.filter { it.file.fid != file.fid }).take(MAX_ITEMS))
    }

    @Synchronized
    fun updateProgress(fid: String, positionMs: Long, durationMs: Long) {
        val old = find(fid) ?: return
        if (old.positionMs == positionMs && old.durationMs == durationMs) return
        update(_items.value.map {
            if (it.file.fid == fid) it.copy(positionMs = positionMs, durationMs = durationMs) else it
        })
    }

    @Synchronized
    fun clear() = update(emptyList())

    private fun update(list: List<HistoryItem>) {
        _items.value = list
        writer.execute {
            runCatching {
                val array = JSONArray()
                list.forEach {
                    array.put(
                        JSONObject()
                            .put("file", it.file.toJson())
                            .put("folder", it.folderName)
                            .put("position", it.positionMs)
                            .put("duration", it.durationMs)
                            .put("watched_at", it.watchedAt),
                    )
                }
                writeAtomically(target, array.toString())
            }
        }
    }

    private fun load(): List<HistoryItem> = runCatching {
        val array = JSONArray(target.readText())
        List(array.length()) {
            val o = array.getJSONObject(it)
            HistoryItem(
                file = QuarkFile.from(o.getJSONObject("file")),
                folderName = o.optString("folder"),
                positionMs = o.optLong("position"),
                durationMs = o.optLong("duration"),
                watchedAt = o.optLong("watched_at"),
            )
        }
    }.getOrDefault(emptyList())

    private companion object {
        const val MAX_ITEMS = 100
    }
}
