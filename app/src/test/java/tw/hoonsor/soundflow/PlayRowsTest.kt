package tw.hoonsor.soundflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tw.hoonsor.soundflow.data.LocalFolder
import tw.hoonsor.soundflow.data.Playlist
import tw.hoonsor.soundflow.data.SortSpec
import tw.hoonsor.soundflow.data.Track
import tw.hoonsor.soundflow.data.TrackKind
import tw.hoonsor.soundflow.player.PlayMode
import tw.hoonsor.soundflow.player.PlayRow
import tw.hoonsor.soundflow.player.PlayRows
import tw.hoonsor.soundflow.player.QueueSnapshot
import tw.hoonsor.soundflow.player.RowLogic
import tw.hoonsor.soundflow.player.RowType
import java.time.Instant

class PlayRowsTest {
    private fun track(id: String, kind: TrackKind = TrackKind.LOCAL, folder: String? = null, dir: String? = null) = Track(
        id = id, kind = kind, title = "歌 $id", originalTitle = id, channel = null, sourceUrl = null, durationSec = 60, tier = "hot",
        storageBucket = null, storagePath = null, createdAt = Instant.EPOCH, localFolder = folder, localDir = dir,
    )
    private fun row(id: String) = PlayRow(id, RowType.SMART, id, "清單 $id")

    @Test fun jsonRoundTrip() {
        val s = PlayRows(listOf(row("a").copy(mode = PlayMode.ONE, trackId = "t", title = "歌", index = 3, count = 9, positionMs = 1234), row("b")), "a", true, 5000)
        assertEquals(s, PlayRows.fromJson(s.toJson()))
        assertEquals(PlayRows(), PlayRows.fromJson("壞掉的檔"))
    }

    /** v0.13.1 以前存的檔只有 shuffle，升級後設定不能跑掉 */
    @Test fun readsOldShuffleField() {
        fun old(shuffle: Boolean) = PlayRows.fromJson("""{"rows":[{"id":"a","type":"SMART","ref":"a","name":"a","shuffle":$shuffle}]}""").rows.single().mode
        assertEquals(PlayMode.SHUFFLE, old(true)); assertEquals(PlayMode.ALL, old(false))
    }

    /** 單曲循環時手動按上下首仍照順序換歌，頭尾相接 */
    @Test fun singleModeStillSteps() {
        assertEquals(0, RowLogic.target(2, 3, 1, PlayMode.ONE) { 1 })
        assertEquals(2, RowLogic.target(0, 3, -1, PlayMode.ONE) { 1 })
        assertEquals(1, RowLogic.target(1, 3, 0, PlayMode.ONE) { 0 })
    }

    @Test fun onlyActiveRowIsPlaying() {
        val s = PlayRows(listOf(row("a"), row("b")), "a", true)
        assertTrue(s.isPlaying("a")); assertFalse(s.isPlaying("b"))
        assertFalse(s.copy(playing = false).isPlaying("a"))
        assertFalse(s.copy(activeId = null).isPlaying("a"))
    }

    @Test fun stepStaysInsideList() {
        assertEquals(0, RowLogic.target(2, 3, 1, PlayMode.ALL) { 0 })   // 最後一首的下一首繞回第一首
        assertEquals(2, RowLogic.target(0, 3, -1, PlayMode.ALL) { 0 })
        assertEquals(1, RowLogic.target(1, 3, 0, PlayMode.SHUFFLE) { 0 })    // 只按播放不換歌
        assertEquals(0, RowLogic.target(0, 1, 1, PlayMode.SHUFFLE) { 0 })
        // 隨機一定換到別首
        for (now in 0 until 5) for (r in 0 until 4) assertTrue(RowLogic.target(now, 5, 1, PlayMode.SHUFFLE) { r }.let { it != now && it in 0..4 })
    }

    @Test fun remembersTrackEvenIfListChanged() {
        val tracks = listOf(track("x"), track("y"), track("z"))
        assertEquals(2, RowLogic.indexIn(row("a").copy(trackId = "z", index = 0), tracks))
        assertEquals(1, RowLogic.indexIn(row("a").copy(trackId = "刪掉了", index = 1), tracks))
        assertEquals(2, RowLogic.indexIn(row("a").copy(trackId = "刪掉了", index = 99), tracks))
        assertEquals(0, RowLogic.indexIn(row("a"), emptyList()))
    }

    @Test fun moveRows() {
        val rows = listOf(row("a"), row("b"), row("c"))
        assertEquals(listOf("b", "a", "c"), RowLogic.move(rows, "a", 1).map { it.id })
        assertEquals(rows, RowLogic.move(rows, "a", -1))
        assertEquals(rows, RowLogic.move(rows, "沒有", 1))
    }

    @Test fun sourcesCoverFoldersPlaylistsAndSmart() {
        val local = listOf(track("l1", folder = "u", dir = ""), track("l2", folder = "u", dir = "爵士"), track("l3", folder = "u", dir = "爵士/現場"))
        val yt = listOf(track("y1", TrackKind.YOUTUBE))
        val all = RowLogic.sources(emptyList(), yt, local, listOf(LocalFolder("u", "音樂")), listOf(Playlist("p", "睡前", 0, listOf("y1", "不在了"))), SortSpec(), emptyMap())
        assertEquals(listOf("音樂" to 3, "爵士" to 2, "現場" to 1), all.filter { it.type == RowType.FOLDER }.map { it.name to it.tracks.size })
        assertEquals(listOf("y1"), all.single { it.type == RowType.PLAYLIST }.tracks.map { it.id })
        assertEquals(all.size, all.map { it.key }.toSet().size)
        val r = RowLogic.newRow("id", all.first { it.name == "爵士" })
        assertEquals(2, r.count); assertTrue(r.title.isNotEmpty())
        assertEquals("FOLDER:u|爵士", r.sourceKey)
    }

    @Test fun snapshotKeepsRowId() {
        val snap = QueueSnapshot("通勤", listOf(track("a")), 0, 0, "row1")
        assertEquals("row1", QueueSnapshot.fromJson(snap.toJson())?.rowId)
        assertNull(QueueSnapshot.fromJson(snap.copy(rowId = null).toJson())?.rowId)
        // 舊版存的快照沒有這個欄位
        assertNull(QueueSnapshot.fromJson(org.json.JSONObject(snap.toJson()).apply { remove("rowId") }.toString())?.rowId)
    }

    @Test fun scenicStaysTheSameForOneRow() {
        assertEquals(0, RowLogic.scenicIndex(null, 2))
        val keys = (1..30).map { "FOLDER:u|資料夾$it" }
        assertEquals(keys.map { RowLogic.scenicIndex(it, 2) }, keys.map { RowLogic.scenicIndex(it, 2) })
        // 兩張都用得到，雜湊值是負數也不會超出範圍
        assertEquals(setOf(0, 1), keys.map { RowLogic.scenicIndex(it, 2) }.toSet())
    }
}
