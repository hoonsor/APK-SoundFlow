package tw.hoonsor.soundflow.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import tw.hoonsor.soundflow.widget.SoundFlowWidget
import tw.hoonsor.soundflow.BuildConfig
import tw.hoonsor.soundflow.data.SfUrls
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tw.hoonsor.log.HLog
import tw.hoonsor.soundflow.Graph
import tw.hoonsor.soundflow.data.TrackKind
import tw.hoonsor.soundflow.ui.MainActivity

/**
 * 背景播放：ExoPlayer＋MediaSession。通知列、鎖定畫面、藍牙耳機按鍵都由 MediaSession 提供；
 * 之後的桌面小工具、Android Auto、語音動作也都連到這個 session。
 * 跟 App 同一個 process，直接用 Graph 裡的 Repository 存進度與倍速。
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var saver: Job? = null
    private var sleepJob: Job? = null
    private var sleepEndsAt = 0L
    private var sleepEndOfTrack = false
    private var skipSilence = false
    /** 套用分頁預設倍速時不要反過來存成「使用者改了倍速」 */
    private var applyingDefaultSpeed = false

    override fun onCreate() {
        super.onCreate()
        HLog.i(TAG, "播放服務啟動")
        Graph.init(application)
        // 私人 bucket（YouTube 音檔）：每次請求才向 AuthRepository 取有效權杖，長時間播放權杖過期也會自動換新
        val http = DefaultHttpDataSource.Factory()
        val authed = ResolvingDataSource.Factory(http) { spec ->
            if (!SfUrls.needsAuth(spec.uri.toString())) return@Factory spec
            val token = runBlocking {
                runCatching { Graph.auth.accessToken() }.onFailure { HLog.w(TAG, "私人音檔取不到登入權杖", it) }.getOrNull()
            } ?: return@Factory spec
            spec.withAdditionalHeaders(mapOf("Authorization" to "Bearer $token", "apikey" to BuildConfig.SUPABASE_KEY))
        }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, authed)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)          // 拔耳機、藍牙斷線就暫停
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(15_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        // 清單永遠接著播。要在掛 listener 之前設，否則預設值會被 saveMode 存起來，蓋掉上次的模式
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.addListener(listener)
        scope.launch { player.applyMode(Graph.settings.playMode()) }

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setCallback(Callback()).setSessionActivity(openApp).build()
        scope.launch { Graph.progress.load() }
        scope.launch { Graph.covers.version.collectLatest { delay(COVER_SYNC_MS); syncArtwork() } }
    }

    /** 換了封面：更新佇列裡受影響的音軌，通知列與鎖定畫面跟著變。音檔網址沒變，Media3 會無縫替換，不中斷播放 */
    private suspend fun syncArtwork() {
        val items = List(player.mediaItemCount) { player.getMediaItemAt(it) }
        val uris = withContext(Dispatchers.IO) {
            items.map { Graph.covers.artworkUri(it.mediaId, it.mediaMetadata.extras?.getString(MediaItems.EXTRA_THUMB)) }
        }
        items.forEachIndexed { i, item ->
            val unchanged = uris[i] == item.mediaMetadata.artworkUri
            // 讀檔期間清單可能已經換掉，對不上的不動
            if (unchanged || i >= player.mediaItemCount || player.getMediaItemAt(i).mediaId != item.mediaId) return@forEachIndexed
            player.replaceMediaItem(i, item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setArtworkUri(uris[i]).build()).build())
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** 從最近使用的 App 滑掉時：沒在播就整個結束，有在播就繼續（像一般音樂 App） */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val stop = !player.playWhenReady || player.mediaItemCount == 0
        HLog.i(TAG, if (stop) "App 從最近使用滑掉，沒在播，結束播放服務" else "App 從最近使用滑掉，繼續背景播放")
        if (stop) stopSelf()
    }

    override fun onDestroy() {
        HLog.i(TAG, "播放服務結束")
        saveProgress()
        scope.cancel()
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = scheduleWidget()

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            HLog.i(TAG, if (isPlaying) "開始播放：${nowPlaying()}" else "停止出聲：${stateText()}")
            if (isPlaying) startSaver() else { saver?.cancel(); saveProgress() }
        }

        /** 播放／暫停的原因：使用者、音訊焦點（AUDIOFOCUS_LOSS）、拔耳機（BECOMING_NOISY）、播完 */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            HLog.i(TAG, "playWhenReady=$playWhenReady（${PlayerLogText.playWhenReadyReason(reason)}）")
        }

        /** 暫時失去音訊焦點（AUDIOFOCUS_LOSS_TRANSIENT，例如來電、導航語音）：ExoPlayer 自動暫停，拿回焦點（GAIN）自動繼續 */
        override fun onPlaybackSuppressionReasonChanged(reason: Int) {
            HLog.i(TAG, PlayerLogText.suppression(reason))
        }

        /** 串流或解碼錯誤（網路斷線、權杖過期、檔案不存在、格式不支援） */
        override fun onPlayerError(error: PlaybackException) {
            HLog.e(TAG, "播放錯誤 ${error.errorCodeName}：${nowPlaying()}", error)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // 自動播到下一集：上一集算聽完
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                previousId?.let { id -> scope.launch { Graph.progress.markPlayed(id, true) } }
            }
            // 單曲循環重播同一首也算這首結束
            val finished = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            if (finished && sleepEndOfTrack) { HLog.i(TAG, "睡眠計時（本集結束）到，暫停播放"); player.pause(); clearSleep() }
            previousId = mediaItem?.mediaId
            HLog.i(TAG, "換到：${nowPlaying()}（${PlayerLogText.transitionReason(reason)}）")
            applyKindSpeed(mediaItem)
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) {
                HLog.i(TAG, "清單播完：${nowPlaying()}")
                player.currentMediaItem?.mediaId?.let { id -> scope.launch { Graph.progress.markPlayed(id, true) } }
                if (sleepEndOfTrack) clearSleep()
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) = saveMode()
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = saveMode()

        override fun onPlaybackParametersChanged(params: PlaybackParameters) {
            if (applyingDefaultSpeed) return
            val kind = kindOf(player.currentMediaItem) ?: return
            scope.launch { Graph.settings.setSpeed(kind, params.speed) }
        }
    }
    private var previousId: String? = null

    /** Log 用：歌名（可記）＋分頁種類＋第幾首；不記網址與權杖 */
    private fun nowPlaying(): String {
        val item = player.currentMediaItem ?: return "（沒有音軌）"
        val title = item.mediaMetadata.title?.toString().orEmpty().ifBlank { item.mediaId }
        return "「$title」${kindOf(item)?.key ?: "?"} ${player.currentMediaItemIndex + 1}/${player.mediaItemCount}"
    }

    private fun stateText() = "${PlayerLogText.state(player.playbackState)}，playWhenReady=${player.playWhenReady}"

    private fun saveMode() {
        val repeat = if (player.repeatMode == Player.REPEAT_MODE_ONE) Repeat.ONE else Repeat.ALL
        val mode = PlayMode.of(repeat, player.shuffleModeEnabled)
        scope.launch { Graph.settings.setPlayMode(mode) }
    }

    private fun kindOf(item: MediaItem?): TrackKind? =
        item?.mediaMetadata?.extras?.getString(EXTRA_KIND)?.let { k -> TrackKind.entries.firstOrNull { it.key == k } }

    private fun applyKindSpeed(item: MediaItem?) {
        val kind = kindOf(item) ?: return
        scope.launch {
            val v = Graph.settings.speed(kind)
            if (player.playbackParameters.speed != v) {
                applyingDefaultSpeed = true
                player.setPlaybackSpeed(v)
                applyingDefaultSpeed = false
            }
        }
    }

    private fun startSaver() {
        saver?.cancel()
        saver = scope.launch {
            while (isActive) { delay(5_000); saveProgress() }
        }
    }

    private fun saveProgress() {
        val id = player.currentMediaItem?.mediaId ?: return
        val pos = player.currentPosition
        val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: return
        scope.launch { Graph.progress.update(id, pos, dur) }
        scope.launch(Dispatchers.IO) { QueueSnapshot.updatePosition(applicationContext, id, pos) }
        // 進度條每 30 秒刷新一次就好：小工具更新很耗電，播放／切歌等事件另外會立即刷新
        if (System.currentTimeMillis() - lastWidgetTick > 30_000) { lastWidgetTick = System.currentTimeMillis(); scheduleWidget() }
    }
    private var lastWidgetTick = 0L

    // ── 桌面小工具（F24–F27）：事件發生時（合併 0.5 秒內的多次事件）寫狀態檔並刷新小工具 ──
    private var widgetJob: Job? = null

    private fun scheduleWidget() {
        widgetJob?.cancel()
        widgetJob = scope.launch {
            delay(500)
            val item = player.currentMediaItem
            val m = item?.mediaMetadata
            val repeat = when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> Repeat.ONE
                Player.REPEAT_MODE_ALL -> Repeat.ALL
                else -> Repeat.OFF
            }
            val nextIdx = Queue.upNext(player.mediaItemCount, player.currentMediaItemIndex, 3, repeat == Repeat.ALL && !player.shuffleModeEnabled)
            val next = nextIdx.map { player.getMediaItemAt(it).mediaMetadata.title?.toString().orEmpty() }
            val id = item?.mediaId
            val thumb = m?.extras?.getString(MediaItems.EXTRA_THUMB)
            if (id != null && thumb != null && Graph.covers.fileFor(id) == null) Graph.covers.ensureThumb(id, thumb)
            val cover = id?.let { Graph.covers.fileFor(it) }
            val snap = withContext(Dispatchers.IO) { QueueSnapshot.load(applicationContext) }
            val state = WidgetState(
                title = m?.title?.toString().orEmpty(),
                channel = m?.extras?.getString(MediaItems.EXTRA_CHANNEL),
                kind = m?.extras?.getString(EXTRA_KIND),
                source = snap?.source.orEmpty(),
                playing = player.isPlaying,
                positionMs = player.currentPosition.coerceAtLeast(0),
                durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: (m?.durationMs ?: 0),
                speed = player.playbackParameters.speed,
                repeat = repeat,
                upNext = next,
                upNextIndex = nextIdx,
                updatedAt = System.currentTimeMillis(),
                shuffle = player.shuffleModeEnabled,
                index = player.currentMediaItemIndex,
                sleepEndsAt = sleepEndsAt,
                coverPath = cover?.path,
                coverStamp = cover?.lastModified() ?: 0,
            )
            if (id != null) {
                // 快照與播放器對得上才算這列在播：剛換清單的瞬間兩邊會差一步，下一次事件就會補正
                val rowId = snap?.rowId?.takeIf { snap.tracks.getOrNull(state.index)?.id == id }
                Graph.rows.sync(rowId, id, state.title, state.index, player.mediaItemCount, state.positionMs, state.durationMs, player.rowPlaying)
            }
            // 播放器被清空（例如停止）時保留上一次的內容，小工具才看得到「上次聽到哪」
            if (state.hasTrack || !WidgetState.load(applicationContext).hasTrack) {
                runCatching { SoundFlowWidget.push(applicationContext, state) }.onFailure { HLog.e(TAG, "更新桌面小工具失敗", it) }
            }
        }
    }

    // ── 睡眠計時（F16）：時間到前 10 秒音量淡出再暫停 ─────────────────
    private fun setSleep(minutes: Int, endOfTrack: Boolean) {
        HLog.i(TAG, when { endOfTrack -> "睡眠計時：本集結束"; minutes > 0 -> "睡眠計時：$minutes 分鐘"; else -> "睡眠計時：取消" })
        sleepJob?.cancel()
        player.volume = 1f
        sleepEndOfTrack = endOfTrack
        sleepEndsAt = if (!endOfTrack && minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        if (sleepEndsAt > 0) {
            sleepJob = scope.launch {
                while (isActive) {
                    val left = sleepEndsAt - System.currentTimeMillis()
                    if (left <= 0) { HLog.i(TAG, "睡眠計時到，暫停播放"); player.pause(); player.volume = 1f; clearSleep(); break }
                    if (left < FADE_MS) player.volume = (left.toFloat() / FADE_MS).coerceIn(0.05f, 1f)
                    delay(if (left < FADE_MS) 200 else 1_000)
                }
            }
        }
        publishExtras()
    }

    private fun clearSleep() {
        sleepJob?.cancel()
        sleepEndsAt = 0L
        sleepEndOfTrack = false
        player.volume = 1f
        publishExtras()
    }

    private fun publishExtras() {
        session?.setSessionExtras(Bundle().apply {
            putLong(EXTRA_SLEEP_ENDS_AT, sleepEndsAt)
            putBoolean(EXTRA_SLEEP_END_OF_TRACK, sleepEndOfTrack)
            putBoolean(EXTRA_SKIP_SILENCE, skipSilence)
        })
        scheduleWidget()
    }

    private inner class Callback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(CMD_SLEEP, Bundle.EMPTY))
                .add(SessionCommand(CMD_SKIP_SILENCE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(cmds).build()
        }

        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) = publishExtras()

        /** Android 13+ 系統的「繼續播放」卡片、藍牙耳機按播放時：從快照接續上次的清單 */
        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val snap = QueueSnapshot.load(applicationContext)
            val items = snap?.tracks?.mapNotNull { MediaItems.of(it) }.orEmpty()
            HLog.i(TAG, "系統要求接續播放（${controller.packageName}）：快照 ${items.size} 首")
            if (snap == null || items.isEmpty()) return Futures.immediateFailedFuture(UnsupportedOperationException("沒有可接續的清單"))
            val idx = snap.tracks.getOrNull(snap.index)?.let { t -> items.indexOfFirst { it.mediaId == t.id } }?.takeIf { it >= 0 } ?: 0
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(items, idx, snap.positionMs))
        }

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CMD_SLEEP -> setSleep(args.getInt(ARG_MINUTES), args.getBoolean(ARG_END_OF_TRACK))
                CMD_SKIP_SILENCE -> {
                    skipSilence = args.getBoolean(ARG_ENABLED)
                    player.skipSilenceEnabled = skipSilence
                    publishExtras()
                }
                else -> return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    companion object {
        const val EXTRA_KIND = "sf.kind"
        const val EXTRA_SLEEP_ENDS_AT = "sf.sleepEndsAt"
        const val EXTRA_SLEEP_END_OF_TRACK = "sf.sleepEndOfTrack"
        const val EXTRA_SKIP_SILENCE = "sf.skipSilence"
        const val CMD_SLEEP = "sf.sleep"
        const val CMD_SKIP_SILENCE = "sf.skipSilence"
        const val ARG_MINUTES = "minutes"
        const val ARG_END_OF_TRACK = "endOfTrack"
        const val ARG_ENABLED = "enabled"
        private const val TAG = "Player"
        private const val FADE_MS = 10_000L
        private const val COVER_SYNC_MS = 500L
    }
}
