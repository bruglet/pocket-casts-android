package au.com.shiftyjelly.pocketcasts.wear.ui.podcast

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import au.com.shiftyjelly.pocketcasts.compose.components.PodcastImageDeprecated
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme
import au.com.shiftyjelly.pocketcasts.ui.theme.ThemeColor
import au.com.shiftyjelly.pocketcasts.wear.ui.component.EpisodeChip
import au.com.shiftyjelly.pocketcasts.wear.ui.podcast.PodcastViewModel.UiState
import com.google.android.horologist.compose.layout.ScalingLazyColumn
import com.google.android.horologist.compose.layout.ScalingLazyColumnState

object PodcastScreen {
    const val ARGUMENT = "podcastUuid"
    const val ROUTE = "podcast/{$ARGUMENT}"
    val podcastImageSize = 72.dp

    fun navigateRoute(podcastUuid: String) = "podcast/$podcastUuid"
}

@Composable
fun PodcastScreen(
    columnState: ScalingLazyColumnState,
    onEpisodeTap: (PodcastEpisode) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PodcastViewModel = hiltViewModel(),
) {
    val artworkConfiguration by viewModel.artworkConfiguration.collectAsState()

    val state by viewModel.uiState.collectAsState()
    when (val currentState = state) {
        is UiState.Loaded -> Content(
            state = currentState,
            useEpisodeArtwork = artworkConfiguration.useEpisodeArtwork,
            onEpisodeTap = onEpisodeTap,
            modifier = modifier,
            columnState = columnState,
        )

        is UiState.Empty -> Unit // Do Nothing
    }
}

@Composable
private fun Content(
    state: UiState.Loaded,
    useEpisodeArtwork: Boolean,
    columnState: ScalingLazyColumnState,
    onEpisodeTap: (PodcastEpisode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val podcast = state.podcast ?: return
    PodcastEpisodeList(
        id = podcast.uuid,
        title = podcast.title,
        author = podcast.author,
        tintColor = podcast.tintColorForDarkBg,
        theme = state.theme.activeTheme,
        columnState = columnState,
        modifier = modifier,
    ) {
        items(state.episodes) { episode ->
            EpisodeChip(
                episode = episode,
                useEpisodeArtwork = useEpisodeArtwork,
                onClick = { onEpisodeTap(episode) },
                showImage = false,
            )
        }
    }
}

@Composable
internal fun PodcastEpisodeList(
    id: String,
    title: String,
    author: String?,
    tintColor: Int,
    columnState: ScalingLazyColumnState,
    modifier: Modifier = Modifier,
    theme: Theme.ThemeType = Theme.ThemeType.DARK,
    content: ScalingLazyListScope.() -> Unit,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        PodcastColorBackground(tintColor, theme)
        ScalingLazyColumn(columnState = columnState, modifier = Modifier.fillMaxWidth()) {
            podcastHeader(id, title, author)
            content()
        }
    }
}

private fun ScalingLazyListScope.podcastHeader(id: String, title: String, author: String?) {
    item { Spacer(Modifier.height(4.dp)) }
    item {
        @Suppress("DEPRECATION")
        PodcastImageDeprecated(
            uuid = id,
            modifier = Modifier.size(PodcastScreen.podcastImageSize),
        )
        Spacer(Modifier.height(4.dp))
    }
    item {
        Column {
            Text(
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colors.onPrimary,
                text = title,
                style = MaterialTheme.typography.button,
            )
            Text(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colors.onSecondary,
                text = author.orEmpty(),
                style = MaterialTheme.typography.body2.merge(
                    TextStyle(
                        platformStyle = PlatformTextStyle(
                            includeFontPadding = false,
                        ),
                    ),
                ),
            )
        }
    }
}

@Composable
private fun PodcastColorBackground(
    tintColor: Int,
    theme: Theme.ThemeType,
    modifier: Modifier = Modifier,
) {
    val localConfig = LocalConfiguration.current
    val color = Color(ThemeColor.podcastIcon02(theme, tintColor))
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height((localConfig.screenHeightDp / 2).dp)
            .background(
                Brush.verticalGradient(
                    listOf(
                        color.copy(alpha = 0.3f),
                        Color.Transparent,
                    ),
                ),
            ),
    )
}
