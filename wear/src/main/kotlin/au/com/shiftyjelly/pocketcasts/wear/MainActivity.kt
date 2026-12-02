package au.com.shiftyjelly.pocketcasts.wear

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.foundation.SwipeToDismissBoxState
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.compose.navigation.rememberSwipeDismissableNavHostState
import au.com.shiftyjelly.pocketcasts.wear.theme.WearAppTheme
import au.com.shiftyjelly.pocketcasts.wear.ui.FilesScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.LoggingInScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.WatchListScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.authentication.AUTHENTICATION_SUB_GRAPH
import au.com.shiftyjelly.pocketcasts.wear.ui.authentication.LOGIN_WITH_CODE_ROUTE
import au.com.shiftyjelly.pocketcasts.wear.ui.authentication.LOGIN_WITH_PHONE_ROUTE
import au.com.shiftyjelly.pocketcasts.wear.ui.authentication.WatchSyncState
import au.com.shiftyjelly.pocketcasts.wear.ui.authentication.authenticationNavGraph
import au.com.shiftyjelly.pocketcasts.wear.ui.component.NowPlayingPager
import au.com.shiftyjelly.pocketcasts.wear.ui.component.TimeTextWithConnectivity
import au.com.shiftyjelly.pocketcasts.wear.ui.downloads.DownloadsScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.episode.EpisodeScreenFlow
import au.com.shiftyjelly.pocketcasts.wear.ui.episode.EpisodeScreenFlow.episodeGraph
import au.com.shiftyjelly.pocketcasts.wear.ui.player.EffectsScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.player.NowPlayingScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.player.PCVolumeScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.player.PhoneNowPlayingScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.player.PhonePlaybackRoutes
import au.com.shiftyjelly.pocketcasts.wear.ui.player.PhonePlaybackRoutes.phonePlaybackRoutes
import au.com.shiftyjelly.pocketcasts.wear.ui.player.PhonePlaybackViewModel
import au.com.shiftyjelly.pocketcasts.wear.ui.player.PlaybackSourceScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.player.StreamingConfirmationScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.playlist.PlaylistScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.playlists.PlaylistsScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.podcast.PodcastScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.podcasts.PodcastsScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.settings.SettingsScreen
import au.com.shiftyjelly.pocketcasts.wear.ui.settings.settingsRoutes
import au.com.shiftyjelly.pocketcasts.wear.ui.starred.StarredScreen
import com.google.android.horologist.compose.layout.AppScaffold
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: WearMainActivityViewModel by viewModels()
    private val playbackSource: PhonePlaybackViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(android.R.style.Theme_DeviceDefault)
        setContent {
            WearAppTheme {
                val state by viewModel.state.collectAsState()

                val selectedPhone by playbackSource.phoneMode.collectAsStateWithLifecycle()
                val phoneMode = selectedPhone || !state.signInState.isSignedInAsPlusOrPatron

                LaunchedEffect(selectedPhone, phoneMode) {
                    if (phoneMode && !selectedPhone) playbackSource.selectPhoneMode(true)
                }

                if (phoneMode) {
                    LifecycleStartEffect(playbackSource) {
                        playbackSource.startObserving()
                        onStopOrDispose { playbackSource.stopObserving() }
                    }
                }

                // Each source owns its navigation stack. A revoked Watch entitlement also returns to the Phone menu.
                key(phoneMode) {
                    WearApp(
                        state = state,
                        phoneMode = phoneMode,
                        playbackSource = playbackSource,
                        onShowLoginScreen = viewModel::onSignInConfirmationActionHandled,
                        onRetrySync = viewModel::retrySync,
                        onSyncScreenVisible = viewModel::restartSyncIfNeeded,
                        onRefreshAccount = viewModel::refreshAccount,
                        onRefreshData = viewModel::refreshData,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!playbackSource.phoneMode.value && viewModel.state.value.signInState.isSignedInAsPlusOrPatron) {
            viewModel.refreshPodcasts()
        }
    }
}

@Composable
private fun WearApp(
    state: WearMainActivityViewModel.State,
    phoneMode: Boolean,
    playbackSource: PhonePlaybackViewModel,
    onShowLoginScreen: () -> Unit,
    onRetrySync: () -> Unit,
    onSyncScreenVisible: () -> Unit,
    onRefreshAccount: () -> Unit,
    onRefreshData: () -> Unit,
) {
    val navController = rememberSwipeDismissableNavController()
    val swipeToDismissState = rememberSwipeToDismissBoxState()
    val navState = rememberSwipeDismissableNavHostState(swipeToDismissState)
    val currentState = rememberUpdatedState(state)
    val currentOnShowLoginScreen by rememberUpdatedState(onShowLoginScreen)
    val currentSyncState = rememberUpdatedState(state.syncState)
    val currentPhoneAccess = rememberUpdatedState(phoneMode)

    fun showLoginConfirmation(route: String) {
        navController.navigate(route) {
            popUpTo(AUTHENTICATION_SUB_GRAPH) { inclusive = true }
        }
    }

    LaunchedEffect(state.showLoggingInScreen) {
        if (state.showLoggingInScreen) {
            if (navController.currentDestination?.route == LOGIN_WITH_PHONE_ROUTE) {
                showLoginConfirmation(LoggingInScreen.ROUTE_WITH_DELAY)
            }
            currentOnShowLoginScreen()
        }
    }

    LaunchedEffect(state.signInState.isSignedIn) {
        if (state.signInState.isSignedIn && navController.currentDestination?.route == LOGIN_WITH_CODE_ROUTE) {
            showLoginConfirmation(LoggingInScreen.ROUTE)
        }
    }

    val context = LocalContext.current
    val refreshError = stringResource(LR.string.profile_refresh_failed)
    LaunchedEffect(state.accountRefreshFailed) {
        if (state.accountRefreshFailed) Toast.makeText(context, refreshError, Toast.LENGTH_SHORT).show()
    }

    AppScaffold(
        timeText = {
            TimeTextWithConnectivity(isConnected = state.isConnected || phoneMode)
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            SwipeDismissableNavHost(
                startDestination = WatchListScreen.ROUTE,
                navController = navController,
                state = navState,
            ) {
                composable(WatchListScreen.ROUTE) {
                    val openSourcePicker = { navController.navigate(PlaybackSourceScreen.ROUTE) }
                    if (phoneMode) {
                        PhoneNowPlayingScreen(
                            viewModel = @Suppress("ktlint:compose:vm-forwarding-check") playbackSource,
                            openLibrary = { library, id -> navController.navigate(PhonePlaybackRoutes.library(library, id)) },
                            openEpisode = { navController.navigate(PhonePlaybackRoutes.episode(it)) },
                            openEffects = { navController.navigate(PhonePlaybackRoutes.EFFECTS) },
                            openVolume = { navController.navigate(PhonePlaybackRoutes.VOLUME) },
                            openSourcePicker = openSourcePicker,
                            openSettings = { navController.navigate(SettingsScreen.ROUTE) },
                        )
                    } else {
                        NowPlayingPager(
                            allowSwipeToDismiss = false,
                            navController = navController,
                            swipeToDismissState = swipeToDismissState,
                        ) {
                            val scope = rememberCoroutineScope()
                            WatchListScreen(
                                columnState = columnState,
                                navigateToRoute = navController::navigate,
                                openSourcePicker = openSourcePicker,
                                toNowPlaying = {
                                    scope.launch {
                                        pagerState.animateScrollToPage(NowPlayingScreen.PAGER_INDEX)
                                    }
                                },
                            )
                        }
                    }
                }

                phonePlaybackRoutes(navController, playbackSource, currentPhoneAccess)

                composable(PlaybackSourceScreen.ROUTE) {
                    val account = currentState.value
                    PlaybackSourceScreen(
                        phoneMode = phoneMode,
                        signInState = account.signInState,
                        accountRefreshing = account.accountRefreshing,
                        dataRefreshState = account.dataRefreshState,
                        onSelect = { selectedPhone ->
                            if (selectedPhone == phoneMode) {
                                navController.popBackStack()
                            } else if (selectedPhone || currentState.value.signInState.isSignedInAsPlusOrPatron) {
                                playbackSource.selectPhoneMode(selectedPhone)
                                if (!selectedPhone) onRefreshData()
                            }
                        },
                        onRefreshAccount = {
                            if (currentState.value.signInState.isSignedIn) {
                                onRefreshAccount()
                            } else {
                                navController.navigate(LOGIN_WITH_PHONE_ROUTE)
                            }
                        },
                        onRefreshData = onRefreshData,
                    )
                }

                composable(
                    route = PCVolumeScreen.ROUTE,
                ) {
                    PCVolumeScreen()
                }

                composable(
                    route = StreamingConfirmationScreen.ROUTE,
                ) {
                    StreamingConfirmationScreen(
                        onFinish = { result ->
                            navController.previousBackStackEntry?.savedStateHandle?.set(
                                StreamingConfirmationScreen.RESULT_KEY,
                                result,
                            )
                            navController.popBackStack()
                        },
                    )
                }

                composable(
                    route = PodcastsScreen.ROUTE_HOME_FOLDER,
                ) {
                    PodcastsScreenContent(
                        navController = navController,
                        swipeToDismissState = swipeToDismissState,
                    )
                }

                composable(
                    route = PodcastsScreen.ROUTE_FOLDER,
                    arguments = listOf(
                        navArgument(PodcastsScreen.ARGUMENT_FOLDER_UUID) {
                            type = NavType.StringType
                        },
                    ),
                ) {
                    PodcastsScreenContent(
                        navController = navController,
                        swipeToDismissState = swipeToDismissState,
                    )
                }

                composable(
                    route = PodcastScreen.ROUTE,
                    arguments = listOf(
                        navArgument(PodcastScreen.ARGUMENT) {
                            type = NavType.StringType
                        },
                    ),
                ) {
                    NowPlayingPager(
                        navController = navController,
                        swipeToDismissState = swipeToDismissState,
                    ) {
                        PodcastScreen(
                            columnState = columnState,
                            onEpisodeTap = { episode ->
                                navController.navigate(EpisodeScreenFlow.navigateRoute(episodeUuid = episode.uuid))
                            },
                        )
                    }
                }

                episodeGraph(
                    navigateToPodcast = { podcastUuid ->
                        navController.navigate(PodcastScreen.navigateRoute(podcastUuid))
                    },
                    navController = navController,
                    swipeToDismissState = swipeToDismissState,
                )

                composable(PlaylistsScreen.ROUTE) {
                    NowPlayingPager(
                        navController = navController,
                        swipeToDismissState = swipeToDismissState,
                    ) {
                        PlaylistsScreen(
                            onClickPlaylist = { playlist ->
                                navController.navigate(PlaylistScreen.navigateRoute(playlist.uuid, playlist.type))
                            },
                            columnState = columnState,
                        )
                    }
                }

                composable(
                    route = PlaylistScreen.ROUTE,
                    arguments = listOf(
                        navArgument(PlaylistScreen.ARGUMENT_PLAYLIST_UUID) {
                            type = NavType.StringType
                        },
                        navArgument(PlaylistScreen.ARGUMENT_PLAYLIST_TYPE) {
                            type = NavType.StringType
                        },
                    ),
                ) {
                    NowPlayingPager(
                        navController = navController,
                        swipeToDismissState = swipeToDismissState,
                    ) {
                        PlaylistScreen(
                            onEpisodeTap = { episode ->
                                navController.navigate(EpisodeScreenFlow.navigateRoute(episodeUuid = episode.uuid))
                            },
                            columnState = columnState,
                        )
                    }
                }

                composable(DownloadsScreen.ROUTE) {
                    NowPlayingPager(
                        navController = navController,
                        swipeToDismissState = swipeToDismissState,
                    ) {
                        DownloadsScreen(
                            columnState = columnState,
                            onItemClick = { episode ->
                                val route = EpisodeScreenFlow.navigateRoute(episodeUuid = episode.uuid)
                                navController.navigate(route)
                            },
                        )
                    }
                }

                composable(FilesScreen.ROUTE) {
                    NowPlayingPager(
                        navController = navController,
                        swipeToDismissState = swipeToDismissState,
                    ) {
                        FilesScreen(
                            columnState = columnState,
                            navigateToEpisode = { episodeUuid ->
                                navController.navigate(EpisodeScreenFlow.navigateRoute(episodeUuid))
                            },
                        )
                    }
                }

                composable(StarredScreen.ROUTE) {
                    NowPlayingPager(
                        navController = navController,
                        swipeToDismissState = swipeToDismissState,
                    ) {
                        StarredScreen(
                            columnState = columnState,
                            onItemClick = { episode ->
                                val route = EpisodeScreenFlow.navigateRoute(episodeUuid = episode.uuid)
                                navController.navigate(route)
                            },
                        )
                    }
                }

                settingsRoutes(navController)

                authenticationNavGraph(
                    navController = navController,
                    onEmailSignInSuccess = {
                        showLoginConfirmation(LoggingInScreen.ROUTE)
                    },
                    googleSignInSuccessScreen = { googleAccount ->
                        LoggingInScreen(
                            avatarUrl = googleAccount.avatarUrl,
                            name = googleAccount.name,
                            onClose = { navController.popBackStack(AUTHENTICATION_SUB_GRAPH, inclusive = true) },
                        )
                    },
                    syncState = currentSyncState,
                    onRetrySync = onRetrySync,
                    onSyncScreenVisible = onSyncScreenVisible,
                )

                loggingInScreens(onClose = { navController.popBackStack() })

                composable(
                    route = EffectsScreen.ROUTE,
                ) {
                    EffectsScreen()
                }
            }
        }
    }
}

@Composable
fun PodcastsScreenContent(
    navController: NavHostController,
    swipeToDismissState: SwipeToDismissBoxState,
) {
    NowPlayingPager(
        navController = navController,
        swipeToDismissState = swipeToDismissState,
    ) {
        PodcastsScreen(
            columnState = columnState,
            navigateToPodcast = { podcastUuid ->
                navController.navigate(PodcastScreen.navigateRoute(podcastUuid))
            },
            navigateToFolder = { folderUuid ->
                navController.navigate(PodcastsScreen.navigateRoute(folderUuid))
            },
        )
    }
}

private fun NavGraphBuilder.loggingInScreens(
    onClose: () -> Unit,
) {
    composable(LoggingInScreen.ROUTE) {
        LoggingInScreen(onClose = onClose)
    }

    composable(LoggingInScreen.ROUTE_WITH_DELAY) {
        LoggingInScreen(
            onClose = onClose,
            // Because this login is not triggered by the user, make sure that the
            // logging in screen is shown for enough time for the user to understand
            // what is happening.
            withMinimumDelay = true,
        )
    }
}
