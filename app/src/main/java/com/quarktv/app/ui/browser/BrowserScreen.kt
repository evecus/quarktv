package com.quarktv.app.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.quarktv.app.data.DirRepository
import com.quarktv.app.data.HistoryItem
import com.quarktv.app.data.HistoryStore
import com.quarktv.app.data.SessionStore
import com.quarktv.app.quark.QuarkTvClient
import com.quarktv.app.quark.model.QuarkFile
import com.quarktv.app.ui.player.AudioPlayerScreen
import com.quarktv.app.ui.player.VideoPlayerScreen
import com.quarktv.app.ui.settings.AccountActions
import com.quarktv.app.ui.settings.SettingsPage
import com.quarktv.app.ui.theme.QuarkColors
import com.quarktv.app.ui.theme.RequestFocus
import com.quarktv.app.ui.theme.TvSurface
import com.quarktv.app.ui.theme.avoidSystemBars
import com.quarktv.app.ui.theme.requestFocusWhenReady
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 目录栈条目 */
data class DirEntry(val fid: String, val name: String)

private enum class HomeTab(val title: String) { HISTORY("观看历史"), FILES("全部文件"), SETTINGS("设置") }

private class PlayingVideo(val file: QuarkFile, val folderName: String)

/** 主界面：顶部标签页 + 目录栈 + 播放页切换 */
@Composable
fun BrowserScreen(
    client: QuarkTvClient,
    session: SessionStore,
    dirs: DirRepository,
    history: HistoryStore,
    account: AccountActions,
) {
    val records by history.items.collectAsState()
    // 有观看记录时先进历史页（不产生网盘请求），否则进全部文件
    var tab by remember {
        mutableStateOf(if (history.items.value.isEmpty()) HomeTab.FILES else HomeTab.HISTORY)
    }
    var stack by remember { mutableStateOf(listOf(DirEntry("0", "网盘"))) }
    var playingVideo by remember { mutableStateOf<PlayingVideo?>(null) }
    var playingAudio by remember { mutableStateOf<QuarkFile?>(null) }
    // 各目录的焦点位置记忆：fid -> index
    val focusByFid = remember { mutableStateMapOf<String, Int>() }
    // true=内容区加载好后要接管焦点（启动、进出目录、播放返回）；切标签时焦点留在标签上
    var contentFocusPending by remember { mutableStateOf(true) }

    val video = playingVideo
    val audio = playingAudio
    if (video != null) {
        VideoPlayerScreen(
            client = client,
            file = video.file,
            folderName = video.folderName,
            linkMethod = session.linkMethod,
            preferredResolution = session.preferredResolution,
            dirs = dirs,
            history = history,
            onBack = { playingVideo = null; contentFocusPending = true },
        )
        return
    }
    if (audio != null) {
        AudioPlayerScreen(
            client = client,
            file = audio,
            onBack = { playingAudio = null; contentFocusPending = true },
        )
        return
    }

    val tabFocus = remember { HomeTab.entries.associateWith { FocusRequester() } }

    // 设置页按返回回到全部文件，不直接退出 App
    BackHandler(enabled = tab == HomeTab.SETTINGS) {
        tab = HomeTab.FILES
        contentFocusPending = true
    }

    Column(Modifier.fillMaxSize().avoidSystemBars()) {
        TopTabs(
            selected = tab,
            focus = tabFocus,
            onSelect = { tab = it; contentFocusPending = false },
        )
        when (tab) {
            HomeTab.HISTORY -> {
                // 没有记录可聚焦时，焦点放到标签上
                if (records.isEmpty() && contentFocusPending) RequestFocus(tabFocus.getValue(tab))
                HistoryPage(
                    records = records,
                    wantFocus = contentFocusPending,
                    onFocused = { contentFocusPending = false },
                    onPlay = { playingVideo = PlayingVideo(it.file, it.folderName) },
                )
            }
            HomeTab.FILES -> BrowserDir(
                dirs = dirs,
                entry = stack.last(),
                isRoot = stack.size == 1,
                breadcrumb = stack.joinToString(" / ") { it.name },
                initialFocusIndex = focusByFid[stack.last().fid] ?: 0,
                wantFocus = contentFocusPending,
                onFocused = { contentFocusPending = false },
                onTrackFocus = { fid, idx -> focusByFid[fid] = idx },
                onOpenDir = { entry ->
                    stack = stack + DirEntry(entry.fid, entry.filename)
                    contentFocusPending = true
                },
                onBack = { stack = stack.dropLast(1); contentFocusPending = true },
                // 根目录不是影视文件夹，传空串让播放页退回用文件名
                onPlayVideo = {
                    playingVideo = PlayingVideo(it, if (stack.size > 1) stack.last().name else "")
                },
                onPlayAudio = { playingAudio = it },
            )
            HomeTab.SETTINGS -> SettingsPage(
                session = session,
                onClearCache = {
                    dirs.clear()
                    stack = stack.take(1)
                    focusByFid.clear()
                },
                onClearHistory = { history.clear() },
                account = account,
            )
        }
    }
}

@Composable
private fun TopTabs(
    selected: HomeTab,
    focus: Map<HomeTab, FocusRequester>,
    onSelect: (HomeTab) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(end = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(QuarkColors.Primary))
            Text(
                "夸克网盘",
                modifier = Modifier.padding(start = 12.dp),
                color = QuarkColors.TextPrimary,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        HomeTab.entries.forEach { t ->
            TvSurface(
                onClick = { onSelect(t) },
                modifier = Modifier.focusRequester(focus.getValue(t)),
                containerColor = if (t == selected) QuarkColors.Primary else QuarkColors.Surface,
                focusedColor = if (t == selected) QuarkColors.Primary else QuarkColors.SurfaceHover,
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    t.title,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    color = QuarkColors.TextPrimary,
                )
            }
        }
    }
}

/** 观看历史页：点击按上次进度续播 */
@Composable
private fun HistoryPage(
    records: List<HistoryItem>,
    wantFocus: Boolean,
    onFocused: () -> Unit,
    onPlay: (HistoryItem) -> Unit,
) {
    if (records.isEmpty()) {
        CenterHint("还没有观看记录")
        return
    }
    val first = remember { FocusRequester() }
    // 刚看完的记录排在第一个
    LaunchedEffect(Unit) {
        if (wantFocus) {
            requestFocusWhenReady(first)
            onFocused()
        }
    }
    FileGrid(rememberLazyGridState()) {
        items(records.size, key = { records[it].file.fid }) { index ->
            val r = records[index]
            val watched = formatDuration(r.positionMs / 1000)
            val total = if (r.durationMs > 0) " / " + formatDuration(r.durationMs / 1000) else ""
            FileCard(
                file = r.file,
                onFocus = {},
                onClick = { onPlay(r) },
                modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                subtitle = "看到 $watched$total" +
                    if (r.folderName.isNotEmpty()) " · ${r.folderName}" else "",
                progress = if (r.durationMs > 0) r.positionMs.toFloat() / r.durationMs else 0f,
            )
        }
    }
}

@Composable
private fun FileGrid(
    state: LazyGridState,
    content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit,
) {
    LazyVerticalGrid(
        state = state,
        columns = GridCells.Fixed(5),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
        content = content,
    )
}

private fun sortFiles(files: List<QuarkFile>) = files.sortedWith(
    compareByDescending<QuarkFile> { it.isDir }.thenByDescending { it.updatedAt },
)

/** 单个目录页 */
@Composable
private fun BrowserDir(
    dirs: DirRepository,
    entry: DirEntry,
    isRoot: Boolean,
    breadcrumb: String,
    initialFocusIndex: Int,
    wantFocus: Boolean,
    onFocused: () -> Unit,
    onTrackFocus: (fid: String, index: Int) -> Unit,
    onOpenDir: (QuarkFile) -> Unit,
    onBack: () -> Unit,
    onPlayVideo: (QuarkFile) -> Unit,
    onPlayAudio: (QuarkFile) -> Unit,
) = androidx.compose.runtime.key(entry.fid) {
    var files by remember { mutableStateOf<List<QuarkFile>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    val focusRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    val refreshFocus = remember { FocusRequester() }
    val listState = rememberLazyGridState()

    // 子目录按返回键回上级；根目录不拦截（交给系统默认，退出 App）
    BackHandler(enabled = !isRoot) { onBack() }

    // 首次走缓存；点「刷新」强制请求。刷新期间保留旧列表
    LaunchedEffect(refreshTick) {
        val force = refreshTick > 0
        refreshing = true
        val result = withContext(Dispatchers.IO) {
            runCatching { sortFiles(dirs.list(entry.fid, forceRefresh = force)) }
        }
        result.onSuccess { files = it; error = null }
            .onFailure { error = it.message ?: "加载失败" }
        refreshing = false
    }

    // 进入目录 / 返回上级 / 播放返回：焦点回到记忆的位置
    LaunchedEffect(files, error) {
        if (!wantFocus || (files == null && error == null)) return@LaunchedEffect
        val count = files?.size ?: 0
        if (count > 0) {
            val index = initialFocusIndex.coerceIn(0, count - 1)
            listState.scrollToItem(index)
            requestFocusWhenReady(focusRequesters.getOrPut(index) { FocusRequester() })
        } else {
            requestFocusWhenReady(refreshFocus)
        }
        onFocused()
    }

    Column(Modifier.fillMaxSize()) {
        // 目录栏：返回 + 路径 + 刷新
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!isRoot) DirButton("← 返回", onClick = onBack)
            Text(
                breadcrumb,
                color = QuarkColors.TextSecondary,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // 已有列表时刷新失败，保留列表并在这里提示
            if (error != null && files != null) {
                Text("刷新失败：$error", color = QuarkColors.Danger, maxLines = 1,
                    style = MaterialTheme.typography.labelMedium)
            }
            DirButton(
                if (refreshing) "刷新中…" else "刷新",
                modifier = Modifier.focusRequester(refreshFocus),
            ) { if (!refreshing) refreshTick++ }
        }

        val list = files
        when {
            list == null && error == null -> CenterHint("加载中…")
            list == null -> CenterHint("加载失败：$error")
            list.isEmpty() -> CenterHint("目录为空")
            else -> FileGrid(listState) {
                items(list.size) { index ->
                    val f = list[index]
                    FileCard(
                        file = f,
                        onFocus = { onTrackFocus(entry.fid, index) },
                        onClick = {
                            onTrackFocus(entry.fid, index)
                            when {
                                f.isDir -> onOpenDir(f)
                                f.isVideo -> onPlayVideo(f)
                                f.isAudio -> onPlayAudio(f)
                            }
                        },
                        modifier = Modifier.focusRequester(
                            focusRequesters.getOrPut(index) { FocusRequester() },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun DirButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TvSurface(
        onClick = onClick,
        modifier = modifier,
        containerColor = QuarkColors.Surface,
        focusedColor = QuarkColors.SurfaceHover,
        shape = RoundedCornerShape(10.dp),
        focusScale = 1f,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = QuarkColors.TextPrimary,
        )
    }
}

@Composable
private fun CenterHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = QuarkColors.TextSecondary)
    }
}

@Composable
private fun FileCard(
    file: QuarkFile,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = if (!file.isDir && file.size > 0) formatSize(file.size) else "",
    progress: Float = 0f,
) {
    TvSurface(
        onClick = onClick,
        modifier = modifier,
        onFocus = { if (it) onFocus() },
        containerColor = Color.Transparent,
        focusedColor = QuarkColors.Surface,
        shape = RoundedCornerShape(14.dp),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(QuarkColors.SurfaceCard),
                contentAlignment = Alignment.Center,
            ) {
                if (file.thumbnail.isNotEmpty()) {
                    AsyncImage(
                        model = file.thumbnail,
                        contentDescription = file.filename,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // 缩略图底部轻微压暗，让角标更清晰
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    1f to Color(0x66000000),
                                ),
                            ),
                    )
                } else {
                    Text(
                        if (file.isDir) "📁" else if (file.isAudio) "🎵" else "🎞",
                        style = MaterialTheme.typography.displayMedium,
                    )
                }
                // 类型角标：目录加"文件夹"标签，其余显示时长
                if (file.isDir) {
                    Text(
                        "文件夹",
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .background(QuarkColors.Primary, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                // 观看进度条
                if (progress > 0f) {
                    Box(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
                            .background(Color(0x66FFFFFF)),
                    ) {
                        Box(
                            Modifier.fillMaxWidth(progress.coerceAtMost(1f)).fillMaxHeight()
                                .background(QuarkColors.Primary),
                        )
                    }
                }
                if (!file.isDir && file.duration > 0) {
                    Text(
                        formatDuration(file.duration),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .background(Color(0xD9000000), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Text(
                file.filename,
                modifier = Modifier.padding(top = 10.dp),
                color = QuarkColors.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    modifier = Modifier.padding(top = 2.dp),
                    color = QuarkColors.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

fun formatDuration(sec: Long): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatSize(bytes: Long): String {
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = bytes.toDouble()
    var i = 0
    while (v >= 1024 && i < units.size - 1) { v /= 1024; i++ }
    return if (i == 0) "${bytes}B" else "%.1f%s".format(v, units[i])
}
