package au.com.shiftyjelly.pocketcasts.wear.ui.player

import android.net.Uri
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.navigation.composable
import au.com.shiftyjelly.pocketcasts.shared.PhonePlaybackProtocol.Library

internal object PhonePlaybackRoutes {
    const val EFFECTS = "phone_effects"
    const val VOLUME = "phone_volume"
    private const val LIBRARY = "phone_library/{library}?collectionId={collectionId}"
    private const val EPISODE = "phone_episode/{episodeId}"

    fun library(library: Library, collectionId: String? = null): String {
        val route = "phone_library/${library.name}"
        return if (collectionId == null) route else "$route?collectionId=${Uri.encode(collectionId)}"
    }

    fun episode(episodeId: String) = "phone_episode/${Uri.encode(episodeId)}"

    fun NavGraphBuilder.phonePlaybackRoutes(
        navController: NavHostController,
        viewModel: PhonePlaybackViewModel,
        phoneMode: State<Boolean>,
    ) {
        composable(
            route = LIBRARY,
            arguments = listOf(
                navArgument("library") { type = NavType.StringType },
                navArgument("collectionId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            if (!phoneMode.value) return@composable
            val collectionType = Library.valueOf(checkNotNull(entry.arguments?.getString("library")))
            val playback by viewModel.state.collectAsStateWithLifecycle()
            PhoneLibraryScreen(
                library = collectionType,
                collectionId = entry.arguments?.getString("collectionId"),
                connected = playback.connected,
                connecting = playback.connecting,
                browse = viewModel::browse,
                retryConnection = viewModel::retry,
                openCollection = { type, id -> navController.navigate(library(type, id)) },
                openEpisode = { navController.navigate(episode(it)) },
            )
        }

        composable(
            route = EPISODE,
            arguments = listOf(navArgument("episodeId") { type = NavType.StringType }),
        ) { entry ->
            if (!phoneMode.value) return@composable
            val playback by viewModel.state.collectAsStateWithLifecycle()
            PhoneEpisodeScreen(
                episodeId = checkNotNull(entry.arguments?.getString("episodeId")),
                playback = playback,
                request = viewModel::requestEpisode,
                control = { action, id -> viewModel.control(action, id) },
                openPodcast = { navController.navigate(library(Library.PODCAST, it)) },
                retryConnection = viewModel::retry,
            )
        }

        composable(EFFECTS) {
            if (!phoneMode.value) return@composable
            val playback by viewModel.state.collectAsStateWithLifecycle()
            PhoneEffectsScreen(playback, control = { action, value -> viewModel.control(action, value = value) })
        }

        composable(VOLUME) {
            if (!phoneMode.value) return@composable
            val playback by viewModel.state.collectAsStateWithLifecycle()
            PhoneVolumeScreen(
                playback = playback,
                readVolume = viewModel::readVolume,
                control = { action, value -> viewModel.control(action, value = value) },
                openSourcePicker = { navController.navigate(PlaybackSourceScreen.ROUTE) },
            )
        }
    }
}
