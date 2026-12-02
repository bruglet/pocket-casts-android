package au.com.shiftyjelly.pocketcasts.wear.ui.player

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import au.com.shiftyjelly.pocketcasts.models.to.PlaybackEffectsData
import au.com.shiftyjelly.pocketcasts.models.type.TrimMode
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Action
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Library
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Status
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Volume
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme
import au.com.shiftyjelly.pocketcasts.wear.ui.component.LoadingScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.component.MarqueeTextMediaDisplay
import au.com.shiftyjelly.pocketcasts.wear.ui.component.NowPlayingPager
import com.google.android.horologist.audio.ui.VolumeScreen
import com.google.android.horologist.audio.ui.VolumeUiState
import com.google.android.horologist.audio.ui.components.AudioOutputUi
import com.google.android.horologist.audio.ui.volumeRotaryBehavior
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import com.google.android.horologist.compose.pager.PagerScreen
import com.google.android.horologist.media.ui.components.display.MessageMediaDisplay
import com.google.android.horologist.media.ui.screens.player.PlayerScreen
import com.google.android.horologist.media.ui.state.model.TrackPositionUiModel
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@Composable
internal fun PhoneNowPlayingScreen(
    viewModel: PhonePlaybackViewModel,
    openLibrary: (Library, String?) -> Unit,
    openEpisode: (String) -> Unit,
    openEffects: () -> Unit,
    openVolume: () -> Unit,
    openSourcePicker: () -> Unit,
    openSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = NowPlayingPager.MENU_INDEX) { NowPlayingPager.PAGE_COUNT }
    val menuColumnState = rememberResponsiveColumnState()
    val scope = rememberCoroutineScope()

    BackHandler(enabled = pagerState.currentPage != NowPlayingPager.MENU_INDEX) {
        val previousPage = pagerState.currentPage - 1
        scope.launch { pagerState.animateScrollToPage(previousPage) }
    }
    ScreenScaffold(
        scrollState = menuColumnState.takeIf { pagerState.currentPage == NowPlayingPager.MENU_INDEX },
        modifier = modifier,
    ) {
        PagerScreen(state = pagerState) { page ->
            when (page) {
                NowPlayingPager.MENU_INDEX -> PhoneLibraryMenu(
                    snapshot = state.snapshot,
                    columnState = menuColumnState,
                    browseLibrary = { openLibrary(it, null) },
                    openNowPlaying = {
                        scope.launch { pagerState.animateScrollToPage(NowPlayingScreen.PAGER_INDEX) }
                    },
                    openSourcePicker = openSourcePicker,
                    openSettings = openSettings,
                )

                NowPlayingScreen.PAGER_INDEX -> PhoneNowPlayingContent(
                    state = state,
                    setPlaying = viewModel::setPlaying,
                    skip = { forward -> viewModel.control(if (forward) Action.SKIP_FORWARD else Action.SKIP_BACK) },
                    retry = viewModel::retry,
                    openEffects = openEffects,
                    openVolume = openVolume,
                    openEpisode = openEpisode,
                )

                NowPlayingPager.UP_NEXT_INDEX -> PhoneLibraryScreen(
                    library = Library.UP_NEXT,
                    connected = state.connected,
                    connecting = state.connecting,
                    browse = viewModel::browse,
                    retryConnection = viewModel::retry,
                    openCollection = openLibrary,
                    openEpisode = openEpisode,
                    active = pagerState.settledPage == NowPlayingPager.UP_NEXT_INDEX,
                )
            }
        }
    }
}

@Composable
internal fun PhoneEffectsScreen(
    playback: PhonePlaybackUiState,
    control: (Action, Int?) -> Unit,
) {
    val snapshot = playback.snapshot?.takeIf { playback.connected }
    val effects = snapshot?.let {
        EffectsViewModel.State.Loaded(PlaybackEffectsData(it.speed, TrimMode.fromServerId(it.trimMode), it.volumeBoost))
    }
    PlaybackEffectsContent(
        columnState = rememberResponsiveColumnState(),
        state = effects ?: EffectsViewModel.State.Loading,
        increasePlaybackSpeed = { control(Action.SPEED_UP, null) },
        decreasePlaybackSpeed = { control(Action.SPEED_DOWN, null) },
        updateTrimSilence = { control(Action.SET_TRIM, it.serverId) },
        updateBoostVolume = { control(Action.SET_BOOST, if (it) 1 else 0) },
    )
}

@Composable
internal fun PhoneVolumeScreen(
    playback: PhonePlaybackUiState,
    readVolume: suspend () -> Unit,
    control: (Action, Int?) -> Unit,
    openSourcePicker: () -> Unit,
) {
    val currentReadVolume by rememberUpdatedState(readVolume)
    LaunchedEffect(playback.connected) {
        if (playback.connected) currentReadVolume()
    }
    val volume = playback.volume?.takeIf { playback.connected }
    val volumeUi = volume.toUiState()
    val focusRequester = remember { FocusRequester() }
    ScreenScaffold(timeText = {}) {
        VolumeScreen(
            volume = { volumeUi },
            audioOutputUi = AudioOutputUi(
                displayName = stringResource(LR.string.wear_playback_source),
                imageVector = ImageVector.vectorResource(playSourceIcon(phoneMode = true)),
                isConnected = true,
            ),
            increaseVolume = { if (volume != null) control(Action.VOLUME_UP, null) },
            decreaseVolume = { if (volume != null) control(Action.VOLUME_DOWN, null) },
            onAudioOutputClick = openSourcePicker,
            modifier = Modifier
                .requestFocusOnHierarchyActive()
                .rotaryScrollable(
                    behavior = volumeRotaryBehavior(
                        volumeUiStateProvider = { volumeUi },
                        onRotaryVolumeInput = { if (volume != null) control(Action.SET_VOLUME, it) },
                    ),
                    focusRequester = focusRequester,
                ),
        )
    }
}

@Composable
private fun PhoneNowPlayingContent(
    state: PhonePlaybackUiState,
    setPlaying: (Boolean) -> Unit,
    skip: (Boolean) -> Unit,
    retry: () -> Unit,
    openEffects: () -> Unit,
    openVolume: () -> Unit,
    openEpisode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.connecting) {
        LoadingScreen(modifier)
        return
    }
    if (!state.connected) {
        PhonePlaybackError(
            message = if (state.accessRequired) LR.string.wear_phone_playback_requires_plus else LR.string.wear_phone_playback_disconnected,
            retry = retry,
            modifier = modifier,
        )
        return
    }
    val snapshot = state.snapshot
    val message = when {
        state.commandFailed -> LR.string.wear_phone_playback_command_failed
        snapshot?.status == Status.ERROR -> LR.string.podcast_episode_playback_error
        snapshot?.episodeId == null -> LR.string.empty_play_state
        else -> null
    }

    PlayerScreen(
        modifier = modifier,
        mediaDisplay = {
            if (snapshot?.episodeId != null) {
                MarqueeTextMediaDisplay(
                    title = snapshot.title,
                    artist = message?.let { stringResource(it) } ?: snapshot.podcastTitle,
                    modifier = Modifier.clickable(enabled = state.connected) { snapshot.episodeId?.let(openEpisode) },
                    isPlaybackError = snapshot.status == Status.ERROR,
                    artistIcon = {
                        Icon(
                            painter = painterResource(playSourceIcon(phoneMode = true)),
                            contentDescription = stringResource(LR.string.wear_phone_playback_phone),
                            modifier = Modifier.size(14.dp),
                        )
                    },
                )
            } else if (message != null) {
                MessageMediaDisplay(message = stringResource(message), modifier = Modifier)
            }
        },
        controlButtons = {
            if (snapshot?.episodeId != null) {
                WearPlaybackControls(
                    onPlayButtonClick = { setPlaying(true) },
                    onPauseButtonClick = { setPlaying(false) },
                    playing = snapshot.status == Status.PLAYING || snapshot.status == Status.BUFFERING,
                    trackPositionUiModel = phoneTrackPosition(state),
                    playPauseButtonEnabled = state.canControl,
                    onSeekBackButtonClick = { skip(false) },
                    seekBackButtonEnabled = state.canControl,
                    onSeekForwardButtonClick = { skip(true) },
                    seekForwardButtonEnabled = state.canControl,
                )
            }
        },
        buttons = {
            if (snapshot?.episodeId != null) {
                NowPlayingSettingsButtons(
                    volumeUiState = state.volume.toUiState(),
                    onVolumeClick = openVolume,
                    onEffectsClick = openEffects,
                    enabled = state.canControl,
                )
            }
        },
        background = {
            if (snapshot?.episodeId != null) PodcastColorBackground(snapshot.tintColor, Theme.ThemeType.DARK)
        },
    )
}

@Composable
internal fun PhonePlaybackError(
    @StringRes message: Int,
    retry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlayerScreen(
        modifier = modifier,
        mediaDisplay = { MessageMediaDisplay(message = stringResource(message), modifier = Modifier) },
        controlButtons = { CompactChip(label = { Text(stringResource(LR.string.retry)) }, onClick = retry) },
        buttons = {},
        background = {},
    )
}

private fun Volume?.toUiState() = this?.let { VolumeUiState(current = it.current, max = it.max, min = it.min) } ?: VolumeUiState.Unknown

@Composable
private fun phoneTrackPosition(state: PhonePlaybackUiState): TrackPositionUiModel {
    val snapshot = state.snapshot ?: return TrackPositionUiModel.Hidden
    if (state.connected && snapshot.status == Status.BUFFERING) return TrackPositionUiModel.Loading()
    val duration = snapshot.durationMs
    if (duration <= 0) return TrackPositionUiModel.Hidden
    val position by produceState(state.positionAt(SystemClock.elapsedRealtime()), state.snapshot, state.connected) {
        value = state.positionAt(SystemClock.elapsedRealtime())
        while (state.connected && snapshot.status == Status.PLAYING && value < duration) {
            delay(1_000)
            value = state.positionAt(SystemClock.elapsedRealtime())
        }
    }
    return TrackPositionUiModel.Actual(
        percent = position.toFloat() / duration,
        duration = duration.milliseconds,
        position = position.milliseconds,
        shouldAnimate = false,
    )
}
