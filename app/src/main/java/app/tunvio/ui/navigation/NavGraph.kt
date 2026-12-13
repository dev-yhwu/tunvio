package app.tunvio.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.runtime.remember
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tunvio.data.model.AuthState
import app.tunvio.ui.screens.auth.AuthViewModel
import app.tunvio.ui.screens.auth.LoginScreen
import app.tunvio.ui.screens.home.HomeScreen
import app.tunvio.ui.screens.settings.SettingsScreen
import app.tunvio.ui.screens.jam.ListenTogetherScreen
import app.tunvio.ui.screens.search.SearchScreen
import app.tunvio.ui.screens.discover.DiscoverScreen
import app.tunvio.ui.screens.genres.GenresScreen
import app.tunvio.ui.screens.shell.MainShell
import app.tunvio.ui.components.BackAwareScreen
import app.tunvio.ui.components.LoadingPulse
import app.tunvio.ui.components.MotionSpec
import app.tunvio.ui.screens.genres.GenreExplorer
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.stateIn

/** Thin bridge so KatMusicNavHost (a plain composable, no direct Hilt
 *  singleton access) can observe GenreExplorer's pending genre and
 *  navigate — same reasoning as MainShellViewModel's bridge to
 *  MixLauncher. */
@HiltViewModel
class GenreExplorerNavBridge @Inject constructor(genreExplorer: GenreExplorer) : ViewModel() {
    val pendingGenre = genreExplorer.pendingGenre
}

@HiltViewModel
class MixLauncherNavBridge @Inject constructor(val mixLauncher: app.tunvio.ui.screens.generate.MixLauncher) : ViewModel()


@HiltViewModel
class AppUpdateNavBridge @Inject constructor(
    private val appUpdateManager: app.tunvio.data.update.AppUpdateManager,
) : ViewModel() {
    val updateInfo = appUpdateManager.updateInfo
    fun dismiss(version: String) = appUpdateManager.dismissUpdate(version)
    fun open(context: android.content.Context) = appUpdateManager.openUpdate(context)
}

@HiltViewModel
class ArtistAlbumNavBridge @Inject constructor(val navigator: ArtistAlbumNavigator) : ViewModel()

@HiltViewModel
class AppRouteNavBridge @Inject constructor(val routeNavigator: AppRouteNavigator) : ViewModel()

/**
 * Splash / onboarding gate.
 *
 * Routes to MainShell when ANY onboarding signal is present:
 *  - a Last.fm session (legacy [AuthState.SignedIn]), OR
 *  - a previously-selected guest mode (account-free).
 * Otherwise routes to Login, which offers guest onboarding (there is no
 * YouTube Music account connection anymore).
 */
@HiltViewModel
class LaunchGateViewModel @Inject constructor(
    authRepository: app.tunvio.data.repository.AuthRepository,
    sessionPreferences: app.tunvio.data.local.SessionPreferences,
    backendPreferences: app.tunvio.data.backend.BackendPreferences,
) : ViewModel() {
    sealed interface GateTarget {
        data object Loading : GateTarget
        data object Login : GateTarget
        data object MainShell : GateTarget
    }

    val gateTarget: kotlinx.coroutines.flow.StateFlow<GateTarget> =
        kotlinx.coroutines.flow.combine(
            authRepository.authState,
            sessionPreferences.session,
            sessionPreferences.guestMode,
            backendPreferences.account,
        ) { authState, session, guestMode, backendAccount ->
            // Wait for DataStore to load before deciding; otherwise every
            // cold start would flash Login.
            if (!session.isLoaded) {
                GateTarget.Loading
            } else if (authState is AuthState.Unknown) {
                GateTarget.Loading
            } else if (authState is AuthState.SignedIn) {
                GateTarget.MainShell
            } else if (guestMode) {
                GateTarget.MainShell
            } else if (backendAccount.isAccountSignedIn) {
                // A held Tunvio account session counts as onboarded, so
                // signing in (or an install that already signed in)
                // skips Login exactly like guest mode does.
                GateTarget.MainShell
            } else {
                GateTarget.Login
            }
        }.stateIn(
            scope = viewModelScope,
            started = kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000),
            initialValue = GateTarget.Loading,
        )
}

@Composable
fun KatMusicNavHost(
    navController: NavHostController = rememberNavController(),
    forceStartupAnimation: Boolean = false,
) {
    val appRouteBridge: AppRouteNavBridge = hiltViewModel()
    val pendingAppRoute by appRouteBridge.routeNavigator.pendingRoute.collectAsStateWithLifecycle()
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route
    val updateBridge: AppUpdateNavBridge = hiltViewModel()
    val updateInfo by updateBridge.updateInfo.collectAsStateWithLifecycle()
    val updateContext = androidx.compose.ui.platform.LocalContext.current
    var startupResetHandled by remember { mutableStateOf(false) }
    LaunchedEffect(forceStartupAnimation, currentRoute) {
        if (forceStartupAnimation && !startupResetHandled && currentRoute != null) {
            startupResetHandled = true
            if (currentRoute != Screen.Splash.route) {
                navController.navigate(Screen.Splash.route) {
                    popUpTo(navController.graph.id) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
    }
    LaunchedEffect(pendingAppRoute, currentRoute) {
        val route = pendingAppRoute
        if (route != null && currentRoute != null &&
            currentRoute != Screen.Splash.route && currentRoute != Screen.Login.route
        ) {
            if (currentRoute != route) {
                // If the destination is already in the back stack (e.g. a
                // shared-playlist deep link routing to MainShell while a
                // playlist detail is pushed over it), pop back to it
                // instead of stacking a second copy on top.
                val popped = navController.popBackStack(route, false)
                if (!popped) {
                    navController.navigate(route) {
                        launchSingleTop = true
                    }
                }
            }
            appRouteBridge.routeNavigator.consumeRoute()
        }
    }
    // "Explore this genre" from any track's context menu, anywhere in the
    // app — Home, Discover, Playlist, Search — routes here since Genres
    // is a pushed destination on THIS nav controller and none of those
    // screens hold a reference to it. See GenreExplorer's doc comment.
    val genreExplorerBridge: GenreExplorerNavBridge = hiltViewModel()
    val pendingGenre by genreExplorerBridge.pendingGenre.collectAsStateWithLifecycle()
    LaunchedEffect(pendingGenre) {
        if (pendingGenre != null) {
            navController.navigate(Screen.Genres.route) {
                launchSingleTop = true
            }
        }
    }

    val navBridge: ArtistAlbumNavBridge = hiltViewModel()
    LaunchedEffect(Unit) {
        navBridge.navigator.events.collect { target ->
            // Drill-down destinations MUST push a fresh back-stack entry every
            // time: launchSingleTop would collapse Artist A -> Artist B (or
            // Album X -> Album Y) into the top entry since they share one
            // destination node, leaving taps on similar artists / more-by
            // albums visibly dead and the detail ViewModel showing stale data.
            // Rapid double-tap dedup already lives in ArtistAlbumNavigator.
            when (target) {
                is ArtistAlbumNavTarget.Artist -> {
                    navController.navigate(Screen.ArtistDetail.createRoute(target.name, target.browseId))
                }
                is ArtistAlbumNavTarget.Album -> {
                    navController.navigate(Screen.AlbumDetail.createRoute(target.title, target.artist, target.browseId))
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Screen.Splash.route,
        enterTransition = { MotionSpec.forwardEnter() },
        exitTransition = { MotionSpec.forwardExit() },
        popEnterTransition = { MotionSpec.backEnter() },
        popExitTransition = { MotionSpec.backExit() },
    ) {

        // Resolves the persisted session BEFORE showing any interactive UI.
        // YouTube Music-first gate: MainShell when Last.fm signed in OR
        // YouTube Music connected OR guest mode was previously selected.
        // This keeps login persistent without flashing Login on cold start.
        composable(Screen.Splash.route) {
            val gateViewModel: LaunchGateViewModel = hiltViewModel()
            val gateTarget by gateViewModel.gateTarget.collectAsStateWithLifecycle()

            var openingAnimationFinished by remember { mutableStateOf(false) }
            LaunchedEffect(gateTarget, openingAnimationFinished) {
                if (openingAnimationFinished) {
                    when (gateTarget) {
                        LaunchGateViewModel.GateTarget.MainShell -> navController.navigate(Screen.MainShell.route) {
                            popUpTo(Screen.Splash.route) { inclusive = true }
                        }
                        LaunchGateViewModel.GateTarget.Login -> navController.navigate(Screen.Login.route) {
                            popUpTo(Screen.Splash.route) { inclusive = true }
                        }
                        LaunchGateViewModel.GateTarget.Loading -> Unit
                    }
                }
            }
            LaunchGate { openingAnimationFinished = true }
        }

        composable(Screen.Login.route) {
            val authViewModel: AuthViewModel = hiltViewModel()
            val gateViewModel: LaunchGateViewModel = hiltViewModel()
            val gateTarget by gateViewModel.gateTarget.collectAsStateWithLifecycle()
            val webAuthState by authViewModel.webAuthState.collectAsStateWithLifecycle()

            // Onboarding: any onboarded signal (Last.fm session or the
            // guest flag) moves straight on to MainShell. No first-launch
            // detour: the v1.17.0 taste pick was removed in v1.18.0 at the
            // user's order — a first launch goes into the app directly.
            LaunchedEffect(gateTarget, webAuthState) {
                if (gateTarget == LaunchGateViewModel.GateTarget.MainShell &&
                    webAuthState == app.tunvio.ui.screens.auth.WebAuthState.Idle
                ) {
                    navController.navigate(Screen.MainShell.route) {
                        popUpTo(Screen.Login.route) { inclusive = true }
                    }
                }
            }

            val restoreError = (webAuthState as? app.tunvio.ui.screens.auth.WebAuthState.Error)?.message
            val restoring = webAuthState == app.tunvio.ui.screens.auth.WebAuthState.RestoringBackup
            LoginScreen(
                onContinueAsGuest = {
                    authViewModel.continueAsGuest()
                },
                onGuestNameSubmitted = { name ->
                    authViewModel.continueAsGuest(name)
                },
                onRestoreBackupAndSignIn = authViewModel::restoreBackupOnly,
                onDismissError = authViewModel::dismissError,
                errorMessage = restoreError,
                isBusy = restoring,
                onOpenDownloads = {
                    navController.navigate(Screen.Downloads.route)
                },
                onOpenSignIn = {
                    navController.navigate(Screen.SignIn.route)
                },
                onOpenSignUp = {
                    navController.navigate(Screen.SignUp.route)
                },
            )
        }

        // Tunvio's own accounts. Success simply pops back: from Login
        // the LaunchGate (which counts a held account session as
        // onboarded) moves on to MainShell by itself; from Settings it
        // lands back on the account row, now showing the username.
        composable(Screen.SignIn.route) {
            val signInAuthViewModel: AuthViewModel = hiltViewModel()
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.auth.SignInScreen(
                    onBack = { navController.popBackStack() },
                    onSignedIn = { navController.popBackStack() },
                    onOpenSignUp = {
                        navController.navigate(Screen.SignUp.route) { launchSingleTop = true }
                    },
                    onOpenForgot = {
                        navController.navigate(Screen.ForgotPassword.route) { launchSingleTop = true }
                    },
                    onContinueAsGuest = {
                        signInAuthViewModel.continueAsGuest()
                        navController.popBackStack()
                    },
                )
            }
        }

        composable(Screen.SignUp.route) {
            val signUpAuthViewModel: AuthViewModel = hiltViewModel()
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.auth.SignUpScreen(
                    onBack = { navController.popBackStack() },
                    onSignedUp = { navController.popBackStack() },
                    onOpenSignIn = {
                        navController.navigate(Screen.SignIn.route) { launchSingleTop = true }
                    },
                    onContinueAsGuest = {
                        signUpAuthViewModel.continueAsGuest()
                        navController.popBackStack()
                    },
                )
            }
        }

        composable(Screen.ForgotPassword.route) {
            val forgotAuthViewModel: AuthViewModel = hiltViewModel()
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.auth.ForgotPasswordScreen(
                    onBack = { navController.popBackStack() },
                    onFinished = { navController.popBackStack() },
                    onContinueAsGuest = {
                        forgotAuthViewModel.continueAsGuest()
                        navController.popBackStack()
                    },
                )
            }
        }

        // Post-login container: Material3 bottom nav with Home/Generate/
        // Playlists as swipeable tabs. Settings, Search, and Discover are
        // NOT tabs — they're pushed screens reached from Home's top app bar
        // (profile icon / search icon / discover icon), on this same root
        // nav controller, so they can pop back cleanly and (on log out /
        // clear session) return all the way to Login.
        composable(Screen.MainShell.route) {
            // One-time backend guest-name prompt for existing installs:
            // users who entered as guests before the backend existed have
            // no backend user yet — ask once, here, and never again
            // (answering or skipping both persist the decision).
            val shellAuthViewModel: AuthViewModel = hiltViewModel()
            val needsGuestName by shellAuthViewModel.needsGuestNamePrompt.collectAsStateWithLifecycle()
            if (needsGuestName) {
                app.tunvio.ui.screens.auth.GuestNameDialog(
                    onSubmit = shellAuthViewModel::submitGuestName,
                    onSkip = shellAuthViewModel::skipGuestNamePrompt,
                )
            }
            MainShell(
                onOpenSettings = {
                    navController.navigate(Screen.Settings.route) { launchSingleTop = true }
                },
                onOpenSearch = { /* Search is part of the main navigation dock. */ },
                onOpenDiscover = { navController.navigate(Screen.Discover.route) },
                onOpenGenres = { navController.navigate(Screen.Genres.route) },
                onOpenFriends = { navController.navigate(Screen.Friends.route) },
                onOpenFriendProfile = { username, displayName, avatarUrl ->
                    navController.navigate(Screen.FriendProfile.createRoute(username, displayName, avatarUrl))
                },
                onOpenPlaylist = { playlistId ->
                    navController.navigate(Screen.PlaylistDetail.createRoute(playlistId))
                },
                onOpenFeedPlaylist = { playlistId ->
                    navController.navigate(Screen.FeedPlaylistDetail.createRoute(playlistId))
                },
                onOpenGenerator = {
                    navController.navigate(Screen.Create.route) { launchSingleTop = true }
                },
                onOpenNewReleases = {
                    navController.navigate(Screen.NewReleases.route)
                },
                onOpenDownloads = {
                    navController.navigate(Screen.Downloads.route)
                },
                onOpenListenTogether = {
                    navController.navigate(Screen.ListenTogether.route)
                },
                onOpenSearchResultArtist = { name, browseId ->
                    navController.navigate(Screen.ArtistDetail.createRoute(name, browseId))
                },
                onOpenSearchResultAlbum = { title, artist, browseId ->
                    navController.navigate(Screen.AlbumDetail.createRoute(title, artist, browseId))
                },
                onOpenSearchResultPlaylist = { playlistId ->
                    navController.navigate(Screen.FeedPlaylistDetail.createRoute(playlistId))
                },
                onOpenAutoPicks = {
                    navController.navigate(Screen.AutoPicks.route) { launchSingleTop = true }
                },
                onOpenWrapped = {
                    navController.navigate(Screen.Wrapped.route) { launchSingleTop = true }
                },
                onOpenListeningStats = {
                    navController.navigate(Screen.ListeningStats.route) { launchSingleTop = true }
                },
                onOpenPodcasts = {
                    navController.navigate(Screen.Podcasts.route)
                },
                onOpenPodcastShow = { showId ->
                    navController.navigate(Screen.PodcastShow.createRoute(showId))
                },
                onReturnToHome = {
                    if (navController.currentDestination?.route != Screen.MainShell.route) {
                        navController.popBackStack(Screen.MainShell.route, inclusive = false)
                    } else {
                        false
                    }
                },
            )
        }

        composable(Screen.Stats.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                HomeScreen(
                    onOpenSettings = { navController.navigate(Screen.Settings.route) { launchSingleTop = true } },
                    onOpenSearch = { navController.navigate(Screen.Search.route) },
                    onOpenDiscover = { navController.navigate(Screen.Discover.route) },
                    onOpenGenres = { navController.navigate(Screen.Genres.route) },
                    onOpenFriends = { navController.navigate(Screen.Friends.route) },
                    onOpenDownloads = { navController.navigate(Screen.Downloads.route) },
                )
            }
        }

        // Settings is a pushed destination on the root NavController.
        // It must be registered here before MainShell's Settings action can navigate to it.
        composable(Screen.Settings.route) {
            val settingsAccountViewModel: app.tunvio.ui.screens.auth.AccountViewModel = hiltViewModel()
            val settingsBackendAccount by settingsAccountViewModel.account.collectAsStateWithLifecycle()
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                SettingsScreen(
                    accountUsername = if (settingsBackendAccount.isAccountSignedIn) {
                        settingsBackendAccount.accountUsername
                    } else {
                        null
                    },
                    onOpenAccount = {
                        navController.navigate(Screen.SignIn.route) { launchSingleTop = true }
                    },
                    onSignOutAccount = settingsAccountViewModel::signOut,
                    onBack = { navController.popBackStack() },
                    onLoggedOut = {
                        navController.navigate(Screen.Login.route) {
                            popUpTo(Screen.MainShell.route) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onOpenDownloads = { navController.navigate(Screen.Downloads.route) },
                    onOpenListenTogether = { navController.navigate(Screen.ListenTogether.route) },
                    onOpenHomeSections = { navController.navigate(Screen.HomeSections.route) },
                    onOpenExcludedSongs = { navController.navigate(Screen.ExcludedSongs.route) },
                    onOpenYouTubeImport = { navController.navigate(Screen.YouTubeImport.route) },
                    onOpenExternalImport = { navController.navigate(Screen.ExternalPlaylistImport.route) },
                    onOpenSpotifyLogin = { navController.navigate(Screen.SpotifyLogin.route) },
                    onOpenSpotifyTokenImport = { navController.navigate(Screen.SpotifyTokenImport.route) },
                    onOpenListeningStats = { navController.navigate(Screen.ListeningStats.route) { launchSingleTop = true } },
                )
            }
        }

        composable(Screen.ListenTogether.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                ListenTogetherScreen(onBack = { navController.popBackStack() })
            }
        }

        composable(Screen.AutoPicks.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.autopicks.AutoPicksScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }

        composable(Screen.Wrapped.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.wrapped.WrappedScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }

        composable(Screen.ListeningStats.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.stats.ListeningStatsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenWrapped = {
                        navController.navigate(Screen.Wrapped.route) { launchSingleTop = true }
                    },
                    onOpenArtist = { name ->
                        navController.navigate(Screen.ArtistDetail.createRoute(name))
                    },
                )
            }
        }


        composable(Screen.Create.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.generate.GenerateScreen(
                    onNavigateToPlaylist = { playlistId ->
                        navController.popBackStack()
                        if (playlistId != null) {
                            navController.navigate(Screen.PlaylistDetail.createRoute(playlistId))
                        }
                    },
                    onBack = { navController.popBackStack() },
                )
            }
        }

        // Friends is a real pushed screen (not a Dialog/ModalBottomSheet) —
        // both of those were tried first and both had the same underlying
        // problem: getting a Compose overlay to genuinely claim the full
        // real window (not just "as tall as its own content measured
        // itself to be", which is all either API reliably guarantees
        // without extra low-level workarounds) turned out to be fragile
        // enough, even after direct fixes, that it kept regressing. A
        // normal NavHost destination gets full-screen sizing for free —
        // every other pushed screen here (Settings, Search, Discover,
        // Genres) already renders correctly edge-to-edge —
        // so Friends now works exactly like those instead of being a
        // special case. It shares Home's own HomeViewModel (scoped to
        // MainShell's back stack entry) rather than getting a fresh one,
        // since the friends list / switch-profile state already lives
        // there and switching profile needs to affect the Home tab
        // underneath once you pop back.
        composable(Screen.Friends.route) { backStackEntry ->
            val parentEntry = remember(backStackEntry) {
                navController.getBackStackEntry(Screen.MainShell.route)
            }
            val homeViewModel: app.tunvio.ui.screens.home.HomeViewModel = hiltViewModel(parentEntry)
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.home.FriendsScreen(
                    viewModel = homeViewModel,
                    onBack = { navController.popBackStack() },
                    onOpenFriendProfile = { username, displayName, avatarUrl ->
                        navController.navigate(Screen.FriendProfile.createRoute(username, displayName, avatarUrl))
                    },
                )
            }
        }

        composable(
            route = Screen.FriendProfile.route,
            arguments = listOf(
                androidx.navigation.navArgument("username") { type = androidx.navigation.NavType.StringType },
                androidx.navigation.navArgument("displayName") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                },
                androidx.navigation.navArgument("avatarUrl") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { backStackEntry ->
            val username = backStackEntry.arguments?.getString("username").orEmpty()
            val displayName = backStackEntry.arguments?.getString("displayName")?.takeIf(String::isNotBlank)
            val avatarUrl = backStackEntry.arguments?.getString("avatarUrl")?.takeIf(String::isNotBlank)
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.home.FriendProfileScreen(
                    username = username,
                    initialDisplayName = displayName,
                    initialAvatarUrl = avatarUrl,
                    onBack = { navController.popBackStack() },
                    onOpenArtist = { artistName ->
                        navController.navigate(Screen.ArtistDetail.createRoute(artistName))
                    },
                    onOpenAlbum = { albumTitle, artistName ->
                        navController.navigate(Screen.AlbumDetail.createRoute(albumTitle, artistName))
                    },
                )
            }
        }

        // Every pushed-on-top destination below is wrapped in
        // BackAwareScreen so Android's predictive back gesture (drag
        // in from the edge) scales/rounds/dims the screen in real time
        // instead of using a canned pop transition — see its doc comment
        // for exactly what it does and does not animate. The screen's own
        // onBack (its toolbar back button) still pops directly; the wrap
        // only adds the gesture-driven path, it doesn't replace the
        // button's.
        composable(Screen.Genres.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                GenresScreen(
                    onBack = { navController.popBackStack() },
                    onNavigateToPlaylist = {
                        navController.popBackStack()
                        // Playlist tab already re-reads on resume (PlaylistViewModel's
                        // LifecycleResumeEffect), so popping back to MainShell is
                        // sufficient — no separate "switch tab" signal is needed here
                        // since MainShell always shows Playlists as one of its tabs
                        // and the user lands back wherever they left MainShell.
                    },
                )
            }
        }


      composable(Screen.SpotifyLogin.route) {
      BackAwareScreen(onBack = { navController.popBackStack() }) {
      app.tunvio.ui.screens.settings.SpotifyLoginScreen(
      onBack = { navController.popBackStack() },
      onConnected = { navController.popBackStack() },
      )
      }
      }

      composable(Screen.SpotifyTokenImport.route) {
      BackAwareScreen(onBack = { navController.popBackStack() }) {
      app.tunvio.ui.screens.settings.SpotifyLoginScreen(
      onBack = { navController.popBackStack() },
      onConnected = { navController.popBackStack() },
      openManualEntryInitially = true,
      )
      }
      }


        composable(Screen.YouTubeImport.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.settings.YouTubePlaylistImportScreen(
                    onBack = { navController.popBackStack() },
                    onImportSuccess = {
                        navController.popBackStack()
                    },
                )
            }
        }

        composable(Screen.ExternalPlaylistImport.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.settings.ExternalPlaylistImportScreen(
                    onBack = { navController.popBackStack() },
                    onImportSuccess = {
                        navController.popBackStack()
                    },
                    onOpenSpotifyLogin = {
                        navController.navigate(Screen.SpotifyLogin.route)
                    },
                )
            }
        }

        composable(Screen.Downloads.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.settings.DownloadsScreen(onBack = { navController.popBackStack() })
            }
        }


        composable(Screen.HomeSections.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.settings.HomeSectionsScreen(onBack = { navController.popBackStack() })
            }
        }

        composable(Screen.ExcludedSongs.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.settings.ExcludedSongsScreen(onBack = { navController.popBackStack() })
            }
        }


        composable(Screen.Search.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onOpenArtist = { name, browseId ->
                        navController.navigate(Screen.ArtistDetail.createRoute(name, browseId))
                    },
                    onOpenAlbum = { title, artist, browseId ->
                        navController.navigate(Screen.AlbumDetail.createRoute(title, artist, browseId))
                    },
                    onOpenPlaylist = { playlistId ->
                        navController.navigate(Screen.FeedPlaylistDetail.createRoute(playlistId))
                    },
                )
            }
        }

        composable(Screen.Discover.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                DiscoverScreen(onBack = { navController.popBackStack() })
            }
        }

        composable(Screen.NewReleases.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.newreleases.NewReleasesScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }

        composable(Screen.Podcasts.route) {
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.podcast.PodcastsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenShow = { showId ->
                        navController.navigate(Screen.PodcastShow.createRoute(showId))
                    },
                )
            }
        }

        composable(
            route = Screen.PodcastShow.route,
            arguments = listOf(
                androidx.navigation.navArgument("showId") {
                    type = androidx.navigation.NavType.StringType
                },
            ),
        ) { backStackEntry ->
            val showId = backStackEntry.arguments?.getString("showId").orEmpty()
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.podcast.PodcastShowScreen(
                    showId = showId,
                    onBack = { navController.popBackStack() },
                )
            }
        }

        composable(
            route = Screen.FeedPlaylistDetail.route,
            arguments = listOf(
                androidx.navigation.navArgument("playlistId") {
                    type = androidx.navigation.NavType.StringType
                },
            ),
        ) { backStackEntry ->
            val playlistId = backStackEntry.arguments?.getString("playlistId").orEmpty()
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.feed.FeedPlaylistDetailScreen(
                    playlistId = playlistId,
                    onBack = { navController.popBackStack() },
                )
            }
        }

        composable(
            route = Screen.PlaylistDetail.route,
            arguments = listOf(
                androidx.navigation.navArgument("playlistId") {
                    type = androidx.navigation.NavType.LongType
                },
            ),
        ) { backStackEntry ->
            val playlistId = backStackEntry.arguments?.getLong("playlistId") ?: return@composable
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.playlist.PlaylistDetailScreen(
                    playlistId = playlistId,
                    onBack = { navController.popBackStack() },
                    onOpenPlaylist = { newId ->
                        navController.navigate(Screen.PlaylistDetail.createRoute(newId))
                    },
                )
            }
        }

        composable(
            route = Screen.ArtistDetail.route,
            arguments = listOf(
                androidx.navigation.navArgument("artistName") { type = androidx.navigation.NavType.StringType },
                androidx.navigation.navArgument("browseId") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { backStackEntry ->
            val artistName = backStackEntry.arguments?.getString("artistName").orEmpty()
            val browseId = backStackEntry.arguments?.getString("browseId")?.takeIf(String::isNotBlank)
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.artist.ArtistDetailScreen(
                    artistName = artistName,
                    browseId = browseId,
                    onBack = { navController.popBackStack() },
                    onOpenAlbum = { title, artist, id ->
                        navController.navigate(Screen.AlbumDetail.createRoute(title, artist, id))
                    },
                    onOpenArtist = { name, id ->
                        navController.navigate(Screen.ArtistDetail.createRoute(name, id))
                    },
                )
            }
        }

        composable(
            route = Screen.AlbumDetail.route,
            arguments = listOf(
                androidx.navigation.navArgument("albumTitle") { type = androidx.navigation.NavType.StringType },
                androidx.navigation.navArgument("artistName") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                },
                androidx.navigation.navArgument("browseId") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { backStackEntry ->
            val albumTitle = backStackEntry.arguments?.getString("albumTitle").orEmpty()
            val artistName = backStackEntry.arguments?.getString("artistName").orEmpty()
            val browseId = backStackEntry.arguments?.getString("browseId")?.takeIf(String::isNotBlank)
            BackAwareScreen(onBack = { navController.popBackStack() }) {
                app.tunvio.ui.screens.album.AlbumDetailScreen(
                    albumTitle = albumTitle,
                    artistName = artistName,
                    browseId = browseId,
                    onBack = { navController.popBackStack() },
                    onOpenArtist = { name, id ->
                        navController.navigate(Screen.ArtistDetail.createRoute(name, id))
                    },
                    onOpenAlbum = { title, artist, id ->
                        navController.navigate(Screen.AlbumDetail.createRoute(title, artist, id))
                    },
                )
            }
        }
    }
    // Check for releases in the app-wide manager and show the same prompt
    // after the black startup animation, regardless of login or guest state.
    if (
        currentRoute != null &&
        currentRoute != Screen.Splash.route &&
        updateInfo.isUpdateAvailable &&
        !updateInfo.isDismissed
    ) {
        AlertDialog(
            onDismissRequest = { updateBridge.dismiss(updateInfo.latestVersion) },
            shape = RoundedCornerShape(14.dp),
            title = { Text("Tunvio update available", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    Text("Version ${updateInfo.latestVersion} is ready.")
                    if (updateInfo.releaseNotes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            updateInfo.releaseNotes.take(420).let {
                                if (updateInfo.releaseNotes.length > 420) "${it}…" else it
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { updateBridge.open(updateContext) }) {
                    Text("View update")
                }
            },
            dismissButton = {
                TextButton(onClick = { updateBridge.dismiss(updateInfo.latestVersion) }) {
                    Text("Later")
                }
            },
        )
    }
}

@Composable
private fun LaunchGate(onAnimationFinished: () -> Unit) {
    // Starts true: Tunvio shows its static lockup immediately instead of
    // playing the upstream KatMusic brand-sting video first.
    var videoFinished by remember { mutableStateOf(true) }
    var lockupStarted by remember { mutableStateOf(false) }

    // The centred emblem is the Tunvio mark. Keep the static mark there
    // for a beat, then resolve it into the wordmark lockup instead of fading
    // the logo up from black.
    val haloAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (videoFinished) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 850,
            delayMillis = 40,
            easing = androidx.compose.animation.core.FastOutSlowInEasing,
        ),
        label = "startupHaloFade",
    )
    val underlineProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (lockupStarted) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 420,
            delayMillis = 220,
            easing = androidx.compose.animation.core.FastOutSlowInEasing,
        ),
        label = "startupUnderline",
    )
    val logoOffset by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (lockupStarted) 0.dp else 86.dp,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 620,
            easing = androidx.compose.animation.core.FastOutSlowInEasing,
        ),
        label = "startupLogoSlide",
    )
    val wordmarkAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (lockupStarted) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 480,
            delayMillis = 90,
        ),
        label = "startupWordmarkFade",
    )
    val wordmarkOffset by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (lockupStarted) 0.dp else 22.dp,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 520,
            delayMillis = 70,
            easing = androidx.compose.animation.core.FastOutSlowInEasing,
        ),
        label = "startupWordmarkSlide",
    )

    // The clip is ~1.37 seconds. This is only a broken-decoder fallback;
    // normal completion is driven by VideoView's completion callback.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(4_000L)
        if (!videoFinished) {
            android.util.Log.w("TunvioSplash", "Logo animation timed out; showing static brand mark")
            videoFinished = true
        }
    }
    LaunchedEffect(videoFinished) {
        if (videoFinished) {
            // Hold the held emblem long enough to read, then resolve the lockup
            // before navigation starts.
            kotlinx.coroutines.delay(180L)
            lockupStarted = true
            kotlinx.coroutines.delay(640L)
            onAnimationFinished()
        }
    }

    Box(
        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF000000)),
        contentAlignment = Alignment.Center,
    ) {
        // Tunvio startup: no brand-sting video (the upstream clip was the
        // KatMusic emblem). The static Tunvio lockup below IS the splash —
        // videoFinished starts true so the lockup animation runs immediately.

        // A quiet white bloom bridges the held frame and the static lockup.
        Box(
            modifier = Modifier
                .size(300.dp)
                .graphicsLayer {
                    alpha = haloAlpha
                    val scale = 0.84f + haloAlpha * 0.16f
                    scaleX = scale
                    scaleY = scale
                }
                .background(
                    brush = androidx.compose.ui.graphics.Brush.radialGradient(
                        colors = listOf(
                            androidx.compose.ui.graphics.Color(0x40FFFFFFL),
                            androidx.compose.ui.graphics.Color(0x00FFFFFFL),
                        ),
                    ),
                    shape = androidx.compose.foundation.shape.CircleShape,
                ),
        )

        // Fixed-width composition is essential here: the row does not grow
        // when the app name appears, so the logo has one clean, predictable
        // centre-to-left motion rather than jumping as the layout recentres.
        Column(
            modifier = Modifier.alpha(if (videoFinished) 1f else 0f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.foundation.layout.Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
            ) {
                androidx.compose.foundation.Image(
                    painter = painterResource(app.tunvio.R.drawable.tunvio_logo),
                    contentDescription = "Tunvio logo",
                    modifier = Modifier
                        .size(88.dp)
                        .offset(x = logoOffset),
                )
                Column(
                    modifier = Modifier
                        .offset(x = wordmarkOffset)
                        .alpha(wordmarkAlpha),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Text(
                        text = "Tunvio",
                        color = androidx.compose.ui.graphics.Color.White,
                        style = MaterialTheme.typography.headlineLarge,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .size(width = 48.dp * underlineProgress, height = 2.dp)
                            .background(
                                brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                                    colors = listOf(
                                        androidx.compose.ui.graphics.Color.Transparent,
                                        androidx.compose.ui.graphics.Color(0xFFFFFFFF),
                                        androidx.compose.ui.graphics.Color(0xFF8A8A8A),
                                        androidx.compose.ui.graphics.Color.Transparent,
                                    ),
                                ),
                                shape = RoundedCornerShape(1.dp),
                            ),
                    )
                }
            }
        }
    }
}
