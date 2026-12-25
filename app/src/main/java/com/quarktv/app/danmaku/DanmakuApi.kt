package com.quarktv.app.danmaku

import com.api.danmaku.DanmakuCandidate
import com.api.danmaku.DanmakuComment
import com.api.danmaku.DanmakuEpisodeLink
import com.api.danmaku.DanmakuFetchRequest
import com.api.danmaku.DanmakuService
import com.api.danmaku.MediaType
import com.api.danmaku.scoreCandidate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** 云搜候选弹幕结果。 */
class DanmuSearchResult(
    val name: String,
    val url: String,
    /** true=内置接口条目（url 指向 comment JSON，需再转 XML）；false=自定义接口直接返回的弹幕地址。 */
    val builtIn: Boolean = false,
    /** 内置弹幕库候选 ID；非空时由 com.api.danmaku 直接抓取弹幕，[url] 可为空。 */
    val candidateId: String? = null,
    /** 内置弹幕库抓取时使用的片名 / 集数信息。 */
    val title: String = "",
    val episode: Int = 1,
    val episodeTitle: String = "",
    /** 内置弹幕库的具体分集链接；非空时直接抓取该集弹幕。 */
    val episodeUrl: String = "",
)

/** 云搜结果包装：区分“成功（可能为空列表）”与“失败”。 */
class DanmuSearchListResult private constructor(
    val results: List<DanmuSearchResult>,
    val error: String,
) {
    val isError: Boolean get() = error.isNotEmpty()
    companion object {
        fun ok(results: List<DanmuSearchResult>) = DanmuSearchListResult(results, "")
        fun error(error: String) = DanmuSearchListResult(emptyList(), error)
    }
}

/**
 * 弹幕搜索 API（对齐 ubox DanmakuApi）。
 *   - 内置弹幕库 com.github.aazz77.danmaku-kotlin:danmaku (com.api.danmaku)：
 *     腾讯/爱奇艺/优酷/芒果/B站五平台候选搜索、分集匹配与弹幕抓取，结果转 bilibili XML
 *     交给既有加载/渲染链路，不再依赖外部 HTTP 弹幕服务；
 *   - 自定义接口：支持 {name}/{episode} 占位 GET，或 POST name/episode 表单，
 *     也兼容旧的 echo-danmaku 服务地址（search/episodes → comment JSON → XML）；
 *   - 云搜 searchList：返回候选列表供用户手动选择（内置库展开作品全部分集）。
 */
object DanmakuApi {

    /** 内置弹幕库标识：不再依赖外部 HTTP 弹幕服务。 */
    const val BUILTIN_API = "builtin:com.api.danmaku"
    private const val LIBRARY_REQUEST_KEY = "quarktv"
    private val builtinService = DanmakuService()

    private const val MAX_RETRY = 2
    private const val RETRY_BASE_DELAY_MS = 1500L
    private const val QUERY_NUMBER = 0
    private const val QUERY_EMPTY = 1

    @Volatile
    private var searchSeq = 0

    fun cancel() {
        searchSeq++
        builtinService.cancel(LIBRARY_REQUEST_KEY)
    }

    private fun isBuiltinLibrary(url: String): Boolean = url.trim() == BUILTIN_API

    /** 当前生效的弹幕接口地址：自定义 > 内置。 */
    fun getApiUrl(): String {
        val custom = DanmuSettings.customApi.trim()
        return custom.ifEmpty { BUILTIN_API }
    }

    private fun hasPlaceholder(url: String) =
        url.contains("{name}") || url.contains("{episode}")

    private fun isDanmakuSearchApi(url: String): Boolean {
        var u = url.trim()
        while (u.endsWith("/")) u = u.dropLast(1)
        return u.endsWith("/danmaku")
    }

    private fun normalizeBaseUrl(url: String): String {
        var u = url.trim()
        while (u.endsWith("/")) u = u.dropLast(1)
        if (u.endsWith("/87654321")) u = u.dropLast("/87654321".length)
        return u
    }

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")

    /** 自动搜索弹幕：返回弹幕内容（bilibili XML 或可下载地址），失败返回 null。 */
    suspend fun search(name: String, episode: String): String? {
        val apiUrl = getApiUrl()
        if (apiUrl.isEmpty()) return null
        val seq = ++searchSeq
        return try {
            if (isBuiltinLibrary(apiUrl)) {
                return searchBuiltinLibrary(name, episode, seq)
            }
            if (hasPlaceholder(apiUrl)) {
                val url = apiUrl.replace("{name}", encode(name)).replace("{episode}", encode(episode))
                val body = DanmuHttp.getText(url) ?: return null
                if (seq != searchSeq) return null
                parseUrl(body).ifEmpty { null }
            } else if (isDanmakuSearchApi(apiUrl)) {
                val body = DanmuHttp.postForm(apiUrl, mapOf("name" to name, "episode" to episode)) ?: return null
                if (seq != searchSeq) return null
                parseUrl(body).ifEmpty { null }
            } else {
                searchBuiltin(apiUrl, name, episode, seq)
            }
        } catch (_: Exception) {
            null
        }
    }

    // ---------------- 内置弹幕库 (com.api.danmaku / JitPack) ----------------

    /** 由内置弹幕库自动搜索候选、匹配分集并抓取弹幕, 转成 bilibili XML 交给既有加载链路。 */
    private suspend fun searchBuiltinLibrary(rawName: String, rawEpisode: String, seq: Int): String? {
        val (title, year) = cleanSearchTitle(rawName)
        if (title.isEmpty()) return null
        val episode = rawEpisode.trim()
        val result = builtinService.fetch(buildLibraryRequest(title, year, rawName, episode))
        if (seq != searchSeq) return null
        return commentsToXml(result.comments).ifEmpty { null }
    }

    /**
     * 云搜展开作品下的全部分集: 先按片名搜索多平台候选作品, 再并发拉取每个作品的分集列表,
     * 产出「平台 · 片名 · 分集」集级条目。
     */
    private suspend fun searchListBuiltinLibrary(rawName: String, rawEpisode: String): DanmuSearchListResult {
        val (title, year) = cleanSearchTitle(rawName)
        if (title.isEmpty()) return DanmuSearchListResult.ok(emptyList())
        val type = guessMediaType(title, rawEpisode)
        val candidates = builtinService.searchCandidates(title, type = type)
        val ranked = candidates.mapNotNull { cand ->
            val score = scoreCandidate(cand, title, emptyList(), year, type, null)
            if (score < 0) null else score to cand
        }.sortedWith(
            compareByDescending<Pair<Int, DanmakuCandidate>> { it.first }
                .thenBy { it.second.platform.ordinal }
        ).map { it.second }

        val seen = HashSet<String>()
        val topCandidates = ranked.filter { seen.add(it.id) }.take(3)
        val results = coroutineScope {
            topCandidates.map { cand ->
                async {
                    val links = try {
                        withTimeout(8000) { builtinService.getEpisodes(cand) }
                    } catch (_: Exception) {
                        emptyList()
                    }
                    val prefix = buildString {
                        append(cand.platform.label)
                        append(" · ")
                        append(cand.title)
                        cand.year?.let { append(" ($it)") }
                    }
                    // 分集列表为空时至少保留作品本身 (电影/单集特殊情形)。
                    val effective = links.ifEmpty { listOf(DanmakuEpisodeLink(1, "", "")) }
                    effective.mapIndexed { idx, link ->
                        val epNo = link.number ?: (idx + 1)
                        val epTitle = link.title.ifEmpty { "第${epNo}集" }
                        DanmuSearchResult(
                            name = "$prefix · $epTitle",
                            url = "",
                            builtIn = true,
                            candidateId = cand.id,
                            title = title,
                            episode = epNo,
                            episodeTitle = epTitle,
                            episodeUrl = link.url,
                        )
                    }
                }
            }.awaitAll().flatten()
        }
        return DanmuSearchListResult.ok(results)
    }

    private fun buildLibraryRequest(
        title: String,
        year: Int?,
        rawName: String,
        episode: String,
        candidateId: String? = null,
    ): DanmakuFetchRequest = DanmakuFetchRequest(
        title = title,
        episode = extractNumber(episode).takeIf { it > 0 } ?: 1,
        year = year,
        type = guessMediaType(title, episode),
        episodeTitle = episode,
        keyword = cleanSearchTitle(rawName).first.ifEmpty { title },
        candidateId = candidateId,
        requestKey = LIBRARY_REQUEST_KEY,
    )

    /** 从片名中剥离年份与集数后缀, 保留季名, 供库按片名匹配候选。 */
    private fun cleanSearchTitle(raw: String): Pair<String, Int?> {
        var name = raw.trim()
        val year = Regex("(?:^|\\s)((?:19|20)\\d{2})(?:\\s|$)").find(name)
            ?.groupValues?.get(1)?.toIntOrNull()
        if (year != null) name = name.replace(Regex("(?:^|\\s)${year}(?:\\s|$)"), " ")
        name = name.replace(
            Regex("(?:第\\s*0*\\d+\\s*[集话回期]|\\bEP\\s*0*\\d+\\b|\\bE\\s*0*\\d+\\b)\\s*$", RegexOption.IGNORE_CASE),
            "",
        )
        return name.trim().trim(' ', '-', '_', '·') to year
    }

    private fun guessMediaType(title: String, episode: String): MediaType? = when {
        title.contains("综艺") || episode.contains("综艺") -> MediaType.VARIETY
        title.contains("动画") || title.contains("动漫") || title.contains("番剧") -> MediaType.ANIME
        title.contains("纪录") -> MediaType.DOC
        title.contains("电影") -> MediaType.MOVIE
        episode.contains("第") && episode.contains("集") -> MediaType.TV
        else -> null
    }

    /** 内置库的结构化弹幕 → bilibili XML (mode/color 与 DanmakuFlameMaster 一致)。 */
    private fun commentsToXml(comments: List<DanmakuComment>): String {
        if (comments.isEmpty()) return ""
        return buildString(comments.size * 64 + 8) {
            append("<i>")
            for (c in comments) {
                append("<d p=\"")
                append(String.format(Locale.US, "%.3f", c.time))
                append(',')
                append(c.mode)
                append(",25,")
                append(c.color and 0x00FFFFFF)
                append("\">")
                append(escapeXml(c.text))
                append("</d>")
            }
            append("</i>")
        }
    }

    private suspend fun searchBuiltin(apiUrl: String, rawName: String, rawEpisode: String, seq: Int): String? {
        val base = normalizeBaseUrl(apiUrl)
        val name = rawName
        val episode = rawEpisode
        var queryMode = QUERY_NUMBER
        while (true) {
            val epQuery = episodeQuery(episode, queryMode)
            val url = "$base/api/v2/search/episodes?anime=${encode(name)}" +
                if (epQuery.isEmpty()) "" else "&episode=${encode(epQuery)}"
            val body = try { getWithRetry(url) } catch (_: Exception) { null }
            if (seq != searchSeq) return null
            if (body != null) {
                val match = findEpisodeFromSearchEpisodes(body, episode)
                if (match != null && match.id.isNotEmpty()) return loadBuiltinComment(base, match.id, seq)
                if (isSearchEpisodesMovieResult(body)) return null
            }
            val next = nextQueryMode(episode, queryMode)
            if (next < 0) break
            queryMode = next
        }
        // 兜底：search/anime → bangumi
        try {
            val body = getWithRetry("$base/api/v2/search/anime?keyword=${encode(name)}")
            if (seq != searchSeq) return null
            val animeId = findAnimeId(body)
            if (animeId.isEmpty()) return null
            val bangumi = getWithRetry("$base/api/v2/bangumi/$animeId")
            if (seq != searchSeq) return null
            val match = findEpisode(bangumi, episode)
            if (match != null && match.id.isNotEmpty()) return loadBuiltinComment(base, match.id, seq)
        } catch (_: Exception) {
        }
        return null
    }

    private suspend fun loadBuiltinComment(base: String, episodeId: String, seq: Int): String? = try {
        val body = getWithRetry("$base/api/v2/comment/$episodeId?format=json")
        if (seq != searchSeq) null else commentJsonToXml(body).ifEmpty { null }
    } catch (_: Exception) {
        null
    }

    /** 云搜：返回候选弹幕列表。 */
    suspend fun searchList(name: String, episode: String): DanmuSearchListResult {
        val apiUrl = getApiUrl()
        if (apiUrl.isEmpty()) return DanmuSearchListResult.error("弹幕搜索接口为空")
        return try {
            if (isBuiltinLibrary(apiUrl)) {
                return searchListBuiltinLibrary(name, episode)
            }
            if (!hasPlaceholder(apiUrl) && !isDanmakuSearchApi(apiUrl)) {
                val base = normalizeBaseUrl(apiUrl)
                val body = getWithRetry("$base/api/v2/search/episodes?anime=${encode(name)}")
                return DanmuSearchListResult.ok(parseBuiltinSearchList(body, base))
            }
            val body: String = if (hasPlaceholder(apiUrl)) {
                val url = apiUrl.replace("{name}", encode(name)).replace("{episode}", encode(episode))
                DanmuHttp.getText(url) ?: throw IllegalStateException("HTTP error")
            } else {
                DanmuHttp.postForm(apiUrl, mapOf("name" to name, "episode" to episode))
                    ?: throw IllegalStateException("HTTP error")
            }
            DanmuSearchListResult.ok(parseSearchList(body))
        } catch (e: Exception) {
            DanmuSearchListResult.error(e.message?.takeIf { it.isNotEmpty() } ?: "弹幕搜索失败")
        }
    }

    /** 加载云搜选中条目：内置库候选按 candidateId 抓取，旧内置条目取 comment JSON，自定义条目即地址。 */
    suspend fun loadSearchResult(result: DanmuSearchResult): String {
        if (result.candidateId != null) {
            return try {
                val (title, year) = cleanSearchTitle(result.title.ifEmpty { result.name })
                val epTitle = result.episodeTitle.ifEmpty { "第${result.episode}集" }
                val req = buildLibraryRequest(title, year, result.title.ifEmpty { result.name }, epTitle)
                    .copy(
                        episode = result.episode,
                        episodeTitle = epTitle,
                        candidateId = result.candidateId,
                        episodeUrl = result.episodeUrl.ifEmpty { null },
                    )
                commentsToXml(builtinService.fetch(req).comments)
            } catch (_: Exception) {
                ""
            }
        }
        if (result.url.trim().isEmpty()) return ""
        if (!result.builtIn) return result.url
        return try { commentJsonToXml(getWithRetry(result.url)) } catch (_: Exception) { "" }
    }

    // ---------------- HTTP（带重试） ----------------

    private suspend fun getWithRetry(url: String): String {
        var retry = 0
        while (true) {
            try {
                return DanmuHttp.getText(url) ?: throw IllegalStateException("HTTP error")
            } catch (e: Exception) {
                if (retry >= MAX_RETRY) throw e
                delay(RETRY_BASE_DELAY_MS * (retry + 1))
                retry++
            }
        }
    }

    // ---------------- 响应解析 ----------------

    private fun parseUrl(body: String): String {
        val text = body.trim()
        if (text.isEmpty()) return ""
        if (text.startsWith("[")) {
            return try {
                val array = JSONArray(text)
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val url = optStr(item, "url")?.trim()
                    if (!url.isNullOrEmpty()) return url
                }
                ""
            } catch (_: Exception) { "" }
        }
        if (text.startsWith("{")) {
            return try { optStr(JSONObject(text), "url").orEmpty().trim() } catch (_: Exception) { "" }
        }
        if (text.startsWith("http") || text.startsWith("file")) return text
        return ""
    }

    private fun parseSearchList(body: String): List<DanmuSearchResult> {
        val results = mutableListOf<DanmuSearchResult>()
        val text = body.trim()
        if (text.isEmpty()) return results
        try {
            if (text.startsWith("[")) { appendSearchResults(results, JSONArray(text)); return results }
            if (!text.startsWith("{")) return results
            val obj = JSONObject(text)
            when (val items = obj.opt("data") ?: obj.opt("list") ?: obj.opt("results")) {
                is JSONArray -> { appendSearchResults(results, items); return results }
            }
            val url = optStr(obj, "url")?.trim()
            if (!url.isNullOrEmpty()) {
                results.add(DanmuSearchResult(firstStr(obj, listOf("name", "title")), url))
            }
        } catch (_: Exception) {
        }
        return results
    }

    private fun appendSearchResults(results: MutableList<DanmuSearchResult>, items: JSONArray) {
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val url = optStr(item, "url")?.trim()
            if (url.isNullOrEmpty()) continue
            results.add(DanmuSearchResult(firstStr(item, listOf("name", "title", "episode", "vod_name")), url))
        }
    }

    private fun parseBuiltinSearchList(body: String, base: String): List<DanmuSearchResult> {
        val results = mutableListOf<DanmuSearchResult>()
        if (body.trim().isEmpty()) return results
        try {
            val obj = JSONObject(body)
            // 对齐原版：search/episodes 只返回 animes，不再解析顶层 episodes。
            // 顶层与 animes 同时存在时同一批分集会被解析两遍（一遍带平台、一遍不带），
            // 造成列表「有些有平台名、有些没有」。只认 animes 保证每项都带 animeTitle。
            for (key in listOf("animes", "anime", "data")) appendBuiltinAnimeResults(results, base, obj.opt(key))
        } catch (_: Exception) {
        }
        return results
    }

    private fun appendBuiltinAnimeResults(results: MutableList<DanmuSearchResult>, base: String, animes: Any?) {
        if (animes !is JSONArray) return
        for (i in 0 until animes.length()) {
            val anime = animes.optJSONObject(i) ?: continue
            val animeName = firstStr(anime, listOf("animeTitle", "title", "name"))
            appendBuiltinResults(results, base, anime, animeName)
            (anime.opt("bangumi") as? JSONObject)?.let { appendBuiltinResults(results, base, it, animeName) }
        }
    }

    private fun appendBuiltinResults(
        results: MutableList<DanmuSearchResult>, base: String, obj: JSONObject, animeName: String,
    ) {
        val episodes = obj.opt("episodes") as? JSONArray ?: return
        for (i in 0 until episodes.length()) {
            val ep = episodes.optJSONObject(i) ?: continue
            val id = firstStr(ep, listOf("episodeId", "id"))
            if (id.isEmpty()) continue
            val epName = firstStr(ep, listOf("episodeTitle", "title", "name"))
            var name = if (animeName.isEmpty()) epName else "$animeName $epName"
            if (name.trim().isEmpty()) name = id
            results.add(DanmuSearchResult(name, "$base/api/v2/comment/$id?format=json", builtIn = true))
        }
    }

    private fun findAnimeId(body: String): String = try {
        val obj = JSONObject(body)
        val array = obj.opt("animes") ?: obj.opt("anime") ?: obj.opt("data")
        if (array is JSONArray && array.length() > 0) {
            array.optJSONObject(0)?.let { firstStr(it, listOf("animeId", "id")) } ?: ""
        } else ""
    } catch (_: Exception) { "" }

    private fun findEpisodeFromSearchEpisodes(body: String, episode: String): EpisodeMatch? =
        findEpisode(body, episode, allowMovieFallback = false) ?: findMovieFallback(body, episode)

    private fun isSearchEpisodesMovieResult(body: String): Boolean = try {
        val obj = JSONObject(body)
        val animes = obj.opt("animes") ?: obj.opt("anime") ?: obj.opt("data")
        if (animes !is JSONArray) false
        else (0 until animes.length()).any { i ->
            val anime = animes.optJSONObject(i)
            anime != null && isMovieType(anime) && anime.has("episodes")
        }
    } catch (_: Exception) { false }

    private fun findEpisode(body: String, episode: String, allowMovieFallback: Boolean = true): EpisodeMatch? {
        return try {
            val obj = JSONObject(body)
            val episodeList = findEpisodeList(obj) ?: return null
            if (episodeList.episodes.isEmpty()) return null
            val targetNumber = extractNumber(episode)
            var first: EpisodeMatch? = null
            var firstMandarin: EpisodeMatch? = null
            for (item in episodeList.episodes) {
                val id = firstStr(item, listOf("episodeId", "id"))
                if (id.isEmpty()) continue
                val title = firstStr(item, listOf("episodeTitle", "title", "name"))
                val number = parseEpisodeNumber(firstStr(item, listOf("episodeNumber", "number", "sort")))
                val match = EpisodeMatch(id, title, number)
                if (first == null) first = match
                if (firstMandarin == null && isMandarinTitle(title)) firstMandarin = match
                if (episode.isNotEmpty() && title.isNotEmpty() && title.contains(episode)) return match
                if (targetNumber > 0 && number == targetNumber) return match
                if (targetNumber > 0 && extractNumber(title) == targetNumber) return match
            }
            if (episode.isEmpty()) return first
            if (allowMovieFallback && episodeList.isMovie) firstMandarin ?: first else null
        } catch (_: Exception) { null }
    }

    private fun findEpisodeList(obj: JSONObject): EpisodeList? {
        (obj.opt("episodes") as? JSONArray)?.let { return EpisodeList(it.toMapList(), isMovieType(obj)) }
        (obj.opt("bangumi") as? JSONObject)?.let { bangumi ->
            (bangumi.opt("episodes") as? JSONArray)?.let { return EpisodeList(it.toMapList(), isMovieType(bangumi)) }
        }
        val animes = obj.opt("animes") ?: obj.opt("anime") ?: obj.opt("data")
        if (animes is JSONArray) {
            for (i in 0 until animes.length()) {
                val anime = animes.optJSONObject(i) ?: continue
                (anime.opt("episodes") as? JSONArray)?.let { if (it.length() > 0) return EpisodeList(it.toMapList(), isMovieType(anime)) }
            }
        }
        return null
    }

    private fun JSONArray.toMapList(): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        for (i in 0 until length()) (opt(i) as? JSONObject)?.let { out.add(it) }
        return out
    }

    private fun findMovieFallback(body: String, episode: String): EpisodeMatch? {
        return try {
            val obj = JSONObject(body)
            val animes = obj.opt("animes") ?: obj.opt("anime") ?: obj.opt("data")
            if (animes !is JSONArray) return null
            val preferCantonese = episode.contains("粤语")
            var firstMovie: EpisodeMatch? = null
            for (i in 0 until animes.length()) {
                val anime = animes.optJSONObject(i) ?: continue
                if (!isMovieType(anime)) continue
                val episodes = anime.opt("episodes") as? JSONArray ?: continue
                for (j in 0 until episodes.length()) {
                    val ep = episodes.optJSONObject(j) ?: continue
                    val id = firstStr(ep, listOf("episodeId", "id"))
                    if (id.isEmpty()) continue
                    val title = firstStr(ep, listOf("episodeTitle", "title", "name"))
                    val match = EpisodeMatch(id, title, parseEpisodeNumber(firstStr(ep, listOf("episodeNumber", "number", "sort"))))
                    if (firstMovie == null) firstMovie = match
                    val preferred = if (preferCantonese) title.contains("粤语") else isMandarinTitle(title)
                    if (preferred) return match
                }
            }
            firstMovie
        } catch (_: Exception) { null }
    }

    private fun isMovieType(obj: JSONObject): Boolean {
        val type = optStr(obj, "type") ?: optStr(obj, "typeDescription")
        if (type == "电影") return true
        (obj.opt("bangumi") as? JSONObject)?.let { if (optStr(it, "type") == "电影") return true }
        val animes = obj.opt("animes") ?: obj.opt("anime") ?: obj.opt("data")
        if (animes is JSONArray) {
            for (i in 0 until animes.length()) {
                val anime = animes.optJSONObject(i)
                if (anime != null && optStr(anime, "type") == "电影") return true
            }
        }
        return false
    }

    private fun isMandarinTitle(title: String) =
        title.isNotEmpty() && (title.contains("国语") || title.contains("普通话"))

    private fun episodeQuery(episode: String, queryMode: Int): String {
        if (queryMode == QUERY_EMPTY) return ""
        val number = extractNumber(episode)
        return if (number > 0) "$number" else ""
    }

    private fun nextQueryMode(episode: String, queryMode: Int): Int =
        if (queryMode == QUERY_NUMBER && episodeQuery(episode, QUERY_NUMBER).isNotEmpty()) QUERY_EMPTY else -1

    private fun parseEpisodeNumber(value: String): Int {
        if (value.isEmpty()) return -1
        value.toDoubleOrNull()?.let { return it.toInt() }
        return extractNumber(value)
    }

    private fun extractNumber(text: String): Int {
        val digits = text.filter { it.isDigit() }
        if (digits.isEmpty()) return -1
        return digits.toIntOrNull() ?: -1
    }

    private fun firstStr(obj: JSONObject, keys: List<String>): String {
        for (key in keys) {
            val value = optStr(obj, key)
            if (!value.isNullOrEmpty()) return value
        }
        return ""
    }

    /** org.json 语义对齐：键缺失或 JSON null 返回 null（避免 "null" 字面量）。 */
    private fun optStr(obj: JSONObject?, key: String): String? {
        if (obj == null) return null
        val v = obj.opt(key)
        if (v == null || v === JSONObject.NULL) return null
        return v.toString()
    }

    // ---------------- comment JSON → bilibili XML ----------------

    /** 将内置接口的 comment JSON ({comments: [{p, m}]}) 转为 bilibili XML。 */
    fun commentJsonToXml(body: String): String {
        if (body.trim().isEmpty()) return ""
        return try {
            val obj = JSONObject(body)
            val comments = obj.opt("comments") ?: obj.opt("data")
            if (comments !is JSONArray || comments.length() == 0) return ""
            val sb = StringBuilder("<i>")
            for (i in 0 until comments.length()) {
                val item = comments.optJSONObject(i) ?: continue
                var param = optStr(item, "p") ?: ""
                var text = optStr(item, "m") ?: ""
                if (text.isEmpty()) text = optStr(item, "text") ?: ""
                if (param.isEmpty() || text.isEmpty()) continue
                sb.append("<d p=\"${escapeXml(normalizeDanmakuParam(param))}\">${escapeXml(text)}</d>")
            }
            sb.append("</i>")
            sb.toString()
        } catch (_: Exception) { "" }
    }

    private fun normalizeDanmakuParam(param: String): String {
        val values = param.split(',')
        if (values.size < 4) return param
        val time = values[0]
        val type = values[1]
        var size = values[2]
        var color = values[3]
        if (isColorValue(size)) { color = size; size = "25" }
        else if (!isColorValue(color)) color = "16777215"
        return "$time,$type,$size,${normalizeColor(color)}"
    }

    private fun isColorValue(value: String): Boolean {
        val text = value.trim()
        if (text.isEmpty()) return false
        if (text.startsWith("#") || text.startsWith("0x") || text.startsWith("0X")) return true
        val color = text.toIntOrNull() ?: return false
        return color in 0..0x00FFFFFF
    }

    private fun normalizeColor(color: String): String {
        if (color.isEmpty()) return "16777215"
        val text = color.trim()
        return try {
            when {
                text.startsWith("#") -> Integer.parseInt(text.substring(1), 16).toString()
                text.startsWith("0x") || text.startsWith("0X") -> Integer.parseInt(text.substring(2), 16).toString()
                else -> text
            }
        } catch (_: Exception) { text }
    }

    private fun escapeXml(text: String): String = text
        .replace("&", "&amp;").replace("\"", "&quot;").replace("'", "&apos;")
        .replace(">", "&gt;").replace("<", "&lt;")
}

private class EpisodeMatch(val id: String, val title: String, val number: Int)
private class EpisodeList(val episodes: List<JSONObject>, val isMovie: Boolean)
