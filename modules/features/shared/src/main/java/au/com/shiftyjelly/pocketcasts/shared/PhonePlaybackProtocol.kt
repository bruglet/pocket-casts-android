package au.com.shiftyjelly.pocketcasts.shared

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi

object PhonePlaybackProtocol {
    const val REQUEST_PATH = "/pocket_casts_phone_playback/v1/request"
    const val UPDATE_PATH = "/pocket_casts_phone_playback/v1/update"

    private const val MAX_PAYLOAD_BYTES = 32_768
    private val moshi = Moshi.Builder().build()
    private val requestAdapter = moshi.adapter(Request::class.java)
    private val replyAdapter = moshi.adapter(Reply::class.java)

    @JsonClass(generateAdapter = false)
    enum class Action {
        SUBSCRIBE,
        UNSUBSCRIBE,
        PLAY,
        PAUSE,
        SKIP_BACK,
        SKIP_FORWARD,
        BROWSE,
        PLAY_EPISODE,
        SPEED_UP,
        SPEED_DOWN,
        SET_TRIM,
        SET_BOOST,
        VOLUME_UP,
        VOLUME_DOWN,
        GET_VOLUME,
        SET_VOLUME,
        GET_EPISODE,
        GET_SHOW_NOTES,
        SET_STARRED,
        SET_ARCHIVED,
        SET_PLAYED,
        ADD_TO_UP_NEXT,
        REMOVE_FROM_UP_NEXT,
        DOWNLOAD,
        CANCEL_DOWNLOAD,
        DELETE_DOWNLOAD,
    }

    @JsonClass(generateAdapter = false)
    enum class Result { OK, EPISODE_CHANGED, PLAYBACK_UNAVAILABLE, ACCESS_REQUIRED, INVALID_REQUEST }

    @JsonClass(generateAdapter = false)
    enum class Status { EMPTY, PAUSED, PLAYING, BUFFERING, ERROR }

    @JsonClass(generateAdapter = false)
    enum class Library { UP_NEXT, PLAYLISTS, PLAYLIST, DOWNLOADS, FILES, PODCASTS, PODCAST, STARRED }

    @JsonClass(generateAdapter = true)
    data class LibraryItem(
        val id: String,
        val title: String,
        val tintColor: Int? = null,
        val author: String? = null,
        val episode: EpisodeDetails? = null,
        val artworkPodcastIds: List<String>? = null,
    )

    @JsonClass(generateAdapter = true)
    data class EpisodeDetails(
        val publishedAtMs: Long,
        val durationMs: Int,
        val positionMs: Int,
        val inProgress: Boolean,
        val downloaded: Boolean,
        val finished: Boolean,
        val podcastId: String? = null,
        val fileTintColorIndex: Int? = null,
    )

    @JsonClass(generateAdapter = true)
    data class EpisodePage(
        val title: String,
        val episode: EpisodeDetails,
        val sizeInBytes: Long,
        val podcast: LibraryItem? = null,
        val archived: Boolean? = null,
        val starred: Boolean? = null,
        val downloadStatus: String,
        val canDeleteDownload: Boolean,
        val inUpNext: Boolean,
        val hasUpNext: Boolean,
    )

    @JsonClass(generateAdapter = true)
    data class Volume(val current: Int, val max: Int, val min: Int)

    @JsonClass(generateAdapter = true)
    data class Request(
        val action: Action,
        val sessionId: String,
        val episodeId: String? = null,
        val library: Library? = null,
        val offset: Int = 0,
        val value: Int? = null,
    ) {
        init {
            require(sessionId.isNotBlank() && sessionId.length <= 64)
            require(episodeId == null || (episodeId.isNotBlank() && episodeId.length <= 128))
            require((action == Action.BROWSE) == (library != null))
            // Nested browse requests use the ID slot for their parent.
            val needsId = when (action) {
                Action.SUBSCRIBE, Action.UNSUBSCRIBE, Action.GET_VOLUME -> false
                Action.BROWSE -> library == Library.PLAYLIST || library == Library.PODCAST
                else -> true
            }
            require(needsId == (episodeId != null))
            require(
                when (action) {
                    Action.SET_TRIM -> value != null && value in 0..3
                    Action.SET_BOOST, Action.SET_STARRED, Action.SET_ARCHIVED, Action.SET_PLAYED, Action.ADD_TO_UP_NEXT -> value == 0 || value == 1
                    Action.SET_VOLUME -> value != null && value >= 0
                    else -> value == null
                },
            )
            require(offset >= 0 && (action == Action.BROWSE || offset == 0))
        }
    }

    @JsonClass(generateAdapter = true)
    data class Reply(
        val result: Result,
        val sessionId: String? = null,
        val snapshot: Snapshot? = null,
        val items: List<LibraryItem>? = null,
        val nextOffset: Int? = null,
        val volume: Volume? = null,
        val episodePage: EpisodePage? = null,
        val showNotes: String? = null,
        val collection: LibraryItem? = null,
    )

    @JsonClass(generateAdapter = true)
    data class Snapshot(
        val revision: Long,
        val status: Status,
        val episodeId: String? = null,
        val podcastId: String? = null,
        val title: String = "",
        val podcastTitle: String? = null,
        val positionMs: Int = 0,
        val durationMs: Int = 0,
        val speed: Double = 1.0,
        val trimMode: Int = 0,
        val volumeBoost: Boolean = false,
        val tintColor: Int? = null,
    )

    fun encode(request: Request): ByteArray = requestAdapter.toJson(request).encodeToByteArray()

    fun encode(reply: Reply): ByteArray = replyAdapter.toJson(reply).encodeToByteArray()

    fun decodeRequest(bytes: ByteArray): Request? = if (bytes.size > MAX_PAYLOAD_BYTES) null else runCatching { requestAdapter.fromJson(bytes.decodeToString()) }.getOrNull()

    fun decodeReply(bytes: ByteArray): Reply? = if (bytes.size > MAX_PAYLOAD_BYTES) null else runCatching { replyAdapter.fromJson(bytes.decodeToString()) }.getOrNull()

    fun Reply.isCurrent(session: String?, latestRevision: Long): Boolean = session != null && sessionId == session && (snapshot?.revision ?: Long.MAX_VALUE) >= latestRevision
}
