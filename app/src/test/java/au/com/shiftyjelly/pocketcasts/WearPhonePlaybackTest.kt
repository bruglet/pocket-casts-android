package au.com.shiftyjelly.pocketcasts

import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.models.type.EpisodeDownloadStatus
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager.LastChangeFrom
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackState
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Action
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Result
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Status
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions

class WearPhonePlaybackTest {
    private val paused = PlaybackState(state = PlaybackState.State.PAUSED, episodeUuid = "episode", positionMs = 1_000)
    private val states = MutableStateFlow(paused)
    private val episode = PodcastEpisode(uuid = "episode", publishedDate = Date(0))
    private val playback = mock<PlaybackManager> {
        on { playbackStateFlow } doReturn states
        on { getCurrentEpisode() } doReturn episode
    }

    @Test
    fun `phone playback only needs an entitlement for cloud-only files`() {
        val file = UserEpisode(uuid = "file", publishedDate = Date(0))
        val downloadedFile = file.copy(downloadStatus = EpisodeDownloadStatus.Downloaded)

        assertTrue(episode.canPlayFromWear(canAccessCloudFiles = false))
        assertTrue(downloadedFile.canPlayFromWear(canAccessCloudFiles = false))
        assertFalse(file.canPlayFromWear(canAccessCloudFiles = false))
        assertTrue(file.canPlayFromWear(canAccessCloudFiles = true))
    }

    @Test
    fun `a stale command does not control the active episode`() = runTest {
        assertEquals(Result.EPISODE_CHANGED to paused, playback.applyWearPlaybackCommand(Action.PLAY, "old episode"))
        verify(playback).playbackStateFlow
        verifyNoMoreInteractions(playback)
    }

    @Test
    fun `play returns the resulting phone state`() = runTest {
        val playing = paused.copy(state = PlaybackState.State.PLAYING)
        playback.stub {
            on { playQueueSuspend() } doAnswer { states.value = playing }
        }
        assertEquals(Result.OK to playing, playback.applyWearPlaybackCommand(Action.PLAY, "episode"))
    }

    @Test
    fun `pause returns the resulting phone state`() = runTest {
        states.value = paused.copy(state = PlaybackState.State.PLAYING)
        playback.stub {
            on { pauseSuspend() } doAnswer { states.value = paused }
        }
        assertEquals(Result.OK to paused, playback.applyWearPlaybackCommand(Action.PAUSE, "episode"))
    }

    @Test
    fun `play timeout returns the actual phone state`() = runTest {
        assertEquals(Result.PLAYBACK_UNAVAILABLE to paused, playback.applyWearPlaybackCommand(Action.PLAY, "episode"))
    }

    @Test
    fun `selected episode waits for the phone to switch playback`() = runTest {
        val selected = PodcastEpisode(uuid = "selected", publishedDate = Date(0))
        val playing = paused.copy(state = PlaybackState.State.PLAYING, episodeUuid = selected.uuid, positionMs = 2_000)
        playback.stub {
            on { playNowSuspend(selected) } doAnswer {
                launch {
                    delay(100)
                    states.value = playing
                }
                Unit
            }
        }
        assertEquals(Result.OK to playing, playback.playEpisodeForWear(selected))
    }

    @Test
    fun `selected episode reports a timeout when the phone never switches`() = runTest {
        val selected = PodcastEpisode(uuid = "selected", publishedDate = Date(0))
        assertEquals(Result.PLAYBACK_UNAVAILABLE to paused, playback.playEpisodeForWear(selected))
    }

    @Test
    fun `direct phone changes publish snapshots without position ticks`() {
        val previous = paused.toWearSnapshot(1)
        val tick = paused.copy(positionMs = 2_000).toWearSnapshot(2)
        assertFalse(tick.hasWearChangeSince(previous, LastChangeFrom.OnUpdateCurrentPosition.value))
        assertTrue(tick.hasWearChangeSince(previous, LastChangeFrom.OnSeekComplete.value))
        val playing = paused.copy(state = PlaybackState.State.PLAYING).toWearSnapshot(3)
        assertEquals(Status.PLAYING, playing.status)
        assertTrue(playing.hasWearChangeSince(previous, LastChangeFrom.OnPlayerPlaying.value))
    }
}
