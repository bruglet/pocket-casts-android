package au.com.shiftyjelly.pocketcasts

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.core.text.parseAsHtml
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.coroutines.di.ApplicationScope
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.models.to.PlaybackEffectsData
import au.com.shiftyjelly.pocketcasts.models.type.SignInState
import au.com.shiftyjelly.pocketcasts.models.type.TrimMode
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.download.DownloadQueue
import au.com.shiftyjelly.pocketcasts.repositories.download.DownloadType
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager.LastChangeFrom
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackState
import au.com.shiftyjelly.pocketcasts.repositories.playback.UpNextPosition
import au.com.shiftyjelly.pocketcasts.repositories.playlist.Playlist
import au.com.shiftyjelly.pocketcasts.repositories.playlist.PlaylistManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.UserEpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.shownotes.ShowNotesManager
import au.com.shiftyjelly.pocketcasts.repositories.sync.SyncManager
import au.com.shiftyjelly.pocketcasts.servers.shownotes.ShowNotesState
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Action
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.EpisodeDetails
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.EpisodePage
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Library
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.LibraryItem
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Reply
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Result
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Snapshot
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Status
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Volume
import au.com.shiftyjelly.pocketcasts.utils.extensions.roundedSpeed
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.wearable.Wearable
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.asFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

@Singleton
class WearPhonePlayback @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val playback: PlaybackManager,
    private val settings: Settings,
    private val syncManager: SyncManager,
    private val episodeManager: EpisodeManager,
    private val podcastManager: PodcastManager,
    private val playlistManager: PlaylistManager,
    private val userEpisodeManager: UserEpisodeManager,
    private val downloadQueue: DownloadQueue,
    private val showNotesManager: ShowNotesManager,
) {
    // Persist only routing information so a restarted phone can resume sending updates.
    private val preferences = context.getSharedPreferences("wear_phone_playback_sessions", Context.MODE_PRIVATE)
    private val sessions = MutableStateFlow(
        preferences.all.mapNotNull { (node, value) ->
            (value as? String)?.let { node to it }
        }.toMap(),
    )
    private val requests = Mutex()

    fun start() {
        scope.launch {
            var lastRevision: Long? = null
            var lastSessions = emptyMap<String, String>()
            val playbackChanges = playback.playbackStateFlow
                .map { state -> state.toWearSnapshot() to state.lastChangeFrom }
                .distinctUntilChanged { (previous, _), (current, reason) -> !current.hasWearChangeSince(previous, reason) }
            combine(
                playbackChanges,
                sessions,
                settings.cachedSubscription.flow,
                syncManager.isLoggedInObservable.asFlow(),
            ) { (snapshot, _), activeSessions, _, _ -> snapshot to activeSessions }
                .conflate()
                .collect { (snapshot, activeSessions) ->
                    if (activeSessions.isEmpty()) {
                        lastRevision = null
                        lastSessions = emptyMap()
                        return@collect
                    }

                    val allowed = canControlPlayback()
                    val recipients = if (!allowed || snapshot.revision != lastRevision) {
                        activeSessions
                    } else {
                        activeSessions.filter { (node, id) -> lastSessions[node] != id }
                    }
                    lastSessions = activeSessions
                    lastRevision = snapshot.revision

                    for ((node, id) in recipients) {
                        val result = if (allowed) Result.OK else Result.ACCESS_REQUIRED
                        val acknowledged = sendUpdate(node, Reply(result, id, snapshot.takeIf { allowed }))
                        if (!acknowledged || !allowed) {
                            requests.withLock {
                                if (sessions.value[node] == id) setSession(node, null)
                            }
                        }
                    }
                }
        }
    }

    fun handleRequest(node: String, bytes: ByteArray): Task<ByteArray> {
        val response = TaskCompletionSource<ByteArray>()
        scope.launch(Dispatchers.Main.immediate) {
            try {
                val request = PhonePlaybackProtocol.decodeRequest(bytes)
                val reply = if (request?.action == Action.GET_SHOW_NOTES) {
                    withContext(Dispatchers.IO) { readShowNotes(node, request) }
                } else {
                    requests.withLock { handle(node, request) }
                }
                response.setResult(PhonePlaybackProtocol.encode(reply))
            } catch (exception: Exception) {
                Timber.w(exception, "Wear phone playback request failed")
                response.trySetException(exception)
            }
        }
        return response.task
    }

    private suspend fun handle(node: String, request: PhonePlaybackProtocol.Request?): Reply {
        request ?: return Reply(Result.INVALID_REQUEST)
        val id = request.sessionId
        if (request.action == Action.UNSUBSCRIBE) {
            if (sessions.value[node] == id) setSession(node, null)
            return Reply(Result.OK, id)
        }
        if (!canControlPlayback()) return Reply(Result.ACCESS_REQUIRED, id)

        if (request.action == Action.SUBSCRIBE) {
            setSession(node, id)
            return Reply(Result.OK, id, playback.playbackStateFlow.first().toWearSnapshot())
        }
        if (sessions.value[node] != id) return Reply(Result.INVALID_REQUEST, id)

        if (request.action == Action.BROWSE) return withContext(Dispatchers.Default) { browse(request) }

        if (request.action == Action.GET_VOLUME) {
            return Reply(Result.OK, id, volume = context.getSystemService(AudioManager::class.java).mediaVolume())
        }

        val episodeId = requireNotNull(request.episodeId)
        when (request.action) {
            Action.GET_EPISODE, Action.SET_STARRED, Action.SET_ARCHIVED, Action.SET_PLAYED,
            Action.ADD_TO_UP_NEXT, Action.REMOVE_FROM_UP_NEXT, Action.DOWNLOAD, Action.CANCEL_DOWNLOAD,
            Action.DELETE_DOWNLOAD,
            -> return withContext(Dispatchers.IO) { handleEpisode(request, episodeId) }

            else -> Unit
        }
        if (request.action == Action.PLAY_EPISODE) {
            val current = playback.playbackStateFlow.first().toWearSnapshot()
            val episode = episodeManager.findEpisodeByUuid(episodeId) ?: return Reply(Result.EPISODE_CHANGED, id, current)
            if (!episode.isDownloaded && playback.shouldWarnAboutPlayback(episodeId)) {
                return Reply(Result.PLAYBACK_UNAVAILABLE, id, current)
            }
            val (result, state) = playback.playEpisodeForWear(episode)
            if (!canControlPlayback()) return Reply(Result.ACCESS_REQUIRED, id)
            return Reply(result, id, state.toWearSnapshot())
        }
        val current = playback.playbackStateFlow.first()
        if (request.action == Action.VOLUME_UP || request.action == Action.VOLUME_DOWN || request.action == Action.SET_VOLUME) {
            if (current.episodeUuid != episodeId) return Reply(Result.EPISODE_CHANGED, id, current.toWearSnapshot())
            val audio = context.getSystemService(AudioManager::class.java)
            if (request.action == Action.SET_VOLUME) {
                val volume = audio.mediaVolume()
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, requireNotNull(request.value).coerceIn(volume.min, volume.max), 0)
            } else {
                val direction = if (request.action == Action.VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
            }
            return Reply(Result.OK, id, current.toWearSnapshot(), volume = audio.mediaVolume())
        }
        val currentEffects = PlaybackEffectsData(current.playbackSpeed, current.trimMode, current.isVolumeBoosted)
        val effects = when (request.action) {
            Action.SPEED_UP -> currentEffects.copy(playbackSpeed = (current.playbackSpeed + 0.1).roundedSpeed())
            Action.SPEED_DOWN -> currentEffects.copy(playbackSpeed = (current.playbackSpeed - 0.1).roundedSpeed())
            Action.SET_TRIM -> currentEffects.copy(trimMode = TrimMode.fromServerId(requireNotNull(request.value)))
            Action.SET_BOOST -> currentEffects.copy(isVolumeBoosted = request.value == 1)
            else -> null
        }
        if (effects != null) {
            if (current.episodeUuid != episodeId) return Reply(Result.EPISODE_CHANGED, id, current.toWearSnapshot())
            val updatedEffects = effects.toEffects()
            val podcast = current.podcast
            withContext(Dispatchers.IO) {
                if (podcast?.overrideGlobalEffects == true) {
                    podcastManager.updateEffectsBlocking(podcast, updatedEffects)
                } else {
                    settings.globalPlaybackEffects.set(updatedEffects, updateModifiedAt = true)
                }
            }
            if (playback.getCurrentEpisode()?.uuid != episodeId) {
                return Reply(Result.EPISODE_CHANGED, id, playback.playbackStateFlow.first().toWearSnapshot())
            }
            playback.updatePlayerEffects(updatedEffects)
            val updated = withTimeoutOrNull(4_000) {
                playback.playbackStateFlow.first {
                    it.episodeUuid != episodeId || PlaybackEffectsData(it.playbackSpeed, it.trimMode, it.isVolumeBoosted) == effects
                }
            }
            val result = when {
                updated == null -> Result.PLAYBACK_UNAVAILABLE
                updated.episodeUuid != episodeId -> Result.EPISODE_CHANGED
                else -> Result.OK
            }
            return Reply(result, id, (updated ?: current).toWearSnapshot())
        }
        val (result, state) = playback.applyWearPlaybackCommand(request.action, episodeId)
        if (!canControlPlayback()) return Reply(Result.ACCESS_REQUIRED, id)
        return Reply(result, id, state.toWearSnapshot())
    }

    private suspend fun readShowNotes(node: String, request: PhonePlaybackProtocol.Request): Reply {
        val id = request.sessionId
        if (!canControlPlayback()) return Reply(Result.ACCESS_REQUIRED, id)
        if (sessions.value[node] != id) return Reply(Result.INVALID_REQUEST, id)
        val episode = episodeManager.findEpisodeByUuid(requireNotNull(request.episodeId)) as? PodcastEpisode
            ?: return Reply(Result.OK, id)
        val notes = withTimeoutOrNull(4_000) {
            showNotesManager.loadShowNotes(episode.podcastUuid, episode.uuid)
        } as? ShowNotesState.Loaded
        val text = (notes?.showNotes ?: episode.episodeDescription).parseAsHtml().toString().trim()
        if (!canControlPlayback()) return Reply(Result.ACCESS_REQUIRED, id)
        if (sessions.value[node] != id) return Reply(Result.INVALID_REQUEST, id)
        return Reply(Result.OK, id, showNotes = text.take(4_000).ifBlank { null })
    }

    private suspend fun handleEpisode(request: PhonePlaybackProtocol.Request, episodeId: String): Reply {
        val id = request.sessionId
        val episode = episodeManager.findEpisodeByUuid(episodeId) ?: return Reply(Result.EPISODE_CHANGED, id)
        val source = SourceView.EPISODE_DETAILS
        val enable = request.value == 1
        when (request.action) {
            Action.GET_EPISODE -> Unit

            Action.SET_STARRED -> {
                if (episode !is PodcastEpisode) return Reply(Result.INVALID_REQUEST, id)
                if (episode.isStarred != enable) episodeManager.starEpisode(episode, enable, source)
            }

            Action.SET_ARCHIVED -> {
                if (episode !is PodcastEpisode) return Reply(Result.INVALID_REQUEST, id)
                if (episode.isArchived != enable) {
                    if (enable) episodeManager.archiveBlocking(episode, playback) else episodeManager.unarchiveBlocking(episode)
                }
            }

            Action.SET_PLAYED -> if (episode.isFinished != enable) {
                if (enable) episodeManager.markAsPlayedBlocking(episode, playback, podcastManager) else episodeManager.markAsNotPlayedBlocking(episode)
            }

            Action.ADD_TO_UP_NEXT -> if (!isInUpNext(episode)) {
                playback.play(if (enable) UpNextPosition.LAST else UpNextPosition.NEXT, episode, source)
            }

            Action.REMOVE_FROM_UP_NEXT -> if (isInUpNext(episode)) {
                playback.removeEpisode(episode, source)
                val removed = withTimeoutOrNull(3_000) {
                    playback.upNextQueue.changesFlow.first { !isInUpNext(episode) }
                }
                if (removed == null) return Reply(Result.PLAYBACK_UNAVAILABLE, id)
            }

            Action.DOWNLOAD -> if (!episode.isDownloaded && !episode.isDownloadCancellable) {
                episodeManager.clearPlaybackErrorBlocking(episode)
                downloadQueue.enqueue(episodeId, DownloadType.UserTriggered(waitForWifi = false), source).join()
            }

            Action.CANCEL_DOWNLOAD -> if (episode.isDownloadCancellable) downloadQueue.cancel(episodeId, source).join()

            Action.DELETE_DOWNLOAD -> if (episode.isDownloaded) {
                if (!episode.canRemoveWearDownload()) return Reply(Result.INVALID_REQUEST, id)
                episodeManager.disableAutoDownload(episode)
                downloadQueue.cancel(episodeId, source).join()
            }

            else -> error("Unexpected episode action: ${request.action}")
        }
        if (!canControlPlayback()) return Reply(Result.ACCESS_REQUIRED, id)
        val updated = if (request.action == Action.GET_EPISODE) {
            episode
        } else {
            episodeManager.findEpisodeByUuid(episodeId)
                ?: return Reply(Result.EPISODE_CHANGED, id)
        }
        val podcast = (updated as? PodcastEpisode)?.let { podcastManager.findPodcastByUuid(it.podcastUuid) }
        return Reply(
            Result.OK,
            id,
            episodePage = EpisodePage(
                title = updated.title.take(384),
                episode = updated.toWearEpisodeDetails(),
                sizeInBytes = updated.sizeInBytes,
                podcast = podcast?.toWearLibraryItem(),
                archived = (updated as? PodcastEpisode)?.isArchived,
                starred = (updated as? PodcastEpisode)?.isStarred,
                downloadStatus = updated.downloadStatus.name,
                canDeleteDownload = updated.canRemoveWearDownload(),
                inUpNext = isInUpNext(updated),
                hasUpNext = playback.upNextQueue.queueEpisodes.isNotEmpty(),
            ),
        )
    }

    private fun isInUpNext(episode: BaseEpisode): Boolean = playback.upNextQueue.isCurrentEpisode(episode) || playback.upNextQueue.queueEpisodes.any { it.uuid == episode.uuid }

    private suspend fun browse(request: PhonePlaybackProtocol.Request): Reply {
        val id = request.sessionId
        var collection: LibraryItem? = null
        val items = when (requireNotNull(request.library)) {
            Library.PODCASTS -> podcastManager.findSubscribedSorted().asSequence().map { it.toWearLibraryItem() }

            Library.PODCAST -> {
                val podcast = podcastManager.findPodcastByUuid(requireNotNull(request.episodeId))
                    ?: return Reply(Result.INVALID_REQUEST, id)
                collection = podcast.toWearLibraryItem()
                val episodes = episodeManager.findEpisodesByPodcastOrdered(podcast).filterNot { it.isArchived }
                val sorted = podcast.grouping.sortFunction?.let { episodes.sortedByDescending(it) } ?: episodes
                sorted.asSequence().map { it.toWearLibraryItem() }
            }

            Library.UP_NEXT -> playback.upNextQueue.queueEpisodes.asSequence().map { it.toWearLibraryItem() }

            Library.DOWNLOADS -> episodeManager.findDownloadEpisodesFlow().first().asSequence().filterNot { it.isArchived }.map { it.toWearLibraryItem() }

            Library.FILES -> userEpisodeManager.userEpisodesSortedFlow(settings.cloudSortOrder.value).first().asSequence().filterNot { it.isArchived }.map { it.toWearLibraryItem() }

            Library.STARRED -> episodeManager.findStarredEpisodesFlow().first().asSequence().filterNot { it.isArchived }.map { it.toWearLibraryItem() }

            Library.PLAYLISTS -> playlistManager.playlistPreviewsFlow().first().asSequence().map { LibraryItem(it.uuid, it.title) }

            Library.PLAYLIST -> {
                val list = playlistManager.playlistPreviewsFlow().first().find { it.uuid == request.episodeId }
                    ?: return Reply(Result.INVALID_REQUEST, id)
                collection = LibraryItem(list.uuid, list.title.take(384))
                val playlist = when (list.type) {
                    Playlist.Type.Manual -> playlistManager.manualPlaylistFlow(list.uuid).first()
                    Playlist.Type.Smart -> playlistManager.smartPlaylistFlow(list.uuid).first()
                }
                playlist?.episodes.orEmpty().asSequence().mapNotNull { it.toPodcastEpisode() }.filterNot { it.isArchived }.map { it.toWearLibraryItem() }
            }
        }
        if (!canControlPlayback()) return Reply(Result.ACCESS_REQUIRED, id)
        val window = items.drop(request.offset).take(25).toList()
        val page = window.take(24).map { item ->
            val artwork = if (request.library == Library.PLAYLISTS) {
                val artworkFlow = playlistManager.getArtworkUuidsFlow(item.id)
                if (artworkFlow.value == null) playlistManager.refreshArtworkUuids(item.id)
                artworkFlow.value?.take(4)
            } else {
                null
            }
            item.copy(title = item.title.take(96), artworkPodcastIds = artwork)
        }
        if (!canControlPlayback()) return Reply(Result.ACCESS_REQUIRED, id)
        return Reply(Result.OK, id, items = page, nextOffset = (request.offset + page.size).takeIf { window.size > page.size }, collection = collection)
    }

    private fun canControlPlayback(): Boolean = syncManager.isLoggedIn() && SignInState.SignedIn("", settings.cachedSubscription.value).isSignedInAsPlusOrPatron

    private fun setSession(node: String, id: String?) {
        sessions.value = if (id == null) sessions.value - node else sessions.value + (node to id)
        preferences.edit().putString(node, id).apply()
    }

    private suspend fun sendUpdate(node: String, reply: Reply): Boolean = try {
        withTimeoutOrNull(5_000) {
            val acknowledgement = Wearable.getMessageClient(context)
                .sendRequest(node, PhonePlaybackProtocol.UPDATE_PATH, PhonePlaybackProtocol.encode(reply))
                .await()
            acknowledgement.contentEquals(byteArrayOf(1))
        } ?: false
    } catch (exception: ApiException) {
        Timber.d(exception, "Watch phone playback session is unavailable")
        false
    }
}

private fun AudioManager.mediaVolume() = Volume(
    current = getStreamVolume(AudioManager.STREAM_MUSIC),
    max = getStreamMaxVolume(AudioManager.STREAM_MUSIC),
    min = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) getStreamMinVolume(AudioManager.STREAM_MUSIC) else 0,
)

private fun BaseEpisode.toWearLibraryItem() = LibraryItem(
    id = uuid,
    title = title,
    episode = toWearEpisodeDetails(),
)

private fun BaseEpisode.toWearEpisodeDetails() = EpisodeDetails(
    publishedAtMs = publishedDate.time,
    durationMs = durationMs,
    positionMs = playedUpToMs,
    inProgress = isInProgress,
    downloaded = isDownloaded,
    finished = isFinished,
    podcastId = (this as? PodcastEpisode)?.podcastUuid,
    fileTintColorIndex = (this as? UserEpisode)?.tintColorIndex,
)

private fun Podcast.toWearLibraryItem() = LibraryItem(uuid, title.take(384), tintColorForDarkBg, author.take(64))

private fun BaseEpisode.canRemoveWearDownload() = this is PodcastEpisode || (this is UserEpisode && isUploaded)

internal suspend fun PlaybackManager.playEpisodeForWear(episode: BaseEpisode): Pair<Result, PlaybackState> {
    val states = playbackStateFlow
    val previous = states.first()
    playNowSuspend(episode)
    // The queue starts loading playback asynchronously. Wait for the selected episode.
    val changed = withTimeoutOrNull(4_000) {
        states.first { state ->
            val failed = state.isError || state.wasWearPlaybackStartRefused()
            state.episodeUuid == episode.uuid && (state.isPlaying || (state != previous && failed))
        }
    } ?: return Result.PLAYBACK_UNAVAILABLE to states.first()

    val result = if (changed.isPlaying && !changed.wasWearPlaybackStartRefused()) Result.OK else Result.PLAYBACK_UNAVAILABLE
    return result to changed
}

private fun PlaybackState.wasWearPlaybackStartRefused(): Boolean = lastChangeFrom == LastChangeFrom.OnForegroundServiceRefused.value

internal suspend fun PlaybackManager.applyWearPlaybackCommand(action: Action, episodeId: String): Pair<Result, PlaybackState> {
    val state = playbackStateFlow.first()
    if (state.isEmpty || state.episodeUuid != episodeId || getCurrentEpisode()?.uuid != episodeId) {
        return Result.EPISODE_CHANGED to state
    }
    when (action) {
        Action.SKIP_BACK -> skipBackwardSuspend()
        Action.SKIP_FORWARD -> skipForwardSuspend()
        else -> Unit
    }
    if (action == Action.SKIP_BACK || action == Action.SKIP_FORWARD) return Result.OK to playbackStateFlow.first()

    val play = action == Action.PLAY
    if (play == state.isPlaying) return Result.OK to state

    if (play) {
        if (shouldWarnAboutPlayback()) return Result.PLAYBACK_UNAVAILABLE to state
        playQueueSuspend()
    } else {
        pauseSuspend()
    }
    val changed = withTimeoutOrNull(4_000) {
        playbackStateFlow.first {
            it.episodeUuid != episodeId || it.isPlaying == play || it.isError ||
                it.wasWearPlaybackStartRefused()
        }
    } ?: return Result.PLAYBACK_UNAVAILABLE to playbackStateFlow.first()
    val result = when {
        changed.episodeUuid != episodeId -> Result.EPISODE_CHANGED
        changed.isPlaying != play || changed.isError -> Result.PLAYBACK_UNAVAILABLE
        else -> Result.OK
    }
    return result to changed
}

internal fun PlaybackState.toWearSnapshot(revision: Long = SystemClock.elapsedRealtimeNanos()): Snapshot = Snapshot(
    revision = revision,
    status = when {
        isEmpty -> Status.EMPTY
        isError || wasWearPlaybackStartRefused() -> Status.ERROR
        isPlaying && isBuffering -> Status.BUFFERING
        isPlaying -> Status.PLAYING
        else -> Status.PAUSED
    },
    episodeId = episodeUuid.takeUnless { isEmpty || it.isBlank() },
    podcastId = podcast?.uuid,
    title = title,
    podcastTitle = podcast?.title,
    positionMs = positionMs.coerceAtLeast(0),
    durationMs = durationMs.coerceAtLeast(0),
    speed = playbackSpeed,
    trimMode = trimMode.serverId,
    volumeBoost = isVolumeBoosted,
    tintColor = podcast?.getTintColor(isDarkTheme = true),
)

internal fun Snapshot.hasWearChangeSince(previous: Snapshot?, lastChangeFrom: String?): Boolean {
    if (previous == null) return true
    if (copy(revision = 0, positionMs = 0) != previous.copy(revision = 0, positionMs = 0)) return true
    return positionMs != previous.positionMs && (
        lastChangeFrom == LastChangeFrom.OnSeekComplete.value ||
            lastChangeFrom == LastChangeFrom.OnUserSeeking.value ||
            lastChangeFrom == LastChangeFrom.OnUpdatePausedPlaybackState.value
        )
}
