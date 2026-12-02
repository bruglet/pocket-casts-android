package au.com.shiftyjelly.pocketcasts.wear.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import au.com.shiftyjelly.pocketcasts.models.type.EpisodeDownloadStatus
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Action
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.EpisodePage
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Reply
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Result
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Status
import au.com.shiftyjelly.pocketcasts.wear.ui.component.LoadingScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.component.ObtainConfirmationScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.component.ScreenHeaderChip
import au.com.shiftyjelly.pocketcasts.wear.ui.component.WatchListChip
import au.com.shiftyjelly.pocketcasts.wear.ui.episode.EpisodeScreenContent
import au.com.shiftyjelly.pocketcasts.wear.ui.episode.EpisodeScreenInfo
import au.com.shiftyjelly.pocketcasts.wear.ui.episode.EpisodeViewModel
import au.com.shiftyjelly.pocketcasts.wear.ui.episode.UpNextOptionsScreen
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import java.util.Date
import kotlinx.coroutines.launch
import au.com.shiftyjelly.pocketcasts.images.R as IR
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@Composable
internal fun PhoneEpisodeScreen(
    episodeId: String,
    playback: PhonePlaybackUiState,
    request: suspend (Action, String, Int?) -> Reply?,
    control: (Action, String) -> Unit,
    openPodcast: (String) -> Unit,
    retryConnection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val currentRequest by rememberUpdatedState(request)
    var page by remember(episodeId) { mutableStateOf<EpisodePage?>(null) }
    var notes by remember(episodeId) { mutableStateOf<String?>(null) }
    var error by remember(episodeId) { mutableStateOf<Int?>(null) }
    var busy by remember(episodeId) { mutableStateOf(false) }
    var retry by remember(episodeId) { mutableIntStateOf(0) }
    var panel by remember(episodeId) { mutableStateOf(Panel.DETAILS) }
    val closePanel = { panel = Panel.DETAILS }
    val columnState = rememberResponsiveColumnState(
        verticalArrangement = Arrangement.spacedBy(0.dp, Alignment.Top),
    )

    BackHandler(enabled = panel != Panel.DETAILS, onBack = closePanel)
    LaunchedEffect(episodeId, playback.connected, playback.snapshot?.episodeId, retry) {
        if (playback.connected) {
            error = null
            val reply = currentRequest(Action.GET_EPISODE, episodeId, null)
            if (reply?.result == Result.OK && reply.episodePage != null) {
                page = reply.episodePage
            } else {
                error = if (reply?.result == Result.EPISODE_CHANGED) LR.string.episode_not_found else LR.string.wear_phone_episode_load_failed
            }
        }
    }
    LaunchedEffect(episodeId, playback.connected, retry) {
        if (playback.connected) {
            notes = currentRequest(Action.GET_SHOW_NOTES, episodeId, null)?.showNotes
        }
    }

    fun update(action: Action, value: Int? = null) {
        if (!playback.connected || playback.busy || busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val reply = request(action, episodeId, value)
                if (reply?.result == Result.OK && reply.episodePage != null) {
                    page = reply.episodePage
                } else {
                    error = LR.string.wear_phone_playback_command_failed
                }
            } finally {
                busy = false
            }
        }
    }

    val details = page
    val loadError = error
    if (playback.connecting || (playback.connected && details == null && loadError == null)) {
        LoadingScreen(modifier)
        return
    }
    if (!playback.connected || details == null) {
        ScalingLazyColumn(columnState = columnState, modifier = modifier) {
            item {
                ScreenHeaderChip(
                    when {
                        playback.accessRequired -> LR.string.wear_phone_playback_requires_plus
                        !playback.connected -> LR.string.wear_phone_playback_disconnected
                        else -> checkNotNull(loadError)
                    },
                )
            }
            item {
                WatchListChip(title = stringResource(LR.string.retry), onClick = {
                    if (playback.connected) retry++ else retryConnection()
                })
            }
        }
        return
    }

    when (panel) {
        Panel.QUEUE_OPTIONS -> UpNextOptionsScreen(
            upNextOptions = listOf(
                EpisodeViewModel.UpNextOption(IR.drawable.ic_upnext_playnext, LR.string.play_next) { update(Action.ADD_TO_UP_NEXT, 0) },
                EpisodeViewModel.UpNextOption(IR.drawable.ic_upnext_playlast, LR.string.play_last) { update(Action.ADD_TO_UP_NEXT, 1) },
            ),
            onComplete = closePanel,
        )

        Panel.DELETE_DOWNLOAD -> ObtainConfirmationScreen(
            text = stringResource(LR.string.podcast_remove_downloaded_file),
            onConfirm = {
                update(Action.DELETE_DOWNLOAD)
                closePanel()
            },
            onCancel = closePanel,
        )

        Panel.DETAILS -> {
            val current = playback.snapshot?.takeIf { it.episodeId == episodeId }
            val playing = current?.status == Status.PLAYING || current?.status == Status.BUFFERING
            val episode = details.episode
            val downloadStatus = EpisodeDownloadStatus.entries.firstOrNull { it.name == details.downloadStatus }
                ?: EpisodeDownloadStatus.DownloadNotRequested
            val errorText = error ?: LR.string.wear_phone_playback_command_failed.takeIf { playback.commandFailed }
            ScreenScaffold(scrollState = columnState, modifier = modifier) {
                EpisodeScreenContent(
                    columnState = columnState,
                    info = EpisodeScreenInfo(
                        title = details.title,
                        podcastTitle = details.podcast?.title,
                        publishedDate = remember(episode.publishedAtMs) { Date(episode.publishedAtMs) },
                        positionMs = current?.positionMs ?: episode.positionMs,
                        durationMs = current?.durationMs ?: episode.durationMs,
                        inProgress = episode.inProgress,
                        sizeInBytes = details.sizeInBytes,
                        downloadStatus = downloadStatus,
                        isPlaying = playing,
                        inUpNext = details.inUpNext,
                        tintColor = (details.podcast?.tintColor ?: current?.tintColor)?.let(::Color),
                        showNotes = notes,
                        isArchived = details.archived,
                        isStarred = details.starred,
                        isFinished = episode.finished,
                        error = errorText?.let { EpisodeViewModel.State.Loaded.ErrorData(it, IR.drawable.ic_failedwarning, null) },
                    ),
                    onOpenPodcast = details.podcast?.let { podcast -> { openPodcast(podcast.id) } },
                    onDownload = when {
                        downloadStatus.isCancellable -> {
                            { update(Action.CANCEL_DOWNLOAD) }
                        }

                        !episode.downloaded -> {
                            { update(Action.DOWNLOAD) }
                        }

                        details.canDeleteDownload -> {
                            { panel = Panel.DELETE_DOWNLOAD }
                        }

                        else -> null
                    },
                    onPlay = {
                        if (!busy) {
                            val action = when {
                                playing -> Action.PAUSE
                                current != null -> Action.PLAY
                                else -> Action.PLAY_EPISODE
                            }
                            control(action, episodeId)
                        }
                    },
                    onQueue = {
                        when {
                            details.inUpNext -> update(Action.REMOVE_FROM_UP_NEXT)
                            details.hasUpNext -> panel = Panel.QUEUE_OPTIONS
                            else -> update(Action.ADD_TO_UP_NEXT, 0)
                        }
                    },
                    onArchive = { update(Action.SET_ARCHIVED, if (details.archived == true) 0 else 1) },
                    onStar = { update(Action.SET_STARRED, if (details.starred == true) 0 else 1) },
                    onTogglePlaybackStatus = { update(Action.SET_PLAYED, if (episode.finished) 0 else 1) },
                )
            }
        }
    }
}

private enum class Panel { DETAILS, QUEUE_OPTIONS, DELETE_DOWNLOAD }
