package tw.hoonsor.soundflow.player

import org.json.JSONObject
import kotlin.math.roundToInt

/** 播放相關的純邏輯（JVM 測試涵蓋）；Media3 相關的程式不放這裡 */
object Speed {
    const val MIN = 0.5f
    const val MAX = 3.0f
    val PRESETS = listOf(0.8f, 1.0f, 1.2f, 1.3f, 1.5f, 1.75f, 2.0f)

    /** 夾在 0.5～3.0，並對齊 0.05 */
    fun clamp(v: Float): Float = ((v.coerceIn(MIN, MAX) * 20).roundToInt() / 20f)

    /** 小工具倍速按鈕：點一下換下一個（1 → 1.25 → 1.5 → 1.75 → 2 → 1）；不在清單上的值跳到比它大的下一個 */
    val WIDGET_CYCLE = listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    fun nextWidget(v: Float): Float = WIDGET_CYCLE.firstOrNull { it > clamp(v) + 0.001f } ?: WIDGET_CYCLE.first()

    fun label(v: Float): String {
        val s = "%.2f".format(clamp(v)).trimEnd('0').trimEnd('.')
        return "${s}×"
    }
}

enum class Repeat(val label: String) {
    OFF("不循環"), ALL("清單循環"), ONE("單曲循環");

    fun next(): Repeat = entries[(ordinal + 1) % entries.size]
}

/** 播放模式（倬 2026-10-31 定案）：同一顆按鈕依序循環切換；清單永遠接著播，不會播完就停 */
enum class PlayMode(val label: String, val short: String) {
    ALL("循環播放", "循環"), ONE("單曲播放", "單曲"), SHUFFLE("隨機播放", "隨機");

    fun next(): PlayMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun of(repeat: Repeat, shuffle: Boolean): PlayMode = when {
            shuffle -> SHUFFLE
            repeat == Repeat.ONE -> ONE
            else -> ALL
        }
        fun fromKey(k: String?): PlayMode = entries.firstOrNull { it.name == k } ?: ALL
    }
}

/** 小工具的睡眠計時鈕：關 → 15 → 30 → 60 → 關（依剩餘時間判斷目前在哪一段） */
object SleepCycle {
    fun nextMinutes(leftMs: Long): Int = when {
        leftMs <= 0 -> 15
        leftMs <= 15 * 60_000L -> 30
        leftMs <= 30 * 60_000L -> 60
        else -> 0
    }
}

/** 每一集的收聽進度 */
data class TrackProgress(val positionMs: Long, val durationMs: Long, val played: Boolean, val updatedAt: Long) {
    val fraction: Float get() = if (played) 1f else if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    val inProgress: Boolean get() = !played && positionMs > 5_000
}

object ProgressRules {
    /** 剩不到 30 秒或播到 95% 就算聽完 */
    fun isPlayed(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 0 && (positionMs >= durationMs * 0.95 || durationMs - positionMs <= 30_000)

    /** 聽完的集數重聽：前 5 秒仍算聽完（避免一點開就變回未聽），超過 5 秒改回「聽到一半」 */
    fun nextPlayed(wasPlayed: Boolean, positionMs: Long, durationMs: Long): Boolean =
        isPlayed(positionMs, durationMs) || (wasPlayed && positionMs < 5_000)

    /** 下次從哪裡開始：聽完的從頭；中斷的往回 3 秒，接得比較順 */
    fun resumePosition(p: TrackProgress?): Long = when {
        p == null || p.played -> 0L
        p.durationMs > 0 && p.positionMs >= p.durationMs - 5_000 -> 0L
        else -> (p.positionMs - 3_000).coerceAtLeast(0L)
    }

    fun toJson(map: Map<String, TrackProgress>): String = JSONObject().apply {
        map.forEach { (id, p) ->
            put(id, JSONObject().put("p", p.positionMs).put("d", p.durationMs).put("x", p.played).put("t", p.updatedAt))
        }
    }.toString()

    fun fromJson(raw: String): Map<String, TrackProgress> = runCatching {
        val o = JSONObject(raw)
        o.keys().asSequence().associateWith { id ->
            val j = o.getJSONObject(id)
            TrackProgress(j.optLong("p"), j.optLong("d"), j.optBoolean("x"), j.optLong("t"))
        }
    }.getOrDefault(emptyMap())
}

object TimeText {
    /** 毫秒 → 06:08、1:02:15（播放頁用，分鐘補兩位） */
    fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / 1000).toInt()
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    /** 睡眠計時剩餘：29 分、45 秒 */
    fun sleepLeft(ms: Long): String {
        val sec = (ms.coerceAtLeast(0) + 999) / 1000
        return if (sec >= 60) "${(sec + 59) / 60} 分" else "$sec 秒"
    }
}

object Queue {
    /** 接下來要播的索引（最多 n 個）；清單循環時繞回開頭，不重複目前這集 */
    fun upNext(count: Int, current: Int, n: Int, repeatAll: Boolean): List<Int> {
        if (count <= 1 || current !in 0 until count) return emptyList()
        val out = mutableListOf<Int>()
        var i = current + 1
        while (out.size < n) {
            if (i >= count) { if (!repeatAll) break; i = 0 }
            if (i == current) break
            out += i
            i++
        }
        return out
    }
}

object SeekBy {
    /** 前進或後退 deltaMs，不超出 0 與片長（片長不明時只擋 0） */
    fun target(positionMs: Long, durationMs: Long?, deltaMs: Long): Long {
        val t = (positionMs + deltaMs).coerceAtLeast(0)
        return if (durationMs != null && durationMs > 0) t.coerceAtMost(durationMs) else t
    }
}

/**
 * 問題排查紀錄（HLog）用的文字：把 Media3 的原因代碼轉成中文。
 * 數字對應 Media3 1.5 的 Player 常數（PlayerLogTextTest 用真正的常數核對，升級 Media3 時會抓到變動）。
 * 音訊焦點：AUDIOFOCUS_LOSS → playWhenReady 變 false（原因 2）；
 * AUDIOFOCUS_LOSS_TRANSIENT 與 CAN_DUCK → 暫停（suppression 1；內容類型是語音，ExoPlayer 遇到 CAN_DUCK 也是暫停而不是降音量）；
 * AUDIOFOCUS_GAIN → suppression 回到 0、自動繼續。
 */
object PlayerLogText {
    fun playWhenReadyReason(reason: Int): String = when (reason) {
        1 -> "使用者操作"
        2 -> "音訊焦點被搶走 AUDIOFOCUS_LOSS"
        3 -> "耳機拔除或藍牙斷線 BECOMING_NOISY"
        4 -> "遠端控制（藍牙、通知列、手錶）"
        5 -> "這首播完後停住"
        6 -> "暫停太久被系統停止"
        else -> "原因 $reason"
    }

    fun suppression(reason: Int): String = when (reason) {
        0 -> "恢復出聲（重新取得音訊焦點 AUDIOFOCUS_GAIN 或輸出裝置恢復）"
        1 -> "暫時失去音訊焦點 AUDIOFOCUS_LOSS_TRANSIENT／CAN_DUCK（來電、導航、其他 App 短暫出聲），自動暫停"
        2, 3 -> "輸出裝置不適合播放，暫停"
        else -> "暫停原因 $reason"
    }

    fun transitionReason(reason: Int): String = when (reason) {
        0 -> "單曲循環"
        1 -> "自動下一首"
        2 -> "跳轉"
        3 -> "清單換了"
        else -> "原因 $reason"
    }

    fun state(state: Int): String = when (state) {
        1 -> "閒置"
        2 -> "緩衝中"
        3 -> "就緒"
        4 -> "播完"
        else -> "狀態 $state"
    }
}
