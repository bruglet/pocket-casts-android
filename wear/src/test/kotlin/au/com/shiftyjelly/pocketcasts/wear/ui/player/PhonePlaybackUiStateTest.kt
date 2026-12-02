package au.com.shiftyjelly.pocketcasts.wear.ui.player

import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Reply
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Result
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Snapshot
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhonePlaybackUiStateTest {
    private val playing = Snapshot(1, Status.PLAYING, episodeId = "episode", positionMs = 1_000, durationMs = 8_000, speed = 1.5)
    private val state = PhonePlaybackUiState().withReply(Reply(Result.OK, "session", playing), 100L)

    @Test
    fun `phone position advances at playback speed and stops at the duration`() {
        assertEquals(2_500, state.positionAt(1_100L))
        assertEquals(8_000, state.positionAt(10_000L))
    }

    @Test
    fun `disconnect freezes progress and reconnect replaces the snapshot`() {
        val disconnected = state.disconnected(1_100L)
        assertFalse(disconnected.canControl)
        assertEquals(2_500, disconnected.positionAt(2_100L))

        val paused = playing.copy(revision = 2, status = Status.PAUSED, positionMs = 4_000)
        val reconnected = disconnected.withReply(Reply(Result.OK, "new session", paused), 2_100L)
        assertTrue(reconnected.canControl)
        assertEquals(4_000, reconnected.positionAt(4_000L))
    }

    @Test
    fun `empty playback disables controls and entitlement loss clears episode data`() {
        val empty = Snapshot(2, Status.EMPTY)
        assertFalse(state.withReply(Reply(Result.OK, "session", empty), 1).canControl)
        val denied = state.withReply(Reply(Result.ACCESS_REQUIRED, "session"), 1)
        assertTrue(denied.accessRequired)
        assertNull(denied.snapshot)
    }
}
