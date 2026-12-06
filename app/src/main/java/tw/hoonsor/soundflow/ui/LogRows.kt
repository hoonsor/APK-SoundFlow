package tw.hoonsor.soundflow.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.Alignment
import android.os.Handler
import android.os.Looper
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.hoonsor.log.HLog
import tw.hoonsor.soundflow.ui.theme.Sf
import tw.hoonsor.soundflow.ui.theme.SfType

/**
 * 設定頁「問題排查紀錄」（hoonsor-kit android-logkit）：出問題時匯出一個文字檔給 AI 看。
 * 結果顯示在區塊裡，不用 Toast（ColorOS 有時不顯示 Toast，見 AGENTS.md）。
 */
@Composable
fun LogRows() {
    val c = Sf.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var msgOk by remember { mutableStateOf(true) }
    val status = remember(tick, busy) { HLog.statusText(ctx) }
    val upload = remember(tick, busy) { HLog.uploadStatusText(ctx) + "\n上傳到：" + HLog.uploadFolderLabel(ctx) }
    var auto by remember { mutableStateOf(HLog.isAutoUpload(ctx)) }

    /** 在背景跑匯出，結果顯示在區塊裡 */
    fun run(okText: String?, work: () -> Unit) {
        busy = true; msg = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { work() } }
            busy = false
            msgOk = r.isSuccess
            msg = r.fold({ okText }, { "匯出失敗：${it.message ?: it.javaClass.simpleName}" })
            tick++
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        run("已存檔") {
            val out = ctx.contentResolver.openOutputStream(uri) ?: throw IllegalArgumentException("打不開這個位置")
            out.use { HLog.writeReport(ctx.applicationContext, it) }
        }
    }

    Text(
        "記錄播放開始／暫停、音訊焦點被搶、拔耳機、小工具按鈕、睡眠計時、連線錯誤與當機，出問題時匯出給 AI 排查。" +
            "歌名會記，其他內容不記；身分證、手機、Email、金鑰會自動遮罩。只存在手機上，約 1 MB 後自動覆蓋舊的。",
        style = SfType.body, color = c.muted,
    )
    Text(status, style = SfType.body, color = c.text)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SfButton(if (busy) "整理中…" else "傳給 Claude", primary = true, enabled = !busy, onClick = {
            busy = true; msg = null
            HLog.uploadAsync(ctx.applicationContext, HLog.REASON_MANUAL) { name, err ->
                Handler(Looper.getMainLooper()).post {
                    busy = false
                    msgOk = err == null
                    msg = if (err == null) "已存成 $name，Dropsync 同步後 Claude 就能讀" else "上傳失敗：$err"
                    tick++
                }
            }
        }, modifier = Modifier.weight(1f))
        SfButton("分享 Log", primary = false, enabled = !busy, onClick = {
            run(null) {
                val intent = HLog.shareIntent(ctx.applicationContext)
                (ctx as? Activity)?.runOnUiThread { ctx.startActivity(intent) }
            }
        }, modifier = Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SfButton("存成檔案", primary = false, enabled = !busy, onClick = { save.launch(HLog.exportName(ctx)) }, modifier = Modifier.weight(1f))
        SfButton("清除", primary = false, enabled = !busy, onClick = {
            HLog.clear(ctx)
            msgOk = true; msg = "已清除"
            tick++
        }, modifier = Modifier.weight(1f))
    }
    msg?.let { Text(it, style = SfType.body, color = if (msgOk) c.accentText else c.danger) }
    Text(upload, style = SfType.body, color = c.muted)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("自動傳給 Claude", style = SfType.rowTitle, color = c.text)
            Text(
                "每天一次，閃退或沒有回應後下次打開也會自動傳。存在跟每日備份同一個資料夾，只留最近 ${HLog.UPLOAD_KEEP} 份。",
                style = SfType.body, color = c.muted,
            )
        }
        Switch(
            checked = auto,
            onCheckedChange = { auto = it; HLog.setAutoUpload(ctx, it) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.onAccent, checkedTrackColor = c.accent, checkedBorderColor = c.accent,
                uncheckedThumbColor = c.muted, uncheckedTrackColor = c.surface2, uncheckedBorderColor = c.border,
            ),
        )
    }
}
