package tw.hoonsor.soundflow

import androidx.media3.common.Player
import org.junit.Assert.assertTrue
import org.junit.Test
import tw.hoonsor.soundflow.player.PlayerLogText

/** Log 文字用的代碼要跟 Media3 的常數一致；升級 Media3 後代碼變了這裡會失敗 */
class PlayerLogTextTest {
    @Test fun audioFocusReasons() {
        assertTrue(PlayerLogText.playWhenReadyReason(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS).contains("AUDIOFOCUS_LOSS"))
        assertTrue(PlayerLogText.playWhenReadyReason(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY).contains("BECOMING_NOISY"))
        assertTrue(PlayerLogText.playWhenReadyReason(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).contains("使用者"))
        assertTrue(PlayerLogText.playWhenReadyReason(Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE).contains("遠端"))
        assertTrue(PlayerLogText.playWhenReadyReason(Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM).contains("播完"))
        assertTrue(PlayerLogText.suppression(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS).contains("LOSS_TRANSIENT"))
        assertTrue(PlayerLogText.suppression(Player.PLAYBACK_SUPPRESSION_REASON_NONE).contains("GAIN"))
        assertTrue(PlayerLogText.playWhenReadyReason(99).contains("99"))
    }

    @Test fun transitionsAndStates() {
        assertTrue(PlayerLogText.transitionReason(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO).contains("自動"))
        assertTrue(PlayerLogText.transitionReason(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK).contains("跳轉"))
        assertTrue(PlayerLogText.transitionReason(Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT).contains("循環"))
        assertTrue(PlayerLogText.state(Player.STATE_ENDED).contains("播完"))
        assertTrue(PlayerLogText.state(Player.STATE_BUFFERING).contains("緩衝"))
    }
}
