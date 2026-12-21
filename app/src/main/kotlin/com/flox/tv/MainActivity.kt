package com.flox.tv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import com.flox.tv.core.ui.LocalPlaybackKeyInterceptor
import com.flox.tv.core.ui.PlaybackKeyInterceptorRegistry
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.flox.tv.core.data.AppUpdateInfo
import com.flox.tv.core.data.UserSettings
import com.flox.tv.core.ui.CinemaBackground
import com.flox.tv.core.ui.FloxButton
import com.flox.tv.core.ui.FloxColors
import com.flox.tv.core.ui.FloxTheme
import com.flox.tv.core.ui.ScreenCalibration
import com.flox.tv.core.ui.FloxTokens
import com.flox.tv.core.ui.LocalAccentColor
import com.flox.tv.feature.auth.AccountAppearanceScreen
import com.flox.tv.feature.auth.LoginScreen
import com.flox.tv.feature.auth.RouteManagerScreen
import com.flox.tv.feature.auth.WhoIsWatchingScreen
import com.flox.tv.feature.home.HomeScreen
import com.flox.tv.feature.library.CollectionDetailScreen
import com.flox.tv.feature.library.CollectionsScreen
import com.flox.tv.feature.library.FavoritesScreen
import com.flox.tv.feature.library.LibraryDetailScreen
import com.flox.tv.feature.library.LibraryListScreen
import com.flox.tv.feature.library.SearchScreen
import com.flox.tv.feature.media.MediaDetailScreen
import com.flox.tv.feature.media.PersonDetailScreen
import com.flox.tv.feature.playback.PlaybackScreen
import com.flox.tv.feature.settings.SettingsContent
import com.flox.tv.feature.settings.SettingsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

sealed interface Route {
    @Serializable data class Login(val canGoBack: Boolean = false) : Route
    @Serializable data class WhoIsWatching(val canGoBack: Boolean = false) : Route
    @Serializable data class AccountAppearance(val accountId: String) : Route
    @Serializable data object RouteManager : Route
    @Serializable data object Home : Route
    @Serializable data object LibraryList : Route
    @Serializable data class LibraryDetail(
        val libraryId: String,
        val libraryName: String,
        val collectionType: String
    ) : Route
    @Serializable data object Collections : Route
    @Serializable data class CollectionDetail(
        val collectionId: String,
        val collectionTitle: String
    ) : Route
    @Serializable data object Favorites : Route
    @Serializable data object Search : Route
    @Serializable data class MediaDetail(val itemId: String) : Route
    @Serializable data class PersonDetail(val personId: String, val fallbackName: String) : Route
    @Serializable data class Playback(
        val itemId: String,
        val title: String,
        val startPositionMs: Long = 0L,
        val nextEpisodeId: String? = null,
        val mediaSourceId: String? = null,
        val overrideAccountId: String? = null
    ) : Route
    @Serializable data object Settings : Route
}

class MainActivity : ComponentActivity() {

    private var pendingDeepLinkUri by mutableStateOf<Uri?>(null)
    // MITNC-1.0 v0.5.16: 手机版 PiP（播放页时离开应用进小窗）
    @Volatile var pipEligible: Boolean = false

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (pipEligible && android.os.Build.VERSION.SDK_INT >= 26) {
            runCatching {
                val params = android.app.PictureInPictureParams.Builder()
                    .setAspectRatio(android.util.Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            }
        }
    }
    private val playbackKeyRegistry = PlaybackKeyInterceptorRegistry()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (playbackKeyRegistry.dispatch(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { pendingDeepLinkUri = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as FloxApplication
        intent?.data?.let { pendingDeepLinkUri = it }

        setContent {
            val scope = rememberCoroutineScope()
            val settings by app.settingsRepository.settings.collectAsState(initial = UserSettings())
            val session by app.authRepository.session.collectAsState()
            val routeNotice by app.authRepository.routeNotice.collectAsState()

            CompositionLocalProvider(LocalPlaybackKeyInterceptor provides playbackKeyRegistry) {
            FloxTheme(
                accentHex = session?.accentHex ?: "#3B82F6",
                themeMode = settings.themeMode,
                calibration = ScreenCalibration(
                    uiScalePercent = settings.uiScalePercent,
                    offsetXDp = settings.screenOffsetXDp,
                    offsetYDp = settings.screenOffsetYDp,
                    overscanPercent = settings.overscanPercent
                )
            ) {
                var startupRoute by remember { mutableStateOf<Route?>(null) }
                var pendingCrash by remember { mutableStateOf<CrashRecoveryInfo?>(null) }
                var showCrashLogDetail by remember { mutableStateOf(false) }
                var crashExportResult by remember { mutableStateOf<String?>(null) }
                var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
                var updateInstallMsg by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(Unit) {
                    pendingCrash = runCatching { app.crashHandler.getPendingCrash() }.getOrNull()
                    val bootResult = runCatching {
                        kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                            val restored = app.authRepository.restoreSession()
                            val initialSettings = app.settingsRepository.settings.first()
                            val hasAccounts = app.authRepository.hasAnyAccounts()
                            Triple(restored, initialSettings, hasAccounts)
                        }
                    }.getOrNull()
                    if (bootResult == null) {
                        startupRoute = Route.Login(canGoBack = false)
                        return@LaunchedEffect
                    }
                    val (restored, initialSettings, hasAccounts) = bootResult
                    startupRoute = when {
                        restored == null && !hasAccounts -> Route.Login(canGoBack = false)
                        restored == null && hasAccounts -> Route.WhoIsWatching(canGoBack = false)
                        initialSettings.showWhoIsWatchingOnLaunch && hasAccounts -> Route.WhoIsWatching(canGoBack = false)
                        else -> Route.Home
                    }

                    // Silent background update check (never disturbs user on failure)
                    if (initialSettings.updateFeedUrl.isNotBlank()) {
                        launch {
                            availableUpdate = app.appUpdateManager.checkForUpdate(
                                initialSettings.updateFeedUrl,
                                BuildConfig.VERSION_CODE
                            )
                        }
                    }

                    // Silent Android TV Home Screen Channel sync (API 26+)
                    if (restored != null && initialSettings.tvHomeChannelEnabled) {
                        launch { app.tvHomeChannelPublisher.syncChannel(true) }
                    }
                }

                LaunchedEffect(routeNotice) {
                    if (routeNotice != null) {
                        delay(4500L)
                        app.authRepository.clearRouteNotice()
                    }
                }

                val resolvedStart = startupRoute
                if (resolvedStart == null) {
                    CinemaBackground {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = LocalAccentColor.current)
                        }
                    }
                    return@FloxTheme
                }

                val navController = rememberNavController()

                // Handle Android TV Home Channel deep links (`flox://detail/<id>`, `flox://play/<id>?pos=<ms>`)
                LaunchedEffect(pendingDeepLinkUri, session) {
                    val uri = pendingDeepLinkUri ?: return@LaunchedEffect
                    if (session == null) return@LaunchedEffect
                    pendingDeepLinkUri = null
                    when (uri.host) {
                        "detail" -> {
                            val id = uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
                            navController.navigate(Route.MediaDetail(id))
                        }
                        "play" -> {
                            val id = uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
                            val pos = uri.getQueryParameter("pos")?.toLongOrNull() ?: 0L
                            navController.navigate(Route.Playback(itemId = id, title = "继续播放", startPositionMs = pos))
                        }
                        "home" -> {
                            navController.navigate(Route.Home) { popUpTo(0) { inclusive = true } }
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = resolvedStart
                    ) {
                        composable<Route.Login> { backStack ->
                            app.crashHandler.recordLastRoute("login")
                            val args = backStack.toRoute<Route.Login>()
                            LoginScreen(
                                authRepository = app.authRepository,
                                overscanPercent = settings.overscanPercent,
                                canGoBack = args.canGoBack,
                                onBack = { navController.popBackStack() },
                                onLoginSuccess = {
                                    navController.navigate(Route.Home) {
                                        popUpTo(0) { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable<Route.WhoIsWatching> { backStack ->
                            app.crashHandler.recordLastRoute("who_is_watching")
                            val args = backStack.toRoute<Route.WhoIsWatching>()
                            WhoIsWatchingScreen(
                                authRepository = app.authRepository,
                                overscanPercent = settings.overscanPercent,
                                onAccountSelected = {
                                    navController.navigate(Route.Home) {
                                        popUpTo(0) { inclusive = true }
                                    }
                                },
                                onAddAccount = {
                                    navController.navigate(Route.Login(canGoBack = true))
                                },
                                onEditAppearance = { acc ->
                                    navController.navigate(Route.AccountAppearance(acc.id))
                                },
                                onBack = if (args.canGoBack) ({ navController.popBackStack() }) else null
                            )
                        }

                        composable<Route.AccountAppearance> { backStack ->
                            val args = backStack.toRoute<Route.AccountAppearance>()
                            AccountAppearanceScreen(
                                authRepository = app.authRepository,
                                accountId = args.accountId,
                                overscanPercent = settings.overscanPercent,
                                onSaved = { navController.popBackStack() },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<Route.RouteManager> {
                            app.crashHandler.recordLastRoute("route_manager")
                            RouteManagerScreen(
                                authRepository = app.authRepository,
                                overscanPercent = settings.overscanPercent,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<Route.Home> {
                            app.crashHandler.recordLastRoute("home")
                            val s = session
                            val label = if (s != null) "${s.displayName} · ${s.serverName}" else "未连接"
                            HomeScreen(
                                authRepository = app.authRepository,
                                embyRepository = app.embyRepository,
                                externalMetadataRepository = app.externalMetadataRepository,
                                settings = settings,
                                accountKey = "${s?.accountId}_${s?.routeId}",
                                activeAccountId = s?.accountId,
                                serverLabel = label,
                                routeLabel = s?.routeLabel ?: "默认",
                                overscanPercent = settings.overscanPercent,
                                onOpenDetails = { item ->
                                    navController.navigate(Route.MediaDetail(item.id))
                                },
                                onDirectPlay = { item ->
                                    navController.navigate(
                                        Route.Playback(
                                            itemId = item.id,
                                            title = item.displayTitle,
                                            startPositionMs = item.playbackPositionMs
                                        )
                                    )
                                },
                                onDirectPlayFromAccount = { item, overrideAccountId ->
                                    navController.navigate(
                                        Route.Playback(
                                            itemId = item.id,
                                            title = item.displayTitle,
                                            startPositionMs = item.playbackPositionMs,
                                            overrideAccountId = overrideAccountId
                                        )
                                    )
                                },
                                onAddServer = { navController.navigate(Route.Login(canGoBack = true)) },
                                onOpenRoutes = { navController.navigate(Route.RouteManager) },
                                settingsTabContent = { onSubPageActiveChanged ->
                                    SettingsContent(
                                        embyRepository = app.embyRepository,
                                        settingsRepository = app.settingsRepository,
                                        backupRestoreManager = app.backupRestoreManager,
                                        appUpdateManager = app.appUpdateManager,
                                        currentVersionCode = BuildConfig.VERSION_CODE,
                                        crashLogSummary = app.crashHandler.getSummary(),
                                        onExportCrashLogs = { app.crashHandler.exportLatestLog() },
                                        onSyncTvChannel = {
                                            scope.launch { app.tvHomeChannelPublisher.syncChannel(true) }
                                        },
                                        onOpenWhoIsWatching = { navController.navigate(Route.WhoIsWatching(canGoBack = true)) },
                                        onOpenRoutes = { navController.navigate(Route.RouteManager) },
                                        onLoggedOut = {
                                            scope.launch {
                                                runCatching { app.authRepository.logout() }
                                                navController.navigate(Route.Login(canGoBack = false)) {
                                                    popUpTo(0) { inclusive = true }
                                                }
                                            }
                                        },
                                        embeddedInTopNav = true,
                                        onSubPageActiveChanged = onSubPageActiveChanged
                                    )
                                }
                            )
                        }

                        composable<Route.LibraryList> {
                            app.crashHandler.recordLastRoute("library_list")
                            LibraryListScreen(
                                embyRepository = app.embyRepository,
                                overscanPercent = settings.overscanPercent,
                                serverName = session?.serverName ?: "Emby 服务器",
                                routeLabel = session?.routeLabel ?: "默认线路",
                                onOpenRoutes = { navController.navigate(Route.RouteManager) },
                                onOpenLibrary = { lib ->
                                    navController.navigate(
                                        Route.LibraryDetail(
                                            libraryId = lib.id,
                                            libraryName = lib.name,
                                            collectionType = lib.collectionType
                                        )
                                    )
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<Route.LibraryDetail> { backStack ->
                            val args = backStack.toRoute<Route.LibraryDetail>()
                            app.crashHandler.recordLastRoute("library_detail", args.libraryId)
                            LibraryDetailScreen(
                                embyRepository = app.embyRepository,
                                libraryId = args.libraryId,
                                libraryName = args.libraryName,
                                collectionType = args.collectionType,
                                overscanPercent = settings.overscanPercent,
                                onOpenDetails = { item ->
                                    navController.navigate(Route.MediaDetail(item.id))
                                },
                                onDirectPlay = { item ->
                                    navController.navigate(
                                        Route.Playback(
                                            itemId = item.id,
                                            title = item.title,
                                            startPositionMs = item.playbackPositionMs
                                        )
                                    )
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<Route.Collections> {
                            app.crashHandler.recordLastRoute("collections")
                            CollectionsScreen(
                                embyRepository = app.embyRepository,
                                overscanPercent = settings.overscanPercent,
                                onOpenCollection = { boxSet ->
                                    navController.navigate(Route.CollectionDetail(boxSet.id, boxSet.title))
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<Route.CollectionDetail> { backStack ->
                            val args = backStack.toRoute<Route.CollectionDetail>()
                            CollectionDetailScreen(
                                embyRepository = app.embyRepository,
                                collectionId = args.collectionId,
                                collectionTitle = args.collectionTitle,
                                overscanPercent = settings.overscanPercent,
                                onOpenDetails = { item ->
                                    navController.navigate(Route.MediaDetail(item.id))
                                },
                                onDirectPlay = { item ->
                                    navController.navigate(
                                        Route.Playback(
                                            itemId = item.id,
                                            title = item.title,
                                            startPositionMs = item.playbackPositionMs
                                        )
                                    )
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<Route.Favorites> {
                            app.crashHandler.recordLastRoute("favorites")
                            FavoritesScreen(
                                embyRepository = app.embyRepository,
                                overscanPercent = settings.overscanPercent,
                                onOpenDetails = { item ->
                                    navController.navigate(Route.MediaDetail(item.id))
                                },
                                onDirectPlay = { item ->
                                    navController.navigate(
                                        Route.Playback(
                                            itemId = item.id,
                                            title = item.title,
                                            startPositionMs = item.playbackPositionMs
                                        )
                                    )
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<Route.Search> {
                            app.crashHandler.recordLastRoute("search")
                            SearchScreen(
                                embyRepository = app.embyRepository,
                                overscanPercent = settings.overscanPercent,
                                onOpenDetails = { item ->
                                    navController.navigate(Route.MediaDetail(item.id))
                                },
                                onOpenCollection = { boxSet ->
                                    navController.navigate(Route.CollectionDetail(boxSet.id, boxSet.title))
                                },
                                onDirectPlay = { item ->
                                    navController.navigate(
                                        Route.Playback(
                                            itemId = item.id,
                                            title = item.title,
                                            startPositionMs = item.playbackPositionMs
                                        )
                                    )
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<Route.MediaDetail> { backStack ->
                            val args = backStack.toRoute<Route.MediaDetail>()
                            app.crashHandler.recordLastRoute("media_detail", args.itemId)
                            MediaDetailScreen(
                                embyRepository = app.embyRepository,
                                externalMetadataRepository = app.externalMetadataRepository,
                                settings = settings,
                                itemId = args.itemId,
                                overscanPercent = settings.overscanPercent,
                                onPlayItem = { id, title, startMs, nextEpId, mediaSourceId, overrideAccountId ->
                                    navController.navigate(
                                        Route.Playback(
                                            itemId = id,
                                            title = title,
                                            startPositionMs = startMs,
                                            nextEpisodeId = nextEpId,
                                            mediaSourceId = mediaSourceId,
                                            overrideAccountId = overrideAccountId
                                        )
                                    )
                                },
                                onOpenPerson = { personId, personName ->
                                    navController.navigate(Route.PersonDetail(personId, personName))
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<Route.PersonDetail> { backStack ->
                            val args = backStack.toRoute<Route.PersonDetail>()
                            PersonDetailScreen(
                                embyRepository = app.embyRepository,
                                personId = args.personId,
                                fallbackName = args.fallbackName,
                                overscanPercent = settings.overscanPercent,
                                onOpenDetails = { item ->
                                    navController.navigate(Route.MediaDetail(item.id))
                                },
                                onDirectPlay = { item ->
                                    navController.navigate(
                                        Route.Playback(
                                            itemId = item.id,
                                            title = item.title,
                                            startPositionMs = item.playbackPositionMs
                                        )
                                    )
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable<Route.Playback> { backStack ->
                            DisposableEffect(Unit) {
                                pipEligible = true
                                onDispose { pipEligible = false }
                            }
                            val args = backStack.toRoute<Route.Playback>()
                            app.crashHandler.recordLastRoute("media_detail", args.itemId)
                            PlaybackScreen(
                                sessionManager = app.playbackSessionManager,
                                settingsRepository = app.settingsRepository,
                                itemId = args.itemId,
                                title = args.title,
                                startPositionMs = args.startPositionMs,
                                nextEpisodeId = args.nextEpisodeId,
                                mediaSourceId = args.mediaSourceId,
                                overrideAccountId = args.overrideAccountId,
                                settings = settings,
                                onPlayNextEpisode = { nextId ->
                                    navController.navigate(
                                        Route.Playback(
                                            itemId = nextId,
                                            title = args.title,
                                            startPositionMs = 0L,
                                            nextEpisodeId = null,
                                            mediaSourceId = null,
                                            overrideAccountId = args.overrideAccountId
                                        )
                                    ) {
                                        popUpTo(args) { inclusive = true }
                                    }
                                },
                                onSwitchEpisode = { targetId, targetTitle, targetStartMs, followingId ->
                                    navController.navigate(
                                        Route.Playback(
                                            itemId = targetId,
                                            title = targetTitle,
                                            startPositionMs = targetStartMs,
                                            nextEpisodeId = followingId,
                                            mediaSourceId = null,
                                            overrideAccountId = args.overrideAccountId
                                        )
                                    ) {
                                        popUpTo(args) { inclusive = true }
                                    }
                                },
                                onExit = { navController.popBackStack() }
                            )
                        }

                        composable<Route.Settings> {
                            app.crashHandler.recordLastRoute("settings")
                            SettingsScreen(
                                authRepository = app.authRepository,
                                embyRepository = app.embyRepository,
                                settingsRepository = app.settingsRepository,
                                backupRestoreManager = app.backupRestoreManager,
                                appUpdateManager = app.appUpdateManager,
                                currentVersionCode = BuildConfig.VERSION_CODE,
                                crashLogSummary = app.crashHandler.getSummary(),
                                onExportCrashLogs = { app.crashHandler.exportLatestLog() },
                                onSyncTvChannel = {
                                    scope.launch { app.tvHomeChannelPublisher.syncChannel(true) }
                                },
                                onOpenWhoIsWatching = { navController.navigate(Route.WhoIsWatching(canGoBack = true)) },
                                onOpenAppearance = { accId -> navController.navigate(Route.AccountAppearance(accId)) },
                                onOpenRoutes = { navController.navigate(Route.RouteManager) },
                                onLoggedOut = {
                                    navController.navigate(Route.Login(canGoBack = false)) {
                                        popUpTo(0) { inclusive = true }
                                    }
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }

                    // Global non-blocking toast banner for automatic multi-route failover
                    AnimatedVisibility(
                        visible = routeNotice != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 18.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(FloxTokens.RadiusPill))
                                .background(LocalAccentColor.current.copy(alpha = 0.94f))
                                .padding(horizontal = 20.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = routeNotice.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                        }
                    }

                    // Crash Recovery Dialog (Requirement 14)
                    pendingCrash?.let { crash ->
                        Dialog(onDismissRequest = {
                            app.crashHandler.acknowledgeCrash()
                            pendingCrash = null
                        }) {
                            Column(
                                modifier = Modifier
                                    .width(560.dp)
                                    .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
                                    .background(FloxColors.Surface)
                                    .border(1.dp, FloxColors.ErrorRed.copy(alpha = 0.5f), RoundedCornerShape(FloxTokens.RadiusLarge))
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text("检测到上次异常退出", style = MaterialTheme.typography.headlineMedium, color = FloxColors.ErrorRed)
                                Text(
                                    text = "您的账号和配置已完好保留。您可以恢复上次访问的页面，或查看/导出崩溃日志（${crash.logFileName}）。",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (showCrashLogDetail) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 200.dp)
                                            .clip(RoundedCornerShape(FloxTokens.RadiusSmall))
                                            .background(FloxColors.BackgroundDeep)
                                            .padding(10.dp)
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        Text(
                                            text = crash.logContent,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = FloxColors.TextSecondary
                                        )
                                    }
                                }
                                crashExportResult?.let {
                                    Text(it, style = MaterialTheme.typography.labelMedium, color = FloxColors.WatchedGreen)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (session != null && crash.lastRouteKey != null && crash.lastRouteKey != "home") {
                                        FloxButton(
                                            text = "恢复上次页面",
                                            primary = true,
                                            onClick = {
                                                app.crashHandler.acknowledgeCrash()
                                                pendingCrash = null
                                                when (crash.lastRouteKey) {
                                                    "media_detail" -> crash.lastRouteArg?.let { navController.navigate(Route.MediaDetail(it)) }
                                                    "settings" -> navController.navigate(Route.Settings)
                                                    "search" -> navController.navigate(Route.Search)
                                                    "favorites" -> navController.navigate(Route.Favorites)
                                                    "collections" -> navController.navigate(Route.Collections)
                                                    "library_list" -> navController.navigate(Route.LibraryList)
                                                }
                                            }
                                        )
                                    }
                                    FloxButton(
                                        text = if (showCrashLogDetail) "收起日志" else "查看日志",
                                        onClick = { showCrashLogDetail = !showCrashLogDetail }
                                    )
                                    FloxButton(
                                        text = "导出日志",
                                        onClick = { crashExportResult = app.crashHandler.exportLatestLog() }
                                    )
                                    FloxButton(
                                        text = "关闭",
                                        onClick = {
                                            app.crashHandler.acknowledgeCrash()
                                            pendingCrash = null
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Non-intrusive In-App Update Dialog (Requirement 12)
                    availableUpdate?.let { info ->
                        Dialog(onDismissRequest = { availableUpdate = null }) {
                            Column(
                                modifier = Modifier
                                    .width(500.dp)
                                    .clip(RoundedCornerShape(FloxTokens.RadiusLarge))
                                    .background(FloxColors.Surface)
                                    .border(1.dp, LocalAccentColor.current.copy(alpha = 0.5f), RoundedCornerShape(FloxTokens.RadiusLarge))
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text("发现 Flox 新版本 v${info.versionName}", style = MaterialTheme.typography.headlineMedium)
                                if (info.changelog.isNotBlank()) {
                                    Text(
                                        text = info.changelog.take(400),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                updateInstallMsg?.let {
                                    Text(it, style = MaterialTheme.typography.labelMedium, color = FloxColors.RatingGold)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    FloxButton(
                                        text = "立即下载安装",
                                        primary = true,
                                        onClick = {
                                            updateInstallMsg = "正在下载安装包..."
                                            scope.launch {
                                                app.appUpdateManager.downloadAndLaunchInstaller(info).fold(
                                                    onSuccess = {
                                                        updateInstallMsg = "已唤起系统安装器"
                                                        availableUpdate = null
                                                    },
                                                    onFailure = { e -> updateInstallMsg = "下载失败：${e.message}" }
                                                )
                                            }
                                        }
                                    )
                                    FloxButton(text = "稍后再说", onClick = { availableUpdate = null })
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}
