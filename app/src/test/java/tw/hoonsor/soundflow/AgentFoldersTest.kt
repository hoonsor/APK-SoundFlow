package tw.hoonsor.soundflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tw.hoonsor.soundflow.agent.AgentFolders
import tw.hoonsor.soundflow.agent.FolderMatch
import tw.hoonsor.soundflow.data.LocalEntry
import tw.hoonsor.soundflow.data.LocalFolder
import tw.hoonsor.soundflow.data.LocalLogic

/** 語音動作 folder_list、folder_play 的資料夾比對（v0.10.1） */
class AgentFoldersTest {
    private val music = LocalFolder("content://tree/music", "Music")
    private val buddha = LocalFolder("content://tree/buddha", "佛曲")
    private val empty = LocalFolder("content://tree/empty", "空資料夾")

    private fun track(n: Int, root: LocalFolder, dir: String) = LocalLogic.toTrack(
        LocalEntry("local:$n", "content://a/$n", root.uri, "曲目 $n", null, null, 200, 1_700_000_000_000 + n, 1, false, dir), root.name,
    )

    private val tracks = listOf(
        track(1, music, ""), track(2, music, "D selection"), track(3, music, "D selection"), track(4, music, "12/Live"),
        track(5, buddha, ""), track(6, buddha, "02誓言"), track(7, buddha, "02誓言/早課"),
    )
    private val all = AgentFolders.all(listOf(music, buddha, empty), tracks)

    @Test fun listsRootsAndEveryLevelWithCounts() {
        assertEquals(
            listOf("Music" to 4, "Music/12" to 1, "Music/12/Live" to 1, "Music/D selection" to 2, "佛曲" to 3, "佛曲/02誓言" to 2, "佛曲/02誓言/早課" to 1),
            all.map { it.path to it.count },
        )
        assertFalse("沒有音檔的資料夾不列", all.any { it.name == "空資料夾" })
    }

    @Test fun matchIgnoresCaseWidthAndSpaces() {
        assertEquals("Music/D selection", (AgentFolders.match(all, "d Selection") as FolderMatch.Found).folder.path)
        assertEquals("Music/D selection", (AgentFolders.match(all, "Dselection") as FolderMatch.Found).folder.path)
        assertEquals("佛曲", (AgentFolders.match(all, "佛曲") as FolderMatch.Found).folder.path)
        assertEquals("佛曲/02誓言/早課", (AgentFolders.match(all, "佛曲/02誓言/早課") as FolderMatch.Found).folder.path)
    }

    @Test fun exactNameWinsOverContains() {
        // 「12」完全符合 Music/12，不會因為「02誓言」之類包含 2 而變成多選
        assertEquals("Music/12", (AgentFolders.match(all, "１２") as FolderMatch.Found).folder.path)
    }

    @Test fun ambiguousAndNotFound() {
        val m = AgentFolders.match(all, "誓言")
        assertTrue(m is FolderMatch.Found)   // 只有「02誓言」的名字包含誓言
        val many = AgentFolders.match(all, "music/")
        assertTrue(many is FolderMatch.Ambiguous && many.candidates.size == 3)
        assertEquals(FolderMatch.None, AgentFolders.match(all, "爵士"))
        assertEquals(FolderMatch.None, AgentFolders.match(all, "  "))
    }

    @Test fun tracksWithAndWithoutSubfolders() {
        val f = (AgentFolders.match(all, "佛曲") as FolderMatch.Found).folder
        assertEquals(listOf("local:5", "local:6", "local:7"), AgentFolders.tracksOf(f, tracks, true).map { it.id })
        assertEquals(listOf("local:5"), AgentFolders.tracksOf(f, tracks, false).map { it.id })
        assertTrue(AgentFolders.hasSubfolders(all, f))
        val leaf = (AgentFolders.match(all, "早課") as FolderMatch.Found).folder
        assertFalse(AgentFolders.hasSubfolders(all, leaf))
    }

    @Test fun summaries() {
        val f = (AgentFolders.match(all, "佛曲") as FolderMatch.Found).folder
        assertEquals("開始隨機播放「佛曲」的 3 首（含子資料夾）", AgentFolders.playSummary(f, 3, true, true))
        assertEquals("開始依序播放「佛曲」的 1 首", AgentFolders.playSummary(f, 1, false, false))
        assertEquals("本機有 2 個資料夾：Music、佛曲，底下還有 5 個子資料夾。", AgentFolders.listSummary(all))
    }
}
