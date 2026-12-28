package tw.hoonsor.soundflow.player

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tw.hoonsor.log.HLog
import tw.hoonsor.soundflow.Graph
import tw.hoonsor.soundflow.data.TrackKind
import tw.hoonsor.soundflow.widget.RowsWidget
import java.io.File
import java.util.UUID

/** 播放列（桌面「播放列」小工具）的唯一寫入入口：小工具、編輯頁、播放服務都經過這裡，寫完就刷新小工具 */
class PlayRowRepository(private val context: Context) {
    private val file = File(context.filesDir, FILE)
    private val mutex = Mutex()
    private var loaded = false
    private val _state = MutableStateFlow(PlayRows())
    val state: StateFlow<PlayRows> = _state

    suspend fun load(): PlayRows = mutex.withLock { ensureLoaded(); _state.value }

    private suspend fun ensureLoaded() {
        if (loaded) return
        val raw = withContext(Dispatchers.IO) { runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull() }
        if (raw != null) _state.value = PlayRows.fromJson(raw)
        loaded = true
    }

    /** 還原備份後重新讀檔 */
    suspend fun reload() {
        mutex.withLock { loaded = false; ensureLoaded() }
        refreshWidget()
    }

    private suspend fun update(change: (PlayRows) -> PlayRows) {
        val changed = mutex.withLock {
            ensureLoaded()
            val next = change(_state.value)
            if (next == _state.value) return@withLock false
            _state.value = next
            withContext(Dispatchers.IO) { runCatching { file.writeText(next.toJson()) }.onFailure { HLog.e(TAG, "播放列存檔失敗", it) } }
            true
        }
        if (changed) refreshWidget()
    }

    private suspend fun refreshWidget() {
        runCatching { RowsWidget.refresh(context) }.onFailure { HLog.e(TAG, "更新播放列小工具失敗", it) }
    }

    suspend fun add(sources: List<RowSource>) = update { s ->
        val have = s.rows.map { it.sourceKey }.toSet()
        s.copy(rows = s.rows + sources.filter { it.key !in have }.map { RowLogic.newRow(UUID.randomUUID().toString(), it) })
    }

    suspend fun remove(id: String) = update { s -> s.copy(rows = s.rows.filter { it.id != id }) }

    /** 刪除後按「復原」：放回原本的位置 */
    suspend fun restore(row: PlayRow, at: Int) = update { s ->
        if (s.rows.any { it.id == row.id }) s else s.copy(rows = s.rows.toMutableList().apply { add(at.coerceIn(0, size), row) })
    }

    suspend fun move(id: String, by: Int) = update { s -> s.copy(rows = RowLogic.move(s.rows, id, by)) }

    suspend fun edit(id: String, change: (PlayRow) -> PlayRow) = update { s -> s.copy(rows = s.rows.map { if (it.id == id) change(it) else it }) }

    /** 播放服務回報目前狀態；rowId 是 null 代表現在的清單不是從播放列開始的 */
    suspend fun sync(rowId: String?, trackId: String?, title: String, index: Int, count: Int, positionMs: Long, durationMs: Long, playing: Boolean) = update { s ->
        val known = rowId?.takeIf { id -> s.rows.any { it.id == id } }
        s.copy(
            activeId = known, playing = known != null && playing, durationMs = if (known != null) durationMs else 0,
            rows = s.rows.map { if (it.id == known && trackId != null) it.copy(trackId = trackId, title = title, index = index, count = count, positionMs = positionMs) else it },
        )
    }

    /** 目前所有可選的清單；只用手機上的快取，沒網路也能用 */
    suspend fun sources(): List<RowSource> {
        TrackKind.CLOUD.forEach { Graph.tracks.loadCache(it) }
        Graph.library.loadCache()
        Graph.progress.load()
        Graph.local.load()
        val sort = Graph.settings.viewPrefs(TrackKind.LOCAL).first().sort
        val pod = Graph.tracks.state(TrackKind.PODCAST).value.items
        val yt = Graph.tracks.state(TrackKind.YOUTUBE).value.items
        val local = Graph.tracks.state(TrackKind.LOCAL).value.items
        return withContext(Dispatchers.Default) {
            RowLogic.sources(pod, yt, local, Graph.local.state.value.folders, Graph.library.state.value.playlists, sort, Graph.progress.state.value)
        }
    }

    companion object {
        const val FILE = "play_rows.json"
        private const val TAG = "Rows"
    }
}
