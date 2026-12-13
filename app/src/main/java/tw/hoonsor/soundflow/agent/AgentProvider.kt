package tw.hoonsor.soundflow.agent

import android.app.Application
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import tw.hoonsor.agent.AgentRequest
import tw.hoonsor.agent.HoonsorAgent
import tw.hoonsor.agent.HoonsorAgentProvider
import tw.hoonsor.log.HLog
import tw.hoonsor.soundflow.BuildConfig
import tw.hoonsor.soundflow.Graph
import tw.hoonsor.soundflow.data.Track
import tw.hoonsor.soundflow.data.TrackKind

/**
 * Hoonsor Agent API（規格：APK-VoiceHub docs/AGENT_PROTOCOL.md）。
 * describe 直接回傳 docs/agent-manifest.json（編譯時複製進 assets，見 app/build.gradle.kts），
 * 只把 version 換成目前版本、package 換成實際安裝的套件名（LAB 版是 .lab）；其餘與 manifest 完全相同。
 * 已實作：folder_list、folder_play（v0.10.1，語音總控要用）；其他動作仍是規劃中，execute 回覆尚未完成。
 */
class AgentProvider : HoonsorAgentProvider() {

    // ContentProvider 比 Application.onCreate 先建立，所以這裡自己初始化
    override fun onCreate(): Boolean {
        (context?.applicationContext as? Application)?.let { Graph.init(it) }
        return true
    }

    private val manifest: JSONObject by lazy {
        val raw = context!!.assets.open(MANIFEST_ASSET).bufferedReader().use { it.readText() }
        AgentManifest.forInstall(raw, BuildConfig.VERSION_NAME, context!!.packageName)
    }

    override fun describe(): JSONObject = JSONObject(manifest.toString())

    override fun health(): JSONObject =
        JSONObject().put("ok", true).put("issues", JSONArray().put("目前只開放「查詢資料夾」「播放資料夾」，其他語音動作還在規劃中"))

    override fun execute(request: AgentRequest): JSONObject {
        val names = AgentManifest.actionNames(manifest)
        if (request.action !in names) {
            HLog.w("Agent", "execute ${request.action} → NOT_FOUND")
            return HoonsorAgent.fail(HoonsorAgent.NOT_FOUND, "SoundFlow 沒有「${request.action}」這個動作")
        }
        when (request.action) {
            "folder_list" -> return folderList(request.params)
            "folder_play" -> return folderPlay(request)
        }
        HLog.i("Agent", "execute ${request.action} → INTERNAL（語音動作規劃中）")
        return HoonsorAgent.fail(HoonsorAgent.INTERNAL, "SoundFlow 的語音控制還沒做好，之後的版本就能用")
    }

    /** 本機索引在 App 沒開過時還沒讀進來：先讀（只讀手機裡的 local_library.json，不重掃） */
    private fun folders(): Pair<List<AgentFolder>, List<Track>> {
        runBlocking { Graph.local.load() }
        val tracks = Graph.tracks.state(TrackKind.LOCAL).value.items
        return AgentFolders.all(Graph.local.state.value.folders, tracks) to tracks
    }

    private fun folderJson(f: AgentFolder) = JSONObject().put("name", f.name).put("path", f.path).put("count", f.count)

    private fun folderList(params: JSONObject): JSONObject {
        val (all, _) = folders()
        val q = params.optString("query").trim()
        val shown = if (q.isEmpty()) all else all.filter { AgentFolders.key(q) in AgentFolders.key(it.path) }
        val arr = JSONArray().apply { shown.take(LIST_MAX).forEach { put(folderJson(it)) } }
        HLog.i("Agent", "folder_list → ${shown.size} 個")
        val summary = if (q.isNotEmpty() && shown.isEmpty()) "找不到名字有「$q」的資料夾。" else AgentFolders.listSummary(shown)
        return HoonsorAgent.ok(summary, JSONObject().put("folders", arr).put("total", shown.size))
    }

    private fun folderPlay(request: AgentRequest): JSONObject {
        val p = request.params
        val name = p.optString("name").trim()
        if (name.isEmpty()) return HoonsorAgent.fail(HoonsorAgent.INVALID_PARAMS, "要播哪個資料夾？可以說資料夾的名字，例如「隨機播放佛曲資料夾」。")
        val shuffle = p.optBoolean("shuffle", true)
        val withSubs = p.optBoolean("include_subfolders", true)
        val (all, tracks) = folders()
        if (all.isEmpty()) return HoonsorAgent.fail(HoonsorAgent.NOT_FOUND, "SoundFlow 還沒有匯入本機資料夾，先在 App 的本機分頁加入資料夾。")
        val folder = when (val m = AgentFolders.match(all, name)) {
            is FolderMatch.Found -> m.folder
            is FolderMatch.Ambiguous -> {
                HLog.i("Agent", "folder_play「$name」→ AMBIGUOUS ${m.candidates.size} 個")
                return HoonsorAgent.ambiguous("有 ${m.candidates.size} 個資料夾符合「$name」，是哪一個？", m.candidates.take(5).map { it.path })
            }
            FolderMatch.None -> {
                HLog.i("Agent", "folder_play「$name」→ NOT_FOUND")
                return HoonsorAgent.fail(HoonsorAgent.NOT_FOUND, "找不到叫「$name」的資料夾，要不要先問我有哪些資料夾？")
            }
        }
        val list = AgentFolders.tracksOf(folder, tracks, withSubs)
        if (list.isEmpty()) return HoonsorAgent.fail(HoonsorAgent.NOT_FOUND, "「${folder.name}」這一層沒有音檔，音檔都在子資料夾裡，要不要連子資料夾一起播？")
        val summary = AgentFolders.playSummary(folder, list.size, shuffle, withSubs && AgentFolders.hasSubfolders(all, folder))
        if (request.dryRun) return HoonsorAgent.ok("（試跑）會$summary", JSONObject().put("folder", folderJson(folder)))
        Graph.player.playAll(list, shuffle = shuffle, source = "本機 · ${folder.name}")
        HLog.i("Agent", "folder_play「$name」→ ${folder.path}，${list.size} 首，shuffle=$shuffle，subs=$withSubs")
        return HoonsorAgent.ok(summary, JSONObject().put("folder", folderJson(folder)).put("tracks", list.size).put("shuffle", shuffle))
    }

    companion object {
        private const val LIST_MAX = 100
        const val MANIFEST_ASSET = "agent-manifest.json"
    }
}

/** 純邏輯，JVM 測試用 */
object AgentManifest {
    /**
     * describe 的內容：manifest 檔＋目前版本＋實際套件名。
     * 語音總控用 package 找要呼叫的 APP；v0.10.1 以前直接回傳檔案裡寫死的 tw.hoonsor.soundflow，
     * LAB 版（tw.hoonsor.soundflow.lab）因此被當成「已不在手機上」（倬 2026-12-13 回報）。
     */
    fun forInstall(raw: String, version: String, packageName: String): JSONObject =
        JSONObject(raw).put("version", version).put("package", packageName)

    fun actionNames(manifest: JSONObject): Set<String> {
        val arr = manifest.optJSONArray("actions") ?: return emptySet()
        return (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }.toSet()
    }
}
