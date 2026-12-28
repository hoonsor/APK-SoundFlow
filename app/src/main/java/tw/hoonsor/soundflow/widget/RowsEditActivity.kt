package tw.hoonsor.soundflow.widget

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import tw.hoonsor.soundflow.Graph
import tw.hoonsor.soundflow.player.PlayRow
import tw.hoonsor.soundflow.player.RowSource
import tw.hoonsor.soundflow.player.RowType
import tw.hoonsor.soundflow.ui.theme.Sf
import tw.hoonsor.soundflow.ui.theme.SfIcons
import tw.hoonsor.soundflow.ui.theme.SfThemeId
import tw.hoonsor.soundflow.ui.theme.SfType
import tw.hoonsor.soundflow.ui.theme.SoundFlowTheme

/** 桌面「播放列」的編輯頁：刪除（可復原）、排序、循環或隨機，以及新增列（F66） */
class RowsEditActivity : ComponentActivity() {
    companion object {
        const val ACTION_ADD = "tw.hoonsor.soundflow.rows.ADD"
        const val ACTION_EDIT = "tw.hoonsor.soundflow.rows.EDIT"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 底色固定是深色，系統列圖示一律用淺色（手機是淺色模式時才看得到）
        val bar = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bar, bar)
        val straightToAdd = intent.action == ACTION_ADD
        setContent {
            val theme by Graph.settings.theme.collectAsState(initial = SfThemeId.SIGNAL)
            val state by produceState(Graph.rows.state.value) { Graph.rows.load(); Graph.rows.state.collect { value = it } }
            val scope = rememberCoroutineScope()
            var adding by remember { mutableStateOf(straightToAdd) }
            SoundFlowTheme(theme) {
                Column(Modifier.fillMaxSize().background(Sf.colors.bg).systemBarsPadding()) {
                    if (adding) {
                        // 從小工具的「＋」直接進來的，加完就回桌面
                        val leave = { if (straightToAdd) finish() else adding = false }
                        BackHandler { leave() }
                        AddRows(state.rows, onBack = leave) { picked -> scope.launch { Graph.rows.add(picked); leave() } }
                    } else {
                        EditRows(state.rows, onBack = { finish() }, onAdd = { adding = true })
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTap(SfIcons.Back, "返回", Sf.colors.text, onClick = onBack)
        Text(title, style = SfType.pageTitle, color = Sf.colors.text)
    }
}

@Composable
private fun IconTap(icon: ImageVector, label: String, tint: Color, height: Int = 48, onClick: () -> Unit) {
    Box(Modifier.width(48.dp).height(height.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun MainButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Sf.colors
    Box(
        Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp)).background(if (enabled) c.accent else c.surface2).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = SfType.rowTitle, color = if (enabled) c.onAccent else c.muted) }
}

@Composable
private fun EditRows(rows: List<PlayRow>, onBack: () -> Unit, onAdd: () -> Unit) {
    val c = Sf.colors
    val scope = rememberCoroutineScope()
    var removed by remember { mutableStateOf<Pair<Int, PlayRow>?>(null) }
    Column(Modifier.fillMaxSize()) {
        Header("編輯播放列", onBack)
        Text(
            if (rows.isEmpty()) "還沒有播放列。按「新增列」選資料夾或播放清單。" else "移除一列，不會刪掉資料夾或歌曲。",
            style = SfType.body, color = c.muted, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
        )
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(rows, key = { _, r -> r.id }) { i, r ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surface), verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        IconTap(SfIcons.ArrowUp, "上移：${r.name}", if (i > 0) c.muted else c.border, 36) { scope.launch { Graph.rows.move(r.id, -1) } }
                        IconTap(SfIcons.ArrowDown, "下移：${r.name}", if (i < rows.lastIndex) c.muted else c.border, 36) { scope.launch { Graph.rows.move(r.id, 1) } }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(r.name, style = SfType.rowTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${r.type.label} · ${r.count} 首", style = SfType.body, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val mode = if (r.shuffle) "隨機" else "循環"
                    Box(
                        Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(c.surface2)
                            .clickable(role = Role.Button) { scope.launch { Graph.player.setRowShuffle(r.id, !r.shuffle) } }
                            .semantics { contentDescription = "${r.name}的播放模式：$mode" }.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(mode, style = SfType.body, color = c.text) }
                    IconTap(SfIcons.Trash, "刪除列：${r.name}", c.danger) { removed = i to r; scope.launch { Graph.rows.remove(r.id) } }
                }
            }
        }
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            removed?.let { (at, row) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surface2).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("已移除「${row.name}」", style = SfType.body, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.height(46.dp).clickable(role = Role.Button) { removed = null; scope.launch { Graph.rows.restore(row, at) } }.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("復原", style = SfType.rowTitle, color = c.accentText) }
                }
            }
            MainButton("新增列", onClick = onAdd)
        }
    }
}

@Composable
private fun AddRows(rows: List<PlayRow>, onBack: () -> Unit, onDone: (List<RowSource>) -> Unit) {
    val c = Sf.colors
    val sources by produceState<List<RowSource>?>(null) { value = Graph.rows.sources() }
    var tab by remember { mutableStateOf(RowType.FOLDER) }
    var picked by remember { mutableStateOf(emptyList<String>()) }
    val have = rows.map { it.sourceKey }.toSet()
    Column(Modifier.fillMaxSize()) {
        Header("新增列", onBack)
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RowType.entries.forEach { t ->
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp)).background(if (t == tab) c.accentSoft else Color.Transparent).clickable(role = Role.Tab) { tab = t },
                    contentAlignment = Alignment.Center,
                ) { Text(t.label, style = SfType.rowTitle, color = if (t == tab) c.accentText else c.muted) }
            }
        }
        val shown = sources?.filter { it.type == tab }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (shown != null && shown.isEmpty()) item {
                Text(
                    if (tab == RowType.FOLDER) "還沒有本機資料夾。先到 App 的「本機」分頁匯入。" else "還沒有自己的播放清單。先在 App 建立一份。",
                    style = SfType.body, color = c.muted, modifier = Modifier.padding(8.dp),
                )
            }
            items(shown.orEmpty(), key = { it.key }) { s ->
                val added = s.key in have
                val on = s.key in picked
                val usable = !added && s.tracks.isNotEmpty()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(14.dp)).background(if (on) c.accentSoft else c.surface)
                        .clickable(enabled = usable, role = Role.Checkbox) { picked = if (on) picked - s.key else picked + s.key }.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(if (s.type == RowType.FOLDER) SfIcons.Folder else SfIcons.Playlist, contentDescription = null, tint = c.muted, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = SfType.rowTitle, color = if (usable) c.text else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val detail = listOfNotNull(s.detail.takeIf { it.isNotEmpty() && it != s.name }, "${s.tracks.size} 首", "已加入".takeIf { added })
                        Text(detail.joinToString(" · "), style = SfType.body, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (on) Icon(SfIcons.Check, contentDescription = "已勾選", tint = c.accentText, modifier = Modifier.size(20.dp))
                }
            }
        }
        Box(Modifier.padding(14.dp)) {
            MainButton(if (picked.isEmpty()) "勾選要加入的清單" else "加入 ${picked.size} 列", enabled = picked.isNotEmpty()) {
                onDone(picked.mapNotNull { k -> sources?.firstOrNull { it.key == k } })
            }
        }
    }
}
