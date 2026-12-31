package com.quarktv.app.ui.player

import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.quarktv.app.danmaku.DanmakuApi
import com.quarktv.app.danmaku.DanmakuLoadResult
import com.quarktv.app.danmaku.DanmakuManager
import com.quarktv.app.danmaku.DanmuName
import com.quarktv.app.danmaku.DanmuSearchDialog
import com.quarktv.app.danmaku.DanmuSearchResult
import com.quarktv.app.danmaku.DanmuSettings
import com.quarktv.app.danmaku.DanmuSettingsPanel
import com.quarktv.app.data.DirRepository
import com.quarktv.app.data.HistoryStore
import com.quarktv.app.data.resumePosition
import com.quarktv.app.quark.QuarkTvClient
import com.quarktv.app.quark.model.QuarkFile
import com.quarktv.app.quark.model.StreamVariant
import com.quarktv.app.ui.browser.formatDuration
import com.quarktv.app.ui.theme.FullscreenEffect
import com.quarktv.app.ui.theme.QuarkColors
import com.quarktv.app.ui.theme.RequestFocus
import com.quarktv.app.ui.theme.TvDialog
import com.quarktv.app.ui.theme.TvSurface
import com.quarktv.app.ui.theme.blockTaps
import com.quarktv.app.ui.theme.rememberIsTouch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import master.flame.danmaku.ui.widget.DanmakuView

/**
 * 视频播放页（EXO + DanmakuFlameMaster 弹幕），布局对齐 NovaTV OpenList 视频播放页：
 * - 顶部标题栏（文件名）
 * - 中间 loading / 暂停图标 / 快进快退预览浮层
 * - 底部控制条：功能按钮行（下一集 / 上一集 / 选集 / 重播 / 刷新 / 清晰度 / 倍速 / 弹幕 / 搜弹幕）
 * - 「选集」按钮打开同文件夹视频列表，点击切换+ 进度条行
 * - 控制条 3 秒无操作自动隐藏；仅下键唤出并把焦点定位到首个按钮
 * - 控制条隐藏时：OK 暂停、左右快进快退预览（长按加速、抬起才 seek）、上键清晰度
 * - 控制条显示时：左右键交还焦点系统做按钮导航
 */
@Composable
fun VideoPlayerScreen(
    client: QuarkTvClient,
    file: QuarkFile,
    folderName: String,
    linkMethod: String,
    preferredResolution: String,
    dirs: DirRepository,
    history: HistoryStore,
    onBack: () -> Unit,
) {
    val context = LocalContext.current

    // ── 播放数据 ─────────────────────────────────────────────────────────────
    var currentFile by remember { mutableStateOf(file) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var buffering by remember { mutableStateOf(false) }
    var sourceLabel by remember { mutableStateOf("") }
    var variants by remember { mutableStateOf<List<StreamVariant>>(emptyList()) }
    var source by remember { mutableStateOf<PlaySource?>(null) }
    // 播放器里当前装载的是哪个文件；切换期间为 null，避免把进度记到别的视频上
    var playingFile by remember { mutableStateOf<QuarkFile?>(null) }
    var refreshTick by remember { mutableStateOf(0) }

    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }

    // ── 控制条显隐 ───────────────────────────────────────────────────────────
    var showControls by remember { mutableStateOf(false) }
    var controlsTick by remember { mutableStateOf(0) }
    var showMenu by remember { mutableStateOf(false) }
    var showDanmuSearch by remember { mutableStateOf(false) }
    var showDanmuSettings by remember { mutableStateOf(false) }
    var showEpisodes by remember { mutableStateOf(false) }

    // ── 快进快退预览浮层 ─────────────────────────────────────────────────────
    var showPreview by remember { mutableStateOf(false) }
    var previewDir by remember { mutableStateOf(1) }
    var previewTargetMs by remember { mutableStateOf(0L) }
    var previewTick by remember { mutableStateOf(0) }
    var seekActive by remember { mutableStateOf(false) }
    var seekOffset by remember { mutableStateOf(0L) }
    var lastSeekKeyTime by remember { mutableStateOf(0L) }

    var paused by remember { mutableStateOf(false) }
    // 触屏：拖动进度条时的位置（0~1），null 表示没在拖
    var scrub by remember { mutableStateOf<Float?>(null) }
    val touch = rememberIsTouch()
    FullscreenEffect()
    var speed by remember { mutableStateOf(1.0f) }

    // ── 同目录上一集/下一集 ──────────────────────────────────────────────────
    var siblings by remember { mutableStateOf<List<QuarkFile>>(emptyList()) }
    var currentIndex by remember { mutableStateOf(-1) }
    var siblingsLoaded by remember { mutableStateOf(false) }

    // ── 弹幕 ────────────────────────────────────────────────────────────────
    // 云搜里选中、待加载的条目
    var pendingDanmu by remember { mutableStateOf<DanmuPick?>(null) }
    val danmuRevision by DanmuSettings.revisionFlow.collectAsState()

    val rootFocus = remember { FocusRequester() }
    val overlayFocus = remember { FocusRequester() }
    val firstBtnFocus = remember { FocusRequester() }

    val player = remember {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 120_000, 2_500, 5_000)
            .build()
        ExoPlayer.Builder(context).setLoadControl(loadControl).build()
    }

    fun saveProgress() {
        val f = playingFile ?: return
        val dur = player.duration
        if (dur <= 0) return // 还没加载好，保留原进度
        history.updateProgress(f.fid, player.currentPosition.coerceIn(0, dur), dur)
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                DanmakuManager.setBuffering(state == Player.STATE_BUFFERING)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                DanmakuManager.setPlaying(isPlaying)
            }
            override fun onPlayerError(e: PlaybackException) {
                error = "播放错误：${e.message ?: e.errorCodeName}"
                buffering = false
            }
        }
        player.addListener(listener)
        onDispose {
            saveProgress()
            player.removeListener(listener)
            player.release()
            DanmakuManager.detachAll()
            DanmakuManager.reset()
        }
    }

    // 平板按 Home / 锁屏后不在后台继续出声
    if (touch) {
        DisposableEffect(Unit) {
            val lifecycle = (context as? ComponentActivity)?.lifecycle
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    saveProgress()
                    player.pause()
                    paused = true
                }
            }
            lifecycle?.addObserver(observer)
            onDispose { lifecycle?.removeObserver(observer) }
        }
    }

    // ── 取直链：转码优先，失败回退原画（切集 / 刷新时重新拉取）─────────────
    LaunchedEffect(currentFile.fid, linkMethod, refreshTick) {
        loading = true
        error = null
        variants = emptyList()
        sourceLabel = ""
        val target = currentFile
        withContext(Dispatchers.IO) {
            var cloudStartMs = 0L
            runCatching {
                val link = if (linkMethod == "streaming") {
                    runCatching { client.streamingLink(target.fid) }.getOrNull()
                } else null
                if (link != null) {
                    variants = link.variants
                    cloudStartMs = link.lastPlayTime * 1000
                    sourceLabel = "转码流"
                    if (preferredResolution.isEmpty()) link.variants.first()
                    else link.variants.firstOrNull { it.resolution == preferredResolution }
                        ?: link.variants.first()
                } else {
                    val dl = client.downloadLink(target.fid)
                    sourceLabel = "原画直链"
                    StreamVariant("", dl.url, dl.size, 0, 0, 0)
                }
            }.onSuccess { v ->
                withContext(Dispatchers.Main) {
                    // 本机记录优先；没看过的沿用云端进度
                    val record = history.find(target.fid)
                    // 进度为 0 的记录（打开后没播起来）不算数
                    val startMs = record?.takeIf { it.positionMs > 0 }
                        ?.let { resumePosition(it.positionMs, it.durationMs) }
                        ?: cloudStartMs
                    history.touch(target, folderName)
                    source = PlaySource(target, v.url, startMs)
                }
            }.onFailure { error = it.message ?: "获取播放链接失败" }
                .also { withContext(Dispatchers.Main) { loading = false } }
        }
    }

    // ── 播放 ────────────────────────────────────────────────────────────────
    LaunchedEffect(source) {
        val src = source ?: return@LaunchedEffect
        player.setMediaItem(mediaItemOf(src.url), src.startMs)
        player.prepare()
        player.playWhenReady = true
        playingFile = src.file
        paused = false
    }

    // ── 观看进度定时保存 ────────────────────────────────────────────────────
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            saveProgress()
        }
    }

    // ── 进度 + 弹幕时间轴同步 ────────────────────────────────────────────────
    LaunchedEffect(Unit) {
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0)
            durationMs = if (player.duration > 0) player.duration else 0L
            DanmakuManager.syncPosition(positionMs, player.isPlaying)
            delay(250)
        }
    }

    // ── 加载云搜选中的弹幕（弹窗已关闭，只提示结果）────────────────────────
    LaunchedEffect(pendingDanmu) {
        val pick = pendingDanmu ?: return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            val text = DanmakuApi.loadSearchResult(pick.result)
            if (text.isEmpty()) DanmakuLoadResult.FAILED else DanmakuManager.loadSource(text)
        }
        val message = when (result) {
            DanmakuLoadResult.OK -> "弹幕加载成功"
            DanmakuLoadResult.EMPTY -> "该条目暂无弹幕"
            DanmakuLoadResult.FAILED -> "弹幕加载失败"
            DanmakuLoadResult.SKIPPED -> "弹幕已关闭，请先开启弹幕"
            DanmakuLoadResult.SUPERSEDED -> return@LaunchedEffect
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(danmuRevision) { DanmakuManager.onSettingsChanged(reload = true) }

    // ── 同目录兄弟视频（自然排序）──────────────────────────────────────────
    LaunchedEffect(file.fid) {
        withContext(Dispatchers.IO) {
            runCatching { dirs.list(file.parentFid) }
                .onSuccess { list ->
                    val vids = list.filter { it.isVideo }
                        .sortedWith { a, b -> naturalCompare(a.filename, b.filename) }
                    siblings = vids
                    currentIndex = vids.indexOfFirst { it.fid == file.fid }
                }
                .onFailure { siblings = emptyList(); currentIndex = -1 }
                .also { withContext(Dispatchers.Main) { siblingsLoaded = true } }
        }
    }

    // ── 控制条自动隐藏：遥控器 3 秒，触屏 5 秒（弹层打开、拖进度时不计时）─────────────────────────────
    LaunchedEffect(showControls, controlsTick, showMenu, showDanmuSearch, showDanmuSettings, showEpisodes, scrub != null) {
        if (showControls && scrub == null && !showMenu && !showDanmuSearch && !showDanmuSettings && !showEpisodes) {
            delay(if (touch) 5_000 else 3_000)
            showControls = false
        }
    }

    // ── 焦点管理：显示时给首按钮，隐藏时回根容器（保证下键可被捕获）────────
    LaunchedEffect(showControls, showMenu, showDanmuSearch, showDanmuSettings, showEpisodes) {
        if (showMenu || showDanmuSearch || showDanmuSettings || showEpisodes) return@LaunchedEffect
        repeat(8) {
            delay(30)
            try {
                if (showControls) firstBtnFocus.requestFocus() else rootFocus.requestFocus()
                return@LaunchedEffect
            } catch (_: Exception) {}
        }
    }

    // ── 快进快退预览浮层 1 秒后隐藏 ─────────────────────────────────────────
    LaunchedEffect(previewTick) {
        if (previewTick > 0 && !seekActive) {
            delay(1_000)
            showPreview = false
        }
    }

    fun unload() {
        saveProgress()
        playingFile = null
        source = null
        player.stop()
        player.clearMediaItems()
    }

    fun togglePlay() {
        paused = !paused
        if (paused) player.pause() else player.play()
    }

    fun seekPreviewStart(dir: Int) {
        val dur = player.duration
        if (dur <= 0) return
        val now = System.currentTimeMillis()
        if (!seekActive) {
            seekActive = true
            seekOffset = 10_000L * dir
        } else if (now - lastSeekKeyTime <= 800) {
            seekOffset += 20_000L * dir
        } else {
            seekOffset = 10_000L * dir
        }
        lastSeekKeyTime = now
        previewTargetMs = (player.currentPosition + seekOffset).coerceIn(0, dur)
        previewDir = dir
        showPreview = true
        previewTick++
    }

    fun seekPreviewStop() {
        if (!seekActive) return
        player.seekTo(previewTargetMs)
        if (!player.isPlaying) player.play()
        seekActive = false
        seekOffset = 0L
        previewTick++
    }

    // ── 触屏操作 ──
    fun seekBy(deltaMs: Long) {
        val dur = player.duration
        if (dur <= 0) return
        val target = (player.currentPosition + deltaMs).coerceIn(0, dur)
        player.seekTo(target)
        previewTargetMs = target
        previewDir = if (deltaMs > 0) 1 else -1
        showPreview = true
        previewTick++
        controlsTick++
    }

    /** 画面上横向滑动：滑满一屏约 2 分钟，抬手才跳转。 */
    fun dragSeek(deltaFraction: Float) {
        val dur = player.duration
        if (dur <= 0) return
        if (!seekActive) {
            seekActive = true
            seekOffset = 0L
        }
        seekOffset += (deltaFraction * 120_000).toLong()
        previewTargetMs = (player.currentPosition + seekOffset).coerceIn(0, dur)
        previewDir = if (seekOffset >= 0) 1 else -1
        showPreview = true
    }

    fun dragSeekEnd(commit: Boolean) {
        if (!seekActive) return
        if (commit) player.seekTo(previewTargetMs)
        seekActive = false
        seekOffset = 0L
        previewTick++
    }

    fun cycleSpeed() {
        val steps = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        var idx = 0
        for (i in steps.indices) if (kotlin.math.abs(steps[i] - speed) < 0.001f) { idx = i; break }
        speed = steps[(idx + 1) % steps.size]
        player.playbackParameters = PlaybackParameters(speed)
        controlsTick++
    }

    fun playSibling(t: Int) {
        if (!siblingsLoaded) return
        if (t < 0 || t >= siblings.size) return
        unload()
        currentIndex = t
        currentFile = siblings[t]
        DanmakuManager.reset()
        pendingDanmu = null // 取消上一个视频还没加载完的弹幕
        refreshTick++
        controlsTick++
    }

    fun switchSibling(delta: Int) = playSibling(currentIndex + delta)

    // ── 返回键层级：选集 → 弹幕设置 → 搜弹幕 → 清晰度 → 控制条 → 退出 ──────────────
    BackHandler(enabled = true) {
        when {
            showEpisodes -> showEpisodes = false
            showDanmuSettings -> showDanmuSettings = false
            showDanmuSearch -> showDanmuSearch = false
            showMenu -> showMenu = false
            showControls -> showControls = false
            else -> onBack()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (showMenu || showDanmuSearch || showDanmuSettings || showEpisodes) return@onPreviewKeyEvent false
                val down = e.type == KeyEventType.KeyDown
                if (showControls) {
                    // 控制条显示：所有按键交还焦点系统做按钮导航，任意键续期隐藏计时
                    if (down) controlsTick++
                    return@onPreviewKeyEvent false
                }
                // 控制条隐藏：OK 暂停、左右快进预览、上键清晰度、下键唤出控制条
                when (e.key) {
                    Key.DirectionCenter, Key.Enter -> {
                        if (down) { togglePlay(); true } else false
                    }
                    Key.DirectionLeft -> {
                        if (down) seekPreviewStart(-1) else seekPreviewStop()
                        true
                    }
                    Key.DirectionRight -> {
                        if (down) seekPreviewStart(1) else seekPreviewStop()
                        true
                    }
                    Key.DirectionUp -> if (down && variants.size > 1) { showMenu = true; true } else false
                    Key.DirectionDown -> if (down) { showControls = true; controlsTick++; true } else false
                    else -> false
                }
            },
    ) {
        // 视频层
        AndroidView(
            factory = { ctx -> PlayerView(ctx).apply { useController = false; this.player = player } },
            modifier = Modifier.fillMaxSize(),
        )

        // 弹幕层
        val density = LocalDensity.current
        val topMarginDp = with(density) { DanmuSettings.topMarginPx.toDp() }
        AndroidView(
            factory = { ctx -> DanmakuView(ctx).also { DanmakuManager.attach(it) } },
            onRelease = { v -> DanmakuManager.detach(v); try { v.release() } catch (_: Exception) {} },
            modifier = Modifier.fillMaxSize().offset(y = topMarginDp),
        )

        // ── 触屏手势层：单击显隐控制条，双击暂停/快进退，横滑调进度 ──
        if (touch) {
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                showControls = !showControls
                                controlsTick++
                            },
                            onDoubleTap = { offset ->
                                when {
                                    offset.x < size.width / 3f -> seekBy(-10_000)
                                    offset.x > size.width * 2f / 3f -> seekBy(10_000)
                                    else -> togglePlay()
                                }
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = { dragSeekEnd(commit = true) },
                            onDragCancel = { dragSeekEnd(commit = false) },
                        ) { change, amount ->
                            change.consume()
                            dragSeek(amount / size.width)
                        }
                    },
            )
        }

        // ── 中间 loading / 暂停图标 ─────────────────────────────────────────
        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = QuarkColors.Primary)
            }
        } else if (buffering && error == null && !showPreview) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = QuarkColors.Primary)
            }
        } else if (error != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("播放失败：$error", color = Color.White, style = MaterialTheme.typography.bodyLarge)
            }
        } else if (paused && !showControls && !showPreview) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (touch) RoundButton("▶", 96.dp) { togglePlay() }
                else Text("▶", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.displayLarge)
            }
        }

        // ── 中间快进快退预览浮层 ────────────────────────────────────────────
        if (showPreview && error == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .width(300.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xD9111318))
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(20.dp))
                        .padding(24.dp),
                ) {
                    Text(if (previewDir > 0) "▶▶" else "◀◀", color = QuarkColors.FocusBorder,
                        style = MaterialTheme.typography.displaySmall)
                    Text(
                        "${formatDuration(previewTargetMs / 1000)} / ${formatDuration(durationMs / 1000)}",
                        color = Color.White, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }

        // ── 顶部标题栏（向下渐隐遮罩）──────────────────────────────────────
        if (showControls && !showMenu && !showDanmuSearch && !showDanmuSettings && !showEpisodes) {
            Box(
                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color(0xB3000000),
                            1f to Color.Transparent,
                        ),
                    )
                    .then(if (touch) Modifier.blockTaps().windowInsetsPadding(WindowInsets.displayCutout) else Modifier)
                    .padding(horizontal = 40.dp, vertical = 20.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (touch) {
                        CtrlButton("← 返回", true, Modifier.padding(end = 20.dp)) { onBack() }
                    }
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(26.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(QuarkColors.Primary),
                    )
                    Text(currentFile.filename, color = Color.White,
                        style = MaterialTheme.typography.titleLarge, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 12.dp))
                }
            }
        }

        // ── 触屏中央按钮：后退 / 播放暂停 / 前进 ──
        if (touch && showControls && !loading && !buffering && error == null && !showPreview &&
            !showMenu && !showDanmuSearch && !showDanmuSettings && !showEpisodes
        ) {
            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundButton("-10s", 76.dp) { seekBy(-10_000) }
                RoundButton(if (paused) "▶" else "❚❚", 96.dp) { togglePlay(); controlsTick++ }
                RoundButton("+10s", 76.dp) { seekBy(10_000) }
            }
        }

        // ── 底部控制条（向上渐隐遮罩）──────────────────────────────────────
        if (showControls && !showMenu && !showDanmuSearch && !showDanmuSettings && !showEpisodes) {
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to Color(0xE6000000),
                        ),
                    )
                    .then(if (touch) Modifier.blockTaps().windowInsetsPadding(WindowInsets.displayCutout) else Modifier)
                    .padding(horizontal = 40.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 功能按钮行
                Row(
                    // 窄一些的屏幕上按钮可左右滑动
                    modifier = if (touch) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val hasNext = siblingsLoaded && currentIndex >= 0 && currentIndex < siblings.size - 1
                    val hasPre = siblingsLoaded && currentIndex > 0
                    CtrlButton("下一集", hasNext, Modifier.focusRequester(firstBtnFocus)) {
                        switchSibling(1)
                    }
                    CtrlButton("上一集", hasPre) { switchSibling(-1) }
                    CtrlButton("选集", siblings.isNotEmpty()) { showEpisodes = true }
                    CtrlButton("重播", true) {
                        player.seekTo(0); player.play(); paused = false; controlsTick++
                    }
                    CtrlButton("刷新", true) { unload(); refreshTick++; controlsTick++ }
                    if (variants.size > 1) {
                        CtrlButton("清晰度", true) { showMenu = true }
                    }
                    CtrlButton("倍速 x$speed", true) { cycleSpeed() }
                    CtrlButton("弹幕", true) { showDanmuSettings = true; controlsTick++ }
                    CtrlButton("搜弹幕", true) { showDanmuSearch = true; controlsTick++ }
                }

                // 进度条行
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    val shownMs = scrub?.let { (it * durationMs).toLong() } ?: positionMs
                    val fraction = if (durationMs > 0) (shownMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                    Text(formatDuration(shownMs / 1000), color = Color.White,
                        style = MaterialTheme.typography.labelMedium)
                    if (touch) {
                        TouchSeekBar(
                            fraction = fraction,
                            onScrub = { if (durationMs > 0) scrub = it },
                            onCommit = {
                                if (durationMs > 0) {
                                    positionMs = (it * durationMs).toLong()
                                    player.seekTo(positionMs)
                                }
                                scrub = null
                                controlsTick++
                            },
                            onCancel = { scrub = null },
                            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier.weight(1f).height(8.dp)
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White.copy(alpha = 0.22f)),
                        ) {
                            Box(
                                Modifier.fillMaxWidth(fraction).fillMaxHeight()
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(QuarkColors.Primary, QuarkColors.FocusBorder),
                                        ),
                                    ),
                            )
                        }
                    }
                    Text(formatDuration(durationMs / 1000), color = Color.White,
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // ── 清晰度菜单 ──────────────────────────────────────────────────────
        if (showMenu && variants.isNotEmpty()) {
            TvDialog(
                onDismiss = { showMenu = false },
                contentAlignment = Alignment.BottomEnd,
                scrim = Color.Transparent,
            ) {
            RequestFocus(overlayFocus)
            Box(
                modifier = Modifier.padding(40.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(QuarkColors.Surface.copy(alpha = 0.96f))
                    .border(1.dp, QuarkColors.Divider, RoundedCornerShape(16.dp))
                    .padding(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("清晰度", color = QuarkColors.TextSecondary,
                        style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        variants.forEachIndexed { i, v ->
                            TvSurface(
                                modifier = if (i == 0) Modifier.focusRequester(overlayFocus) else Modifier,
                                onClick = {
                                showMenu = false
                                val pos = player.currentPosition
                                player.setMediaItem(mediaItemOf(v.url), pos)
                                player.prepare(); player.play(); paused = false
                                controlsTick++
                            }, shape = RoundedCornerShape(8.dp), focusedColor = QuarkColors.Primary) {
                                Text(v.resolution.uppercase(),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    color = Color.White)
                            }
                        }
                    }
                }
            }
            }
        }

        // ── 选集弹层（同文件夹的视频）──────────────────────────────────────
        if (showEpisodes && siblings.isNotEmpty()) {
            EpisodeDialog(
                videos = siblings,
                currentIndex = currentIndex,
                onDismiss = { showEpisodes = false },
                onPick = { index ->
                    showEpisodes = false
                    // 点当前这集只关闭弹窗，不重新加载
                    if (index != currentIndex) {
                        showControls = false
                        playSibling(index)
                    }
                },
            )
        }

        // ── 弹幕设置弹层 ────────────────────────────────────────────────────
        if (showDanmuSettings) {
            TvDialog(onDismiss = { showDanmuSettings = false }, scrim = Color(0xDD000000)) {
                RequestFocus(overlayFocus)
                Column(
                    modifier = Modifier.fillMaxWidth(0.7f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(QuarkColors.Surface)
                        .border(1.dp, QuarkColors.Divider, RoundedCornerShape(20.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    DanmuSettingsPanel(firstFocus = overlayFocus)
                    TvSurface(onClick = { showDanmuSettings = false },
                        shape = RoundedCornerShape(8.dp), focusedColor = QuarkColors.Primary) {
                        Text("关闭", modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            color = Color.White)
                    }
                }
            }
        }

        // ── 云搜弹幕 ────────────────────────────────────────────────────────
        if (showDanmuSearch) {
            DanmuSearchDialog(
                // 剧集通常放在以影视名命名的文件夹里，优先用文件夹名
                initialWord = if (folderName.isNotBlank()) DanmuName.folderTitle(folderName)
                    else DanmuName.title(currentFile.filename),
                episode = DanmuName.episode(currentFile.filename),
                onDismiss = { showDanmuSearch = false },
                onPicked = { pendingDanmu = DanmuPick(it) },
            )
        }
    }
}

/** 选集弹层：右侧列表，打开时定位并聚焦到正在播放的视频。 */
@Composable
private fun EpisodeDialog(
    videos: List<QuarkFile>,
    currentIndex: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    val focus = remember { FocusRequester() }
    val target = currentIndex.coerceIn(0, videos.lastIndex)
    // 当前项上方留两条，方便看到前后剧集
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (target - 2).coerceAtLeast(0))

    TvDialog(onDismiss = onDismiss, contentAlignment = Alignment.CenterEnd, scrim = Color(0x66000000)) {
        RequestFocus(focus)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.45f)
                .fillMaxHeight()
                .background(QuarkColors.Surface.copy(alpha = 0.96f))
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("选集（${videos.size}）", color = QuarkColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium)
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(videos, key = { _, v -> v.fid }) { i, video ->
                    val playing = i == currentIndex
                    TvSurface(
                        onClick = { onPick(i) },
                        modifier = Modifier.fillMaxWidth()
                            .then(if (i == target) Modifier.focusRequester(focus) else Modifier),
                        shape = RoundedCornerShape(10.dp),
                        containerColor = if (playing) QuarkColors.Primary else QuarkColors.SurfaceHover,
                        focusedColor = QuarkColors.Primary,
                        focusScale = 1f,
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(video.filename, color = Color.White, maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge)
                            val info = listOfNotNull(
                                if (playing) "正在播放" else null,
                                if (video.duration > 0) formatDuration(video.duration) else null,
                            ).joinToString(" · ")
                            if (info.isNotEmpty()) {
                                Text(info, color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 一次弹幕选择。不用 data class：重选同一条也要重新加载。 */
private class DanmuPick(val result: DanmuSearchResult)

/** 一次装载请求。刻意不用 data class：同一地址重新装载也要能触发。 */
private class PlaySource(val file: QuarkFile, val url: String, val startMs: Long)

private fun mediaItemOf(url: String): MediaItem {
    val builder = MediaItem.Builder().setUri(url)
    if (url.substringBefore('?').endsWith(".m3u8")) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    return builder.build()
}

@Composable
private fun CtrlButton(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    TvSurface(
        onClick = { if (enabled) onClick() },
        modifier = modifier.alpha(if (enabled) 1f else 0.4f),
        shape = RoundedCornerShape(12.dp),
        containerColor = QuarkColors.Surface.copy(alpha = 0.7f),
        focusedColor = QuarkColors.Primary,
        focusScale = 1.08f,
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 16.dp, vertical = if (rememberIsTouch()) 14.dp else 9.dp),
            color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

/** 文件名自然排序：把连续数字整体按数值比较，"第2集" 排在 "第10集" 之前。 */
private fun naturalCompare(a0: String, b0: String): Int {
    val a = a0.ifEmpty { return -b0.length }
    val b = b0.ifEmpty { return a.length }
    var ia = 0; var ib = 0
    while (ia < a.length && ib < b.length) {
        val ca = a[ia]; val cb = b[ib]
        if (ca.isDigit() && cb.isDigit()) {
            val sa = ia; val sb = ib
            while (ia < a.length && a[ia].isDigit()) ia++
            while (ib < b.length && b[ib].isDigit()) ib++
            val na = a.substring(sa, ia).replaceFirst(Regex("^0+(?=.)"), "")
            val nb = b.substring(sb, ib).replaceFirst(Regex("^0+(?=.)"), "")
            if (na.length != nb.length) return na.length - nb.length
            val cmp = na.compareTo(nb)
            if (cmp != 0) return cmp
        } else {
            val cmp = ca.lowercaseChar() - cb.lowercaseChar()
            if (cmp != 0) return cmp
            ia++; ib++
        }
    }
    return (a.length - ia) - (b.length - ib)
}
