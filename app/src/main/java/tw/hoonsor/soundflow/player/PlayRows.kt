package tw.hoonsor.soundflow.player

import org.json.JSONArray
import org.json.JSONObject
import tw.hoonsor.soundflow.agent.AgentFolders
import tw.hoonsor.soundflow.data.LibraryLogic
import tw.hoonsor.soundflow.data.LocalFolder
import tw.hoonsor.soundflow.data.Playlist
import tw.hoonsor.soundflow.data.SortSpec
import tw.hoonsor.soundflow.data.Track

/** 播放列的來源種類；label 也是「新增列」的分頁名稱 */
enum class RowType(val label: String) { FOLDER("本機資料夾"), PLAYLIST("我的清單"), SMART("智慧清單") }

/** 可以加成一列的清單。ref 是不隨改名變動的識別（資料夾：根 uri＋子路徑；清單：id；智慧清單：代號） */
data class RowSource(val type: RowType, val ref: String, val name: String, val detail: String, val tracks: List<Track>) {
    val key: String get() = "${type.name}:$ref"
}

/** 桌面「播放列」小工具的一列：一份清單，加上這列自己播到哪一首、哪個位置 */
data class PlayRow(
    val id: String,
    val type: RowType,
    val ref: String,
    val name: String,
    val mode: PlayMode = PlayMode.ALL,
    val trackId: String? = null,
    val title: String = "",
    val index: Int = 0,
    val count: Int = 0,
    val positionMs: Long = 0,
) {
    val sourceKey: String get() = "${type.name}:$ref"
}

/** 全部的播放列與目前狀態。activeId：播放器現在的清單是哪一列放進去的；從別處換了清單就是 null */
data class PlayRows(
    val rows: List<PlayRow> = emptyList(),
    val activeId: String? = null,
    val playing: Boolean = false,
    val durationMs: Long = 0,
) {
    val active: PlayRow? get() = rows.firstOrNull { it.id == activeId }
    fun isPlaying(id: String) = playing && id == activeId
    val activeFraction: Float get() = active?.let { if (durationMs > 0) (it.positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f } ?: 0f

    fun toJson(): String = JSONObject().put("activeId", activeId ?: JSONObject.NULL).put("playing", playing).put("duration", durationMs)
        .put("rows", JSONArray(rows.map { r ->
            JSONObject().put("id", r.id).put("type", r.type.name).put("ref", r.ref).put("name", r.name).put("mode", r.mode.name)
                .put("shuffle", r.mode == PlayMode.SHUFFLE)   // v0.13.1 以前只認得這個欄位，留著才能退回舊版
                .put("trackId", r.trackId ?: JSONObject.NULL).put("title", r.title).put("index", r.index).put("count", r.count).put("position", r.positionMs)
        })).toString()

    companion object {
        fun fromJson(raw: String): PlayRows = runCatching {
            val o = JSONObject(raw)
            val a = o.optJSONArray("rows") ?: JSONArray()
            PlayRows(
                rows = (0 until a.length()).mapNotNull { i ->
                    val r = a.getJSONObject(i)
                    val type = RowType.entries.firstOrNull { it.name == r.optString("type") } ?: return@mapNotNull null
                    PlayRow(
                        r.getString("id"), type, r.optString("ref"), r.optString("name"),
                        if (r.has("mode")) PlayMode.fromKey(r.optString("mode")) else if (r.optBoolean("shuffle")) PlayMode.SHUFFLE else PlayMode.ALL,
                        if (r.isNull("trackId")) null else r.optString("trackId"), r.optString("title"),
                        r.optInt("index"), r.optInt("count"), r.optLong("position").coerceAtLeast(0),
                    )
                },
                activeId = if (o.isNull("activeId")) null else o.optString("activeId"),
                playing = o.optBoolean("playing"),
                durationMs = o.optLong("duration"),
            )
        }.getOrDefault(PlayRows())
    }
}

/** 播放列的純邏輯（JVM 測試：PlayRowsTest） */
object RowLogic {
    /** 所有可以加成一列的清單；本機資料夾一律含子資料夾，順序跟 App 的本機分頁一致 */
    fun sources(
        podcast: List<Track>, youtube: List<Track>, local: List<Track>, folders: List<LocalFolder>,
        playlists: List<Playlist>, localSort: SortSpec, progress: Map<String, TrackProgress>,
    ): List<RowSource> {
        val cloud = podcast + youtube
        val byId = cloud.associateBy { it.id }
        fun smart(ref: String, name: String, tracks: List<Track>) = RowSource(RowType.SMART, ref, name, "", tracks)
        return AgentFolders.all(folders, local).map { f ->
            RowSource(RowType.FOLDER, folderRef(f.rootUri, f.dir), f.name, f.path, LibraryLogic.sort(AgentFolders.tracksOf(f, local, true), localSort, progress))
        } + playlists.map { p -> RowSource(RowType.PLAYLIST, p.id, p.name, "", p.trackIds.mapNotNull { byId[it] }) } + listOf(
            smart("latest", "最新加入", LibraryLogic.smartLatest(cloud)),
            smart("unfinished", "未聽完", LibraryLogic.smartUnfinished(cloud, progress)),
            smart("in_progress", "聽到一半", LibraryLogic.smartInProgress(cloud, progress)),
            smart("recent", "最近播放", LibraryLogic.smartRecent(cloud, progress)),
            smart("podcast", "Podcast 全部", podcast),
            smart("youtube", "YouTube 全部", youtube),
            smart("local", "本機全部", LibraryLogic.sort(local, localSort, progress)),
        )
    }

    /** 沒有封面時用第幾張風景圖：同一列固定同一張，換歌時背景才不會一直跳；沒有列在用時是第一張 */
    fun scenicIndex(sourceKey: String?, count: Int): Int = sourceKey?.let { Math.floorMod(it.hashCode(), count) } ?: 0

    fun folderRef(rootUri: String, dir: String) = "$rootUri|$dir"

    fun newRow(id: String, s: RowSource): PlayRow =
        PlayRow(id, s.type, s.ref, s.name, trackId = s.tracks.firstOrNull()?.id, title = s.tracks.firstOrNull()?.title.orEmpty(), count = s.tracks.size)

    /** 這列記住的那首在清單的第幾個；那首已經不在了就用原本的位置（超出就取最後一首） */
    fun indexIn(row: PlayRow, tracks: List<Track>): Int =
        tracks.indexOfFirst { it.id == row.trackId }.takeIf { it >= 0 } ?: row.index.coerceIn(0, (tracks.size - 1).coerceAtLeast(0))

    /**
     * 沒在播的列按上一首（-1）、下一首（+1）、播放（0）要從第幾首開始。頭尾相接；隨機的列換歌時抽一首不同的，單曲循環的列照順序換。
     * random(n) 回傳 0 until n
     */
    fun target(current: Int, count: Int, step: Int, mode: PlayMode, random: (Int) -> Int): Int = when {
        count <= 1 -> 0
        step == 0 -> current
        mode == PlayMode.SHUFFLE -> (current + 1 + random(count - 1)) % count
        else -> (current + step + count) % count
    }

    fun move(rows: List<PlayRow>, id: String, by: Int): List<PlayRow> {
        val from = rows.indexOfFirst { it.id == id }
        val to = from + by
        if (from < 0 || to !in rows.indices) return rows
        return rows.toMutableList().apply { add(to, removeAt(from)) }
    }
}
