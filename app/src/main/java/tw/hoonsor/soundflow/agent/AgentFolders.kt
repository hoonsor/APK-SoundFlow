package tw.hoonsor.soundflow.agent

import java.text.Normalizer
import tw.hoonsor.soundflow.data.LocalFolder
import tw.hoonsor.soundflow.data.LocalLogic
import tw.hoonsor.soundflow.data.Track

/** 一個可以播的本機資料夾（匯入的根資料夾或它底下任一層子資料夾） */
data class AgentFolder(
    val rootUri: String,
    /** 相對於根資料夾的路徑；根資料夾本身是空字串 */
    val dir: String,
    /** 資料夾自己的名字（最後一層） */
    val name: String,
    /** 給人看、也給語音總控當參數值的完整路徑：「匯入名稱/子資料夾/…」 */
    val path: String,
    /** 含子資料夾的曲目數 */
    val count: Int,
)

sealed interface FolderMatch {
    data class Found(val folder: AgentFolder) : FolderMatch
    data class Ambiguous(val candidates: List<AgentFolder>) : FolderMatch
    data object None : FolderMatch
}

/**
 * folder_list、folder_play 的純邏輯（JVM 測試用）。
 * 資料夾清單從曲目推得：沒有音檔的資料夾不會出現，跟 App 的資料夾瀏覽一致（[LocalLogic.subDirs]）。
 */
object AgentFolders {

    fun all(folders: List<LocalFolder>, tracks: List<Track>): List<AgentFolder> = folders.flatMap { root ->
        val mine = tracks.filter { it.localFolder == root.uri }
        if (mine.isEmpty()) return@flatMap emptyList()
        val dirs = mine.mapNotNull { it.localDir?.takeIf(String::isNotEmpty) }
            .flatMap { d -> d.split('/').indices.map { i -> d.split('/').take(i + 1).joinToString("/") } }
            .toSortedSet(compareBy(String::lowercase))
        listOf(AgentFolder(root.uri, "", root.name, root.name, mine.size)) +
            dirs.map { d -> AgentFolder(root.uri, d, LocalLogic.dirName(d), "${root.name}/$d", LocalLogic.underDir(mine, root.uri, d).size) }
    }

    /** 比對順序：名字完全相同 → 路徑完全相同 → 名字包含 → 路徑包含；同一層有多個就回 [FolderMatch.Ambiguous] */
    fun match(all: List<AgentFolder>, query: String): FolderMatch {
        val q = key(query)
        if (q.isEmpty()) return FolderMatch.None
        val tiers = listOf<(AgentFolder) -> Boolean>(
            { key(it.name) == q }, { key(it.path) == q }, { q in key(it.name) }, { q in key(it.path) },
        )
        for (tier in tiers) {
            val hits = all.filter(tier)
            if (hits.size == 1) return FolderMatch.Found(hits.single())
            if (hits.size > 1) return FolderMatch.Ambiguous(hits)
        }
        return FolderMatch.None
    }

    /** 全半形、大小寫、空白、斜線前後空白都不計較（語音辨識常把「D selection」聽成「D Selection」或「Dselection」） */
    fun key(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase().replace(Regex("\\s+"), "")

    fun tracksOf(f: AgentFolder, tracks: List<Track>, includeSubfolders: Boolean): List<Track> =
        if (includeSubfolders) LocalLogic.underDir(tracks, f.rootUri, f.dir) else LocalLogic.inDir(tracks, f.rootUri, f.dir)

    fun hasSubfolders(all: List<AgentFolder>, f: AgentFolder): Boolean {
        val prefix = if (f.dir.isEmpty()) "" else "${f.dir}/"
        return all.any { it.rootUri == f.rootUri && it.dir.length > prefix.length && it.dir.startsWith(prefix) }
    }

    fun playSummary(f: AgentFolder, count: Int, shuffle: Boolean, withSubfolders: Boolean): String =
        "開始${if (shuffle) "隨機" else "依序"}播放「${f.name}」的 $count 首${if (withSubfolders) "（含子資料夾）" else ""}"

    fun listSummary(all: List<AgentFolder>): String {
        if (all.isEmpty()) return "SoundFlow 還沒有匯入本機資料夾，先在 App 的本機分頁加入資料夾。"
        val roots = all.filter { it.dir.isEmpty() }
        val names = roots.take(3).joinToString("、") { it.name } + if (roots.size > 3) " 等" else ""
        val subs = all.size - roots.size
        return "本機有 ${roots.size} 個資料夾：$names" + if (subs > 0) "，底下還有 $subs 個子資料夾。" else "。"
    }
}
