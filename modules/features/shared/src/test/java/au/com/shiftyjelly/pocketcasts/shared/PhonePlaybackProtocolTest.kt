package au.com.shiftyjelly.pocketcasts.shared

import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Action
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Library
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.LibraryItem
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Reply
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Request
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Result
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Snapshot
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Status
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.isCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhonePlaybackProtocolTest {
    @Test
    fun `starred requests and podcast page metadata round trip`() {
        val starred = Request(Action.BROWSE, "session", library = Library.STARRED, offset = 24)
        assertEquals(starred, PhonePlaybackProtocol.decodeRequest(PhonePlaybackProtocol.encode(starred)))

        val podcast = LibraryItem("show", "Podcast", tintColor = -100, author = "Author")
        val reply = Reply(Result.OK, "session", items = emptyList(), collection = podcast)
        assertEquals(reply, PhonePlaybackProtocol.decodeReply(PhonePlaybackProtocol.encode(reply)))
    }

    @Test
    fun `play includes an episode ID and round trips`() {
        val request = Request(Action.PLAY, "session", "episode")
        assertEquals(request, PhonePlaybackProtocol.decodeRequest(PhonePlaybackProtocol.encode(request)))
    }

    @Test
    fun `invalid requests return no command`() {
        assertNull(PhonePlaybackProtocol.decodeRequest("not JSON".encodeToByteArray()))
        assertNull(PhonePlaybackProtocol.decodeRequest(ByteArray(40_000)))
        assertNull(PhonePlaybackProtocol.decodeRequest("""{"action":"PLAY","sessionId":"session"}""".encodeToByteArray()))
        assertNull(PhonePlaybackProtocol.decodeRequest("""{"action":"SKIP","sessionId":"session"}""".encodeToByteArray()))
    }

    @Test
    fun `empty playback is an explicit snapshot`() {
        val reply = Reply(Result.OK, "session", Snapshot(revision = 1, status = Status.EMPTY))
        assertEquals(reply, PhonePlaybackProtocol.decodeReply(PhonePlaybackProtocol.encode(reply)))
    }

    @Test
    fun `only replies from the current session and revision can update the watch`() {
        val reply = Reply(Result.OK, "old", Snapshot(revision = 10, status = Status.PAUSED))
        assertFalse(reply.isCurrent("new", 0))
        assertFalse(reply.isCurrent("old", 11))
        assertTrue(reply.isCurrent("old", 10))
    }

    @Test
    fun `subscribed podcasts and their episode pages round trip`() {
        val podcasts = Request(Action.BROWSE, "session", library = Library.PODCASTS)
        val episodes = Request(Action.BROWSE, "session", "podcast", Library.PODCAST, offset = 24)
        for (request in listOf(podcasts, episodes)) {
            assertEquals(request, PhonePlaybackProtocol.decodeRequest(PhonePlaybackProtocol.encode(request)))
        }
        val reply = Reply(Result.OK, "session", items = listOf(LibraryItem("episode", "Title")), nextOffset = 48)
        assertEquals(reply, PhonePlaybackProtocol.decodeReply(PhonePlaybackProtocol.encode(reply)))
    }

    @Test
    fun `phone artwork tint episode details and volume round trip`() {
        val podcast = LibraryItem("show", "Podcast", tintColor = -100, author = "Author")
        val playlist = LibraryItem("playlist", "Playlist", artworkPodcastIds = listOf(podcast.id))
        val episode = LibraryItem(
            "episode",
            "Title",
            episode = PhonePlaybackProtocol.EpisodeDetails(
                publishedAtMs = 1000,
                durationMs = 60_000,
                positionMs = 20_000,
                inProgress = true,
                downloaded = false,
                finished = false,
                podcastId = podcast.id,
            ),
        )
        val file = LibraryItem(
            "file",
            "File",
            episode = episode.episode?.copy(podcastId = null, fileTintColorIndex = 3),
        )
        val reply = Reply(Result.OK, "session", items = listOf(playlist, podcast, episode, file))
        assertEquals(reply, PhonePlaybackProtocol.decodeReply(PhonePlaybackProtocol.encode(reply)))
        val volume = Reply(Result.OK, "session", volume = PhonePlaybackProtocol.Volume(current = 5, max = 15, min = 0))
        assertEquals(volume, PhonePlaybackProtocol.decodeReply(PhonePlaybackProtocol.encode(volume)))
        val read = Request(Action.GET_VOLUME, "session")
        assertEquals(read, PhonePlaybackProtocol.decodeRequest(PhonePlaybackProtocol.encode(read)))
        val set = Request(Action.SET_VOLUME, "session", episodeId = "episode", value = 5)
        assertEquals(set, PhonePlaybackProtocol.decodeRequest(PhonePlaybackProtocol.encode(set)))
        assertNull(PhonePlaybackProtocol.decodeRequest("""{"action":"SET_VOLUME","sessionId":"session","episodeId":"episode","value":-1}""".encodeToByteArray()))
    }

    @Test
    fun `only the podcast episode list accepts and requires a podcast ID`() {
        val missingId = """{"action":"BROWSE","sessionId":"session","library":"PODCAST"}"""
        val unexpectedId = """{"action":"BROWSE","sessionId":"session","library":"PODCASTS","episodeId":"podcast"}"""
        assertNull(PhonePlaybackProtocol.decodeRequest(missingId.encodeToByteArray()))
        assertNull(PhonePlaybackProtocol.decodeRequest(unexpectedId.encodeToByteArray()))
    }

    @Test
    fun `library pages and trim commands round trip`() {
        val library = PhonePlaybackProtocol.Library.PLAYLIST
        val request = PhonePlaybackProtocol.Request(PhonePlaybackProtocol.Action.BROWSE, "session", "playlist", library, 24)
        assertEquals(request, PhonePlaybackProtocol.decodeRequest(PhonePlaybackProtocol.encode(request)))
        val trim = PhonePlaybackProtocol.Request(PhonePlaybackProtocol.Action.SET_TRIM, "session", "episode", value = 2)
        assertEquals(trim, PhonePlaybackProtocol.decodeRequest(PhonePlaybackProtocol.encode(trim)))
        assertNull(PhonePlaybackProtocol.decodeRequest("""{"action":"SET_TRIM","sessionId":"session","episodeId":"episode","value":4}""".encodeToByteArray()))
    }

    @Test
    fun `episode page and show notes round trip independently`() {
        val episode = PhonePlaybackProtocol.EpisodeDetails(0, 2000, 1000, true, false, false, "podcast")
        val page = PhonePlaybackProtocol.EpisodePage(
            title = "Episode",
            episode = episode,
            sizeInBytes = 100,
            podcast = LibraryItem("podcast", "Show"),
            archived = false,
            starred = true,
            downloadStatus = "DownloadNotRequested",
            canDeleteDownload = true,
            inUpNext = true,
            hasUpNext = false,
        )
        val replies = listOf(
            Reply(Result.OK, "session", episodePage = page),
            Reply(Result.OK, "session", showNotes = "Description\nMore details"),
        )
        for (reply in replies) {
            assertEquals(reply, PhonePlaybackProtocol.decodeReply(PhonePlaybackProtocol.encode(reply)))
        }
        assertNull(PhonePlaybackProtocol.decodeReply("""{"result":"OK","sessionId":"session"}""".encodeToByteArray())?.episodePage)
    }

    @Test
    fun `episode updates require an ID and an explicit desired state`() {
        for (action in listOf(Action.SET_STARRED, Action.SET_ARCHIVED, Action.SET_PLAYED, Action.ADD_TO_UP_NEXT)) {
            val request = Request(action, "session", "episode", value = 1)
            assertEquals(request, PhonePlaybackProtocol.decodeRequest(PhonePlaybackProtocol.encode(request)))
            assertNull(PhonePlaybackProtocol.decodeRequest("""{"action":"$action","sessionId":"session","episodeId":"episode"}""".encodeToByteArray()))
            assertNull(PhonePlaybackProtocol.decodeRequest("""{"action":"$action","sessionId":"session","value":1}""".encodeToByteArray()))
            assertNull(PhonePlaybackProtocol.decodeRequest("""{"action":"$action","sessionId":"session","episodeId":"episode","value":2}""".encodeToByteArray()))
        }
    }
}
