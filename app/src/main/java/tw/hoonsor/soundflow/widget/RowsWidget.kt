package tw.hoonsor.soundflow.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.flow.first
import tw.hoonsor.log.HLog
import tw.hoonsor.soundflow.Graph
import tw.hoonsor.soundflow.R
import tw.hoonsor.soundflow.player.PlayRow
import tw.hoonsor.soundflow.player.PlayRows
import tw.hoonsor.soundflow.ui.theme.SfColors
import tw.hoonsor.soundflow.ui.theme.SfPalettes
import tw.hoonsor.soundflow.ui.theme.toColors

/**
 * 桌面「播放列」（F65）：每列是一份選定的資料夾或清單，顯示那列的歌名，右側上一首、播放、下一首只在該清單裡換。
 * 列數超過畫面可以上下滑。新增、刪除、排序在 [RowsEditActivity]：小工具收不到左滑與長按。
 */
class RowsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Graph.rows.load()
        val firstTheme = Graph.settings.theme.first()
        provideContent {
            // 小工具的工作階段還活著時 update 不會重跑 provideGlance，所以直接訂閱資料
            val rows by Graph.rows.state.collectAsState()
            val theme by Graph.settings.theme.collectAsState(initial = firstTheme)
            Content(rows, SfPalettes.of(theme).toColors())
        }
    }

    companion object {
        suspend fun refresh(context: Context) = RowsWidget().updateAll(context)
    }
}

class RowsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RowsWidget()
}

private fun cp(c: Color) = ColorProvider(c)

@Composable
private fun Content(s: PlayRows, c: SfColors) {
    val context = LocalContext.current
    val add = actionStartActivity(Intent(context, RowsEditActivity::class.java).setAction(RowsEditActivity.ACTION_ADD))
    val edit = actionStartActivity(Intent(context, RowsEditActivity::class.java).setAction(RowsEditActivity.ACTION_EDIT))
    Column(GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(cp(c.bg)).padding(start = 6.dp, end = 6.dp, top = 4.dp)) {
        Row(GlanceModifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("我的播放列", maxLines = 1, modifier = GlanceModifier.defaultWeight(), style = TextStyle(color = cp(c.muted), fontSize = 12.sp, fontWeight = FontWeight.Bold))
            Tap(R.drawable.ic_w_add, "新增列", add, 40, 34, 18, c.text)
            Tap(R.drawable.ic_w_edit_rows, "編輯與刪除列", edit, 40, 34, 18, c.text)
        }
        if (s.rows.isEmpty()) {
            Box(GlanceModifier.fillMaxSize().clickable(add).padding(12.dp), contentAlignment = Alignment.Center) {
                Text("點這裡加入資料夾或播放清單", style = TextStyle(color = cp(c.text), fontSize = 14.sp))
            }
        } else {
            LazyColumn(GlanceModifier.fillMaxSize()) {
                items(s.rows, itemId = { it.id.hashCode().toLong() }) { r -> RowItem(r, s, c) }
            }
        }
    }
}

/** 一列約 40dp 高。按鈕的圖小、可點範圍仍是整列高，免得按錯 */
@Composable
private fun RowItem(r: PlayRow, s: PlayRows, c: SfColors) {
    val current = r.id == s.activeId
    val playing = s.isPlaying(r.id)
    val body = GlanceModifier.fillMaxWidth().padding(start = 10.dp)
    Column(if (current) body.cornerRadius(12.dp).background(cp(c.accentSoft)) else body) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val text = GlanceModifier.defaultWeight()
            Column(if (current) text.clickable(actionStartActivity<WidgetPanelActivity>()) else text) {
                Text(r.title.ifEmpty { "沒有可以播的歌" }, maxLines = 1, style = TextStyle(color = cp(if (r.title.isEmpty()) c.muted else c.text), fontSize = 13.sp, fontWeight = FontWeight.Bold))
                Text(r.name, maxLines = 1, style = TextStyle(color = cp(if (current) c.accentText else c.muted), fontSize = 11.sp))
            }
            Tap(R.drawable.ic_w_prev, "上一首：${r.name}", rowAction(r.id, -1), 34, 40, 16, c.text)
            Box(GlanceModifier.width(38.dp).height(40.dp).clickable(rowAction(r.id, 0)), contentAlignment = Alignment.Center) {
                Box(GlanceModifier.size(30.dp).cornerRadius(15.dp).background(cp(if (playing) c.accent else c.border)), contentAlignment = Alignment.Center) {
                    Image(
                        ImageProvider(if (playing) R.drawable.ic_w_pause else R.drawable.ic_w_play),
                        contentDescription = (if (playing) "暫停：" else "播放：") + r.name,
                        colorFilter = ColorFilter.tint(cp(if (playing) c.onAccent else c.text)), modifier = GlanceModifier.size(14.dp),
                    )
                }
            }
            Tap(R.drawable.ic_w_next, "下一首：${r.name}", rowAction(r.id, 1), 34, 40, 16, c.text)
        }
        if (current) {
            LinearProgressIndicator(progress = s.activeFraction, modifier = GlanceModifier.fillMaxWidth().height(2.dp).padding(end = 10.dp), color = cp(c.accent), backgroundColor = cp(c.border))
            Spacer(GlanceModifier.height(2.dp))
        }
    }
}

@Composable
private fun Tap(icon: Int, label: String, action: Action, width: Int, height: Int, iconSize: Int, tint: Color) {
    Box(GlanceModifier.width(width.dp).height(height.dp).clickable(action), contentAlignment = Alignment.Center) {
        Image(ImageProvider(icon), contentDescription = label, colorFilter = ColorFilter.tint(cp(tint)), modifier = GlanceModifier.size(iconSize.dp))
    }
}

private val KEY_ROW = ActionParameters.Key<String>("row")
private val KEY_STEP = ActionParameters.Key<Int>("step")
private fun rowAction(id: String, step: Int) = actionRunCallback<RowAction>(actionParametersOf(KEY_ROW to id, KEY_STEP to step))

class RowAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[KEY_ROW] ?: return
        val step = parameters[KEY_STEP] ?: 0
        HLog.i("Widget", "播放列按鈕：${when (step) { -1 -> "上一首"; 1 -> "下一首"; else -> "播放／暫停" }}")
        runCatching { Graph.player.playRow(id, step) }.onFailure { HLog.e("Widget", "播放列操作失敗", it) }
    }
}
