package au.com.shiftyjelly.pocketcasts.wear.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.wear.tooling.preview.devices.WearDevices
import au.com.shiftyjelly.pocketcasts.compose.CallOnce
import au.com.shiftyjelly.pocketcasts.repositories.playback.UpNextQueue
import au.com.shiftyjelly.pocketcasts.wear.theme.WearAppTheme
import au.com.shiftyjelly.pocketcasts.wear.ui.component.PullToRefresh
import au.com.shiftyjelly.pocketcasts.wear.ui.component.WatchListChip
import au.com.shiftyjelly.pocketcasts.wear.ui.downloads.DownloadsScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.player.playSourceIcon
import au.com.shiftyjelly.pocketcasts.wear.ui.playlists.PlaylistsScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.podcasts.PodcastsScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.settings.SettingsScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.starred.StarredScreen
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScalingLazyColumnState
import au.com.shiftyjelly.pocketcasts.images.R as IR
import au.com.shiftyjelly.pocketcasts.localization.R as LR

object WatchListScreen {
    const val ROUTE = "watch_list_screen"
}

@Composable
fun WatchListScreen(
    columnState: ScalingLazyColumnState,
    navigateToRoute: (String) -> Unit,
    toNowPlaying: () -> Unit,
    openSourcePicker: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WatchListScreenViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val upNextState = state.upNextQueue

    CallOnce {
        viewModel.onShown()
    }

    PullToRefresh(
        state = state.refreshState,
        onRefresh = { viewModel.refreshPodcasts() },
        modifier = modifier,
    ) {
        WatchListContent(
            columnState = columnState,
            phoneMode = false,
            browsePodcasts = {
                viewModel.onPodcastsClicked()
                navigateToRoute(PodcastsScreen.ROUTE_HOME_FOLDER)
            },
            browseDownloads = {
                viewModel.onDownloadsClicked()
                navigateToRoute(DownloadsScreen.ROUTE)
            },
            browsePlaylists = {
                viewModel.onPlaylistsClicked()
                navigateToRoute(PlaylistsScreen.ROUTE)
            },
            browseFiles = {
                viewModel.onFilesClicked()
                navigateToRoute(FilesScreen.ROUTE)
            },
            browseStarred = {
                viewModel.onStarredClicked()
                navigateToRoute(StarredScreen.ROUTE)
            },
            openSourcePicker = openSourcePicker,
            openSettings = {
                viewModel.onSettingsClicked()
                navigateToRoute(SettingsScreen.ROUTE)
            },
            topShortcut = if (upNextState is UpNextQueue.State.Loaded) {
                {
                    NowPlayingChip(onClick = {
                        viewModel.onNowPlayingClicked()
                        toNowPlaying()
                    })
                }
            } else {
                null
            },
        )
    }
}

@Composable
internal fun WatchListContent(
    columnState: ScalingLazyColumnState,
    phoneMode: Boolean,
    browsePodcasts: () -> Unit,
    browseDownloads: () -> Unit,
    browsePlaylists: () -> Unit,
    browseFiles: () -> Unit,
    openSourcePicker: () -> Unit,
    openSettings: () -> Unit,
    modifier: Modifier = Modifier,
    browseStarred: (() -> Unit)? = null,
    topShortcut: (@Composable () -> Unit)? = null,
) {
    ScalingLazyColumn(
        columnState = columnState,
        modifier = modifier.fillMaxWidth(),
    ) {
        item {
            // Need this to position the first chip correctly when the screen loads
            Spacer(Modifier)
        }
        if (topShortcut != null) {
            item { topShortcut() }
        }
        item {
            WatchListChip(
                title = stringResource(LR.string.podcasts),
                iconRes = IR.drawable.ic_podcasts,
                onClick = browsePodcasts,
            )
        }
        item {
            WatchListChip(
                title = stringResource(LR.string.downloads),
                iconRes = IR.drawable.ic_download,
                onClick = browseDownloads,
            )
        }
        item {
            WatchListChip(
                title = stringResource(LR.string.playlists),
                iconRes = IR.drawable.ic_playlists,
                onClick = browsePlaylists,
            )
        }
        item {
            WatchListChip(
                title = stringResource(LR.string.profile_navigation_files),
                iconRes = IR.drawable.ic_file,
                onClick = browseFiles,
            )
        }
        if (browseStarred != null) {
            item {
                WatchListChip(
                    title = stringResource(LR.string.profile_navigation_starred),
                    iconRes = IR.drawable.ic_starred,
                    onClick = browseStarred,
                )
            }
        }
        item { PlaybackSourceChip(phoneMode, openSourcePicker) }
        item {
            WatchListChip(
                title = stringResource(LR.string.settings),
                iconRes = IR.drawable.ic_profile_settings,
                onClick = openSettings,
            )
        }
    }
}

@Composable
private fun PlaybackSourceChip(phoneMode: Boolean, onClick: () -> Unit) {
    WatchListChip(
        title = stringResource(LR.string.wear_playback_source),
        secondaryLabel = stringResource(if (phoneMode) LR.string.wear_phone_playback_phone else LR.string.wear_phone_playback_watch),
        iconRes = playSourceIcon(phoneMode),
        onClick = onClick,
    )
}

@Preview(device = WearDevices.SMALL_ROUND)
@Composable
private fun WatchListPreview() {
    WearAppTheme {
        WatchListScreen(
            toNowPlaying = {},
            openSourcePicker = {},
            navigateToRoute = {},
            columnState = ScalingLazyColumnState(),
        )
    }
}
