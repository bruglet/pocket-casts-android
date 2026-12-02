package au.com.shiftyjelly.pocketcasts.wear.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.material.Text
import au.com.shiftyjelly.pocketcasts.compose.components.PodcastImageDeprecated
import au.com.shiftyjelly.pocketcasts.models.entity.userEpisodePlaceholderArtworkUrl
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.EpisodeDetails
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Library
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.LibraryItem
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Reply
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Result
import au.com.shiftyjelly.pocketcasts.wear.ui.EmptyFilesContent
import au.com.shiftyjelly.pocketcasts.wear.ui.EmptyUpNextContent
import au.com.shiftyjelly.pocketcasts.wear.ui.component.EpisodeChipContent
import au.com.shiftyjelly.pocketcasts.wear.ui.component.LoadingScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.component.LoadingSpinner
import au.com.shiftyjelly.pocketcasts.wear.ui.component.NoContentScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.component.ScreenHeaderChip
import au.com.shiftyjelly.pocketcasts.wear.ui.component.WatchListChip
import au.com.shiftyjelly.pocketcasts.wear.ui.playlists.WearPlaylistArtwork
import au.com.shiftyjelly.pocketcasts.wear.ui.podcast.PodcastEpisodeList
import au.com.shiftyjelly.pocketcasts.wear.ui.podcasts.PodcastChip
import coil3.compose.AsyncImage
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScreenScaffold
import com.google.android.horologist.compose.layout.rememberResponsiveColumnState
import java.util.Date
import au.com.shiftyjelly.pocketcasts.images.R as IR
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@Composable
internal fun PhoneLibraryScreen(
    library: Library,
    connected: Boolean,
    connecting: Boolean,
    browse: suspend (Library, String?, Int) -> Reply?,
    retryConnection: () -> Unit,
    openCollection: (Library, String) -> Unit,
    openEpisode: (String) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    collectionId: String? = null,
) {
    var offset by rememberSaveable(library, collectionId) { mutableIntStateOf(0) }
    var retry by remember(library, collectionId, offset) { mutableIntStateOf(0) }
    var page by remember(library, collectionId, offset) { mutableStateOf<List<LibraryItem>?>(null) }
    var collection by remember(library, collectionId) { mutableStateOf<LibraryItem?>(null) }
    var nextOffset by remember(library, collectionId, offset) { mutableStateOf<Int?>(null) }
    var failed by remember(library, collectionId, offset) { mutableStateOf(false) }

    val currentBrowse by rememberUpdatedState(browse)
    LaunchedEffect(library, collectionId, offset, retry, connected, active) {
        if (!connected) {
            page = null
            collection = null
            nextOffset = null
            return@LaunchedEffect
        }
        if (!active) return@LaunchedEffect
        failed = false
        val reply = currentBrowse(library, collectionId, offset)
        if (reply?.result == Result.OK && reply.items != null) {
            page = reply.items
            collection = reply.collection
            nextOffset = reply.nextOffset
        } else {
            failed = true
            nextOffset = null
        }
    }

    val heading = collection?.title ?: stringResource(library.titleResource)
    val columnState = key(library, collectionId, offset) { rememberResponsiveColumnState() }
    val entries = page
    val loadError = when {
        !connected -> LR.string.wear_phone_playback_disconnected
        failed -> LR.string.wear_phone_library_load_failed
        else -> null
    }
    val retryLoad: () -> Unit = { if (connected) retry++ else retryConnection() }
    val content: ScalingLazyListScope.() -> Unit = {
        if (library != Library.PODCAST || collection == null) item { ScreenHeaderChip(heading) }
        if (loadError != null) {
            item { Text(stringResource(loadError)) }
            item {
                WatchListChip(title = stringResource(LR.string.retry), onClick = retryLoad)
            }
        } else {
            if (entries?.isEmpty() == true) {
                item { Text(stringResource(library.emptyResource)) }
            }
            entries.orEmpty().forEach { entry ->
                item(key = entry.id) {
                    val onTap: () -> Unit = {
                        when (library) {
                            Library.PODCASTS -> openCollection(Library.PODCAST, entry.id)
                            Library.PLAYLISTS -> openCollection(Library.PLAYLIST, entry.id)
                            else -> openEpisode(entry.id)
                        }
                    }
                    val episode = entry.episode
                    when {
                        library == Library.PODCASTS -> PodcastChip(entry.id, entry.title, entry.tintColor ?: 0, onClick = onTap)

                        library == Library.PLAYLISTS -> WatchListChip(
                            title = entry.title,
                            onClick = onTap,
                            icon = { WearPlaylistArtwork(entry.artworkPodcastIds.orEmpty()) },
                        )

                        episode != null -> PhoneEpisodeChip(entry.title, episode, showArtwork = library != Library.PODCAST, onClick = onTap)

                        else -> WatchListChip(title = entry.title, onClick = onTap)
                    }
                }
            }
            nextOffset?.let { next ->
                item {
                    WatchListChip(title = stringResource(LR.string.more), onClick = { offset = next })
                }
            }
        }
    }
    val podcast = collection?.takeIf { library == Library.PODCAST }
    when {
        connecting || (connected && !failed && entries == null) -> {
            when (library) {
                Library.PODCASTS -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingSpinner() }
                Library.DOWNLOADS, Library.STARRED -> LoadingScreen(modifier.padding(columnState.contentPadding))
                else -> LoadingScreen(modifier)
            }
        }

        library == Library.UP_NEXT && loadError != null -> {
            PhonePlaybackError(message = loadError, retry = retryLoad, modifier = modifier)
        }

        loadError == null && entries?.isEmpty() == true && library != Library.PODCAST -> {
            when (library) {
                Library.UP_NEXT -> EmptyUpNextContent(modifier)
                Library.FILES -> EmptyFilesContent(modifier)
                else -> NoContentScreen(library.titleResource, library.emptyResource, modifier.padding(columnState.contentPadding))
            }
        }

        else -> ScreenScaffold(
            scrollState = columnState.takeIf { active },
            modifier = modifier,
        ) {
            if (podcast != null) {
                PodcastEpisodeList(
                    id = podcast.id,
                    title = podcast.title,
                    author = podcast.author,
                    tintColor = podcast.tintColor ?: 0,
                    columnState = columnState,
                    content = content,
                )
            } else {
                ScalingLazyColumn(columnState = columnState, content = content)
            }
        }
    }
}

@Composable
private fun PhoneEpisodeChip(title: String, episode: EpisodeDetails, showArtwork: Boolean, onClick: () -> Unit) {
    val podcastId = episode.podcastId
    EpisodeChipContent(
        title = title,
        publishedDate = remember(episode.publishedAtMs) { Date(episode.publishedAtMs) },
        positionMs = episode.positionMs,
        durationMs = episode.durationMs,
        inProgress = episode.inProgress,
        downloaded = episode.downloaded,
        muted = episode.finished,
        onClick = onClick,
        artwork = if (showArtwork) {
            { imageModifier ->
                if (podcastId != null) {
                    @Suppress("DEPRECATION")
                    PodcastImageDeprecated(uuid = podcastId, dropShadow = false, modifier = imageModifier)
                } else {
                    val placeholder = painterResource(IR.drawable.ic_uploadedfile)
                    AsyncImage(
                        model = episode.fileTintColorIndex?.let { userEpisodePlaceholderArtworkUrl(it, isDarkTheme = true, size = 280) },
                        contentDescription = null,
                        modifier = imageModifier,
                        placeholder = placeholder,
                        error = placeholder,
                        fallback = placeholder,
                    )
                }
            }
        } else {
            null
        },
    )
}

private val Library.titleResource
    get() = when (this) {
        Library.PODCASTS, Library.PODCAST -> LR.string.podcasts
        Library.UP_NEXT -> LR.string.up_next
        Library.PLAYLISTS, Library.PLAYLIST -> LR.string.playlists
        Library.DOWNLOADS -> LR.string.downloads
        Library.FILES -> LR.string.profile_navigation_files
        Library.STARRED -> LR.string.profile_navigation_starred
    }

private val Library.emptyResource
    get() = when (this) {
        Library.PODCASTS -> LR.string.wear_phone_library_no_podcasts
        Library.UP_NEXT -> LR.string.player_up_next_empty
        Library.PLAYLISTS -> LR.string.wear_phone_library_no_playlists
        Library.FILES -> LR.string.profile_cloud_no_files_uploaded
        Library.DOWNLOADS, Library.PLAYLIST, Library.PODCAST, Library.STARRED -> LR.string.no_episodes
    }
