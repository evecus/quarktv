package com.quarktv.app.quark

/** 接口返回错误后、冷却期内的重试：直接在本地拒绝，不发请求。 */
class QuarkCooldownException(seconds: Long) :
    QuarkException("刚刚请求失败，请 $seconds 秒后再试")

/**
 * 失败退避，减少连续报错时对接口的反复请求。
 *  - 同一个请求连续失败：依次冷却 3 秒、10 秒、30 秒
 *  - 不同请求连续失败 [GLOBAL_LIMIT] 次：全部暂停 60 秒
 * 成功一次即清零。
 */
class Backoff(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {

    private class Failure(val count: Int, val until: Long)

    private val failures = HashMap<String, Failure>()
    private var streak = 0
    private var pausedUntil = 0L

    @Synchronized
    fun check(key: String) {
        val wait = maxOf(failures[key]?.until ?: 0L, pausedUntil) - now()
        if (wait > 0) throw QuarkCooldownException((wait + 999) / 1000)
    }

    @Synchronized
    fun failed(key: String) {
        val count = (failures[key]?.count ?: 0) + 1
        failures[key] = Failure(count, now() + DELAYS[minOf(count, DELAYS.size) - 1])
        if (++streak >= GLOBAL_LIMIT) pausedUntil = now() + GLOBAL_PAUSE
    }

    @Synchronized
    fun succeeded(key: String) {
        failures.remove(key)
        streak = 0
        pausedUntil = 0
    }

    private companion object {
        val DELAYS = longArrayOf(3_000, 10_000, 30_000)
        const val GLOBAL_LIMIT = 5
        const val GLOBAL_PAUSE = 60_000L
    }
}

/**
 * 列表是否还要取下一页。按已取到的条数判断，避免多请求一个空页；
 * 接口没给总数时，本页不满即认为取完。
 */
fun hasMorePages(fetched: Int, total: Long, lastPage: Int, pageSize: Int): Boolean = when {
    lastPage == 0 -> false
    total > 0 -> fetched < total
    else -> lastPage >= pageSize
}
