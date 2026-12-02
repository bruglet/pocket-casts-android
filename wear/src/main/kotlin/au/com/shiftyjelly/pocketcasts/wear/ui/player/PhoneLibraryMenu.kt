package au.com.shiftyjelly.pocketcasts.wear.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import au.com.shiftyjelly.pocketcasts.repositories.images.PocketCastsImageRequestFactory
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Library
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Snapshot
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Status
import au.com.shiftyjelly.pocketcasts.ui.extensions.themed
import au.com.shiftyjelly.pocketcasts.wear.ui.NowPlayingChipContent
import au.com.shiftyjelly.pocketcasts.wear.ui.WatchListContent
import com.google.android.horologist.compose.layout.ScalingLazyColumnState

@Composable
internal fun PhoneLibraryMenu(
    snapshot: Snapshot?,
    columnState: ScalingLazyColumnState,
    browseLibrary: (Library) -> Unit,
    openNowPlaying: () -> Unit,
    openSourcePicker: () -> Unit,
    openSettings: () -> Unit,
) {
    val current = snapshot?.takeIf { it.episodeId != null }
    WatchListContent(
        columnState = columnState,
        phoneMode = true,
        browsePodcasts = { browseLibrary(Library.PODCASTS) },
        browseDownloads = { browseLibrary(Library.DOWNLOADS) },
        browsePlaylists = { browseLibrary(Library.PLAYLISTS) },
        browseFiles = { browseLibrary(Library.FILES) },
        browseStarred = { browseLibrary(Library.STARRED) },
        openSourcePicker = openSourcePicker,
        openSettings = openSettings,
        topShortcut = if (current != null) {
            {
                PhoneNowPlayingChip(
                    snapshot = current,
                    onClick = openNowPlaying,
                )
            }
        } else {
            null
        },
    )
}

@Composable
private fun PhoneNowPlayingChip(
    snapshot: Snapshot,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    NowPlayingChipContent(
        podcastTitle = snapshot.podcastTitle,
        episodeTitle = snapshot.title,
        isPlaying = snapshot.status == Status.PLAYING || snapshot.status == Status.BUFFERING,
        onClick = onClick,
        artworkRequest = { width, height ->
            snapshot.podcastId?.let { podcastId ->
                remember(context, podcastId, width, height) {
                    PocketCastsImageRequestFactory(context).themed()
                        .createForPodcast(podcastId)
                        .newBuilder()
                        .size(width, height)
                        .build()
                }
            }
        },
    )
}
