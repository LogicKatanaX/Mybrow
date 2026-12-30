package com.mybrow.app.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mybrow.app.browser.BrowserEvent
import com.mybrow.app.browser.BrowserTab
import com.mybrow.app.browser.FullscreenVideoState
import com.mybrow.app.data.BookmarkEntity
import com.mybrow.app.data.DohProvider
import com.mybrow.app.data.HOME_SCREEN_URL
import com.mybrow.app.data.ProxyMode
import com.mybrow.app.network.VpnStatus
import com.mybrow.app.ui.theme.MybrowPalette

@Composable
fun MybrowRootScreen(
    viewModel: BrowserViewModel,
    initialOpenDownloads: Boolean,
    onConsumeOpenDownloads: () -> Unit,
    isInPipMode: Boolean = false,
    pipDismissSignal: Int = 0,
    onUpdatePipState: (canAutoEnter: Boolean, width: Int, height: Int) -> Unit = { _, _, _ -> },
    onRequestPip: (width: Int, height: Int) -> Unit = { _, _ -> },
    onRequestStartBuiltInVpn: () -> Unit
) {
    val context = LocalContext.current
    val tabs by viewModel.tabs.collectAsState()
    val activeTab by viewModel.activeTab.collectAsState()
    val preferences by viewModel.preferences.collectAsState()
    val siteRules by viewModel.siteRules.collectAsState()
    val detectedVideos by viewModel.detectedVideosForActiveTab.collectAsState()
    val activeDownloads by viewModel.activeDownloads.collectAsState()
    val completedDownloads by viewModel.completedDownloads.collectAsState()
    val bookmarks by viewModel.bookmarks.collectAsState()
    val history by viewModel.history.collectAsState()
    val ruleCount by viewModel.adBlockRuleCount.collectAsState()
    val isUpdatingFilters by viewModel.isUpdatingFilters.collectAsState()
    val lastDohError by viewModel.lastDohError.collectAsState()
    val diagnosticState by viewModel.diagnosticState.collectAsState()
    val isDiagnosing by viewModel.isDiagnosing.collectAsState()
    val vpnStatus by viewModel.vpnStatus.collectAsState()
    val vpnHasConfig by viewModel.vpnHasConfig.collectAsState()
    val vpnConfigSummary by viewModel.vpnConfigSummary.collectAsState()
    val vpnLastError by viewModel.vpnLastError.collectAsState()
    val fullscreenVideo by viewModel.fullscreenVideo.collectAsState()

    var showDownloads by remember(initialOpenDownloads) { mutableStateOf(initialOpenDownloads) }
    var playerRequest by remember { mutableStateOf<PlayerRequest?>(null) }
    var popupDialogWebView by remember { mutableStateOf<WebView?>(null) }
    var externalIntentPending by remember { mutableStateOf<String?>(null) }
    var pendingSiteIssue by remember { mutableStateOf<BrowserEvent.SiteAccessIssue?>(null) }
    var showRecoverySheet by remember { mutableStateOf(false) }
    var lastBlockedPopupUrl by remember { mutableStateOf<String?>(null) }

    var showAdBlockSheet by remember { mutableStateOf(false) }
    var showVideoSheet by remember { mutableStateOf(false) }
    var showTabsSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showFindBar by remember { mutableStateOf(false) }
    var isOmniboxFocused by remember { mutableStateOf(false) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    var pipAspectW by remember { mutableIntStateOf(16) }
    var pipAspectH by remember { mutableIntStateOf(9) }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val omniboxFocusRequester = remember { FocusRequester() }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(fullscreenVideo, playerRequest, pipAspectW, pipAspectH) {
        onUpdatePipState(fullscreenVideo != null || playerRequest != null, pipAspectW, pipAspectH)
    }

    LaunchedEffect(activeTab?.id) {
        pendingSiteIssue = null
    }

    LaunchedEffect(initialOpenDownloads) {
        if (initialOpenDownloads) {
            showDownloads = true
            onConsumeOpenDownloads()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is BrowserEvent.PopupBlocked -> {
                    // Silent block: record URL for optional allow in Shield sheet without sliding snackbars
                    if (event.url.startsWith("http")) {
                        lastBlockedPopupUrl = event.url
                    }
                }
                is BrowserEvent.OpenPopupDialog -> {
                    popupDialogWebView = event.webView
                }
                is BrowserEvent.ClosePopupDialog -> {
                    popupDialogWebView = null
                }
                is BrowserEvent.DownloadQueued -> {
                    snackbarHostState.showSnackbar("Downloading ${event.fileName}", duration = SnackbarDuration.Short)
                }
                is BrowserEvent.ConfirmExternalIntent -> {
                    externalIntentPending = event.url
                }
                is BrowserEvent.SiteAccessIssue -> {
                    if (event.isConnectionResetOrDns) {
                        pendingSiteIssue = event
                    }
                }
            }
        }
    }

    // Hierarchical Back handling: never exits on a single accidental back or popup tab
    BackHandler(enabled = true) {
        when {
            fullscreenVideo != null -> viewModel.exitFullscreenVideo()
            playerRequest != null -> playerRequest = null
            isOmniboxFocused -> focusManager.clearFocus()
            popupDialogWebView != null -> {
                val pwv = popupDialogWebView
                if (pwv != null && pwv.canGoBack()) {
                    pwv.goBack()
                } else {
                    popupDialogWebView = null
                }
            }
            showDownloads -> showDownloads = false
            showRecoverySheet -> showRecoverySheet = false
            externalIntentPending != null -> externalIntentPending = null
            showAdBlockSheet -> showAdBlockSheet = false
            showVideoSheet -> showVideoSheet = false
            showTabsSheet -> showTabsSheet = false
            showBookmarksSheet -> showBookmarksSheet = false
            showHistorySheet -> showHistorySheet = false
            showSettingsSheet -> showSettingsSheet = false
            showFindBar -> {
                viewModel.findInPage("")
                showFindBar = false
            }
            activeTab?.canGoBack == true -> viewModel.goBack()
            activeTab?.parentTabId != null -> {
                activeTab?.let { viewModel.closeTab(it.id) }
            }
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs < 2000L) {
                    (context as? Activity)?.finish()
                } else {
                    lastBackPressMs = now
                    Toast.makeText(context, "Press Back again to exit", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    if (showDownloads) {
        DownloadsScreen(
            activeDownloads = activeDownloads,
            completedDownloads = completedDownloads,
            preferences = preferences,
            onBack = { showDownloads = false },
            onPlayVideo = { playerRequest = it },
            onPause = viewModel::pauseDownload,
            onResume = viewModel::resumeDownload,
            onRetry = viewModel::retryDownload,
            onRefreshUrl = viewModel::refreshDownloadUrl,
            onRename = viewModel::renameDownload,
            onCancelActive = viewModel::cancelDownload,
            onDeleteCompleted = viewModel::deleteCompleted,
            onEnqueueManualUrl = viewModel::enqueueManualUrl,
            onSetThreads = viewModel::setThreadsPerDownload,
            onSetMaxConcurrent = viewModel::setMaxConcurrentDownloads,
            onSetWifiOnly = viewModel::setWifiOnlyDownloads
        )
    } else {
        val isHomeScreen = activeTab?.url == HOME_SCREEN_URL
        val currentHost = if (isHomeScreen) null else activeTab?.url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
        val isBookmarked = !isHomeScreen && (activeTab?.url?.let { u -> bookmarks.any { it.url == u } } ?: false)
        val activeAdBlock = preferences.globalAdBlockEnabled && (siteRules[currentHost?.lowercase()]?.adBlockEnabled ?: true)

        Scaffold(
            containerColor = MybrowPalette.DeepAbyss,
            contentColor = MybrowPalette.SeafoamMist,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MybrowPalette.DeepAbyss)
                        .statusBarsPadding()
                ) {
                    TabStripRow(
                        tabs = tabs,
                        activeTabId = activeTab?.id,
                        onSelectTab = viewModel::selectTab,
                        onCloseTab = viewModel::closeTab,
                        onNewTab = { viewModel.createNewTab(incognito = false) }
                    )
                    if (!preferences.bottomAddressBar) {
                        OmniboxRow(
                            tab = activeTab,
                            searchEngineLabel = preferences.searchEngine.label,
                            focusRequester = omniboxFocusRequester,
                            onFocusChange = { isOmniboxFocused = it },
                            detectedVideoCount = detectedVideos.size,
                            adBlockActive = activeAdBlock,
                            vpnConnected = vpnStatus == VpnStatus.CONNECTED,
                            onSubmitUrl = viewModel::loadUrlOrSearch,
                            onReloadOrStop = { if (activeTab?.isLoading == true) viewModel.stopLoading() else viewModel.reload() },
                            onOpenAdBlock = { showAdBlockSheet = true },
                            onOpenVideos = { showVideoSheet = true },
                            onTapVpnBadge = {
                                if (vpnStatus == VpnStatus.CONNECTED) viewModel.disconnectVpn() else showSettingsSheet = true
                            }
                        )
                    }
                    if (bookmarks.isNotEmpty()) {
                        BookmarksBarRow(
                            bookmarks = bookmarks,
                            onOpenUrl = viewModel::loadUrlOrSearch
                        )
                    }
                    if (showFindBar) {
                        FindInPageBar(
                            onQueryChange = viewModel::findInPage,
                            onPrev = { viewModel.findNext(false) },
                            onNext = { viewModel.findNext(true) },
                            onClose = {
                                viewModel.findInPage("")
                                showFindBar = false
                            }
                        )
                    }
                    if (activeTab?.isLoading == true) {
                        LinearProgressIndicator(
                            progress = { (activeTab?.progress ?: 0) / 100f },
                            color = MybrowPalette.ElectricCyan,
                            trackColor = MybrowPalette.MidnightTrench,
                            modifier = Modifier.fillMaxWidth().height(2.5.dp)
                        )
                    } else {
                        HorizontalDivider(thickness = 1.dp, color = MybrowPalette.FrameBorder)
                    }
                }
            },
            bottomBar = {
                Surface(color = MybrowPalette.DeepAbyss, tonalElevation = 0.dp) {
                    Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
                        HorizontalDivider(thickness = 1.dp, color = MybrowPalette.FrameBorder)
                        if (preferences.bottomAddressBar) {
                            OmniboxRow(
                                tab = activeTab,
                                searchEngineLabel = preferences.searchEngine.label,
                                focusRequester = omniboxFocusRequester,
                                onFocusChange = { isOmniboxFocused = it },
                                detectedVideoCount = detectedVideos.size,
                                adBlockActive = activeAdBlock,
                                vpnConnected = vpnStatus == VpnStatus.CONNECTED,
                                onSubmitUrl = viewModel::loadUrlOrSearch,
                                onReloadOrStop = { if (activeTab?.isLoading == true) viewModel.stopLoading() else viewModel.reload() },
                                onOpenAdBlock = { showAdBlockSheet = true },
                                onOpenVideos = { showVideoSheet = true },
                                onTapVpnBadge = {
                                    if (vpnStatus == VpnStatus.CONNECTED) viewModel.disconnectVpn() else showSettingsSheet = true
                                }
                            )
                        }
                        BottomNavRow(
                            tab = activeTab,
                            tabCount = tabs.size,
                            activeDownloadCount = activeDownloads.size,
                            isBookmarked = isBookmarked,
                            vpnConnected = vpnStatus == VpnStatus.CONNECTED,
                            onBack = viewModel::goBack,
                            onForward = viewModel::goForward,
                            onHome = viewModel::goHome,
                            onOpenDownloads = { showDownloads = true },
                            onOpenTabs = { showTabsSheet = true },
                            onToggleBookmark = {
                                activeTab?.let { viewModel.toggleBookmark(it.title, it.url, isBookmarked) }
                            },
                            onOpenBookmarks = { showBookmarksSheet = true },
                            onOpenHistory = { showHistorySheet = true },
                            onToggleDesktop = viewModel::toggleDesktopMode,
                            onFindInPage = { showFindBar = !showFindBar },
                            onEnterPip = if (isHomeScreen) null else {
                                {
                                    viewModel.requestInlineVideoFullscreenForPip {
                                        onRequestPip(16, 9)
                                    }
                                }
                            },
                            onNewPrivateTab = { viewModel.createNewTab(incognito = true) },
                            onToggleVpn = {
                                if (vpnStatus == VpnStatus.CONNECTED || vpnStatus == VpnStatus.CONNECTING) {
                                    viewModel.disconnectVpn()
                                } else if (vpnHasConfig) {
                                    onRequestStartBuiltInVpn()
                                } else {
                                    showSettingsSheet = true
                                }
                            },
                            onOpenSettings = { showSettingsSheet = true }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                activeTab?.let { current ->
                    if (isHomeScreen) {
                        GoogleHomeScreen(
                            searchEngine = preferences.searchEngine,
                            isIncognito = current.isIncognito,
                            adBlockActive = activeAdBlock,
                            vpnConnected = vpnStatus == VpnStatus.CONNECTED,
                            bookmarks = bookmarks,
                            onFocusSearchBar = {
                                omniboxFocusRequester.requestFocus()
                                keyboardController?.show()
                            },
                            onOpenUrl = viewModel::loadUrlOrSearch,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        WebViewHostContainer(
                            tabId = current.id,
                            getOrCreateWebView = viewModel::getOrCreateWebView,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // Static, non-sliding compact recovery chip only when connection reset/DNS fails
                pendingSiteIssue?.let { issue ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(20.dp),
                        tonalElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                        ) {
                            Text(
                                text = "${issue.reason} · Fix",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.clickable { showRecoverySheet = true }
                            )
                            IconButton(
                                onClick = { pendingSiteIssue = null },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                // Built-in floating Video Downloader button overlaid on active web pages (hidden on Google Home Screen)
                if (!isHomeScreen) {
                    if (detectedVideos.isNotEmpty()) {
                        ExtendedFloatingActionButton(
                            onClick = { showVideoSheet = true },
                            icon = { Icon(Icons.Default.FileDownload, contentDescription = "Downloadable Videos") },
                            text = { Text("Videos (${detectedVideos.size})") },
                            containerColor = MybrowPalette.ElectricCyan,
                            contentColor = MybrowPalette.DeepAbyss,
                            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 14.dp)
                                .border(1.dp, MybrowPalette.NeonTentacle.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                        )
                    } else {
                        FloatingActionButton(
                            onClick = {
                                viewModel.triggerDeepVideoScan()
                                showVideoSheet = true
                            },
                            containerColor = MybrowPalette.MidnightTrench.copy(alpha = 0.94f),
                            contentColor = MybrowPalette.SeafoamMist,
                            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 14.dp)
                                .size(48.dp)
                                .border(1.dp, MybrowPalette.ElectricCyan.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        ) {
                            Icon(
                                imageVector = Icons.Default.FileDownload,
                                contentDescription = "Downloadable Videos"
                            )
                        }
                    }
                }
            }
        }

        if (showAdBlockSheet) {
            AdBlockControlSheet(
                currentHost = currentHost,
                tab = activeTab,
                preferences = preferences,
                siteRule = currentHost?.lowercase()?.let { siteRules[it] },
                loadedRuleCount = ruleCount,
                isUpdatingFilters = isUpdatingFilters,
                lastBlockedPopupUrl = lastBlockedPopupUrl,
                onAllowLastPopup = { url ->
                    lastBlockedPopupUrl = null
                    showAdBlockSheet = false
                    viewModel.allowAndOpenPopupUrl(url)
                },
                onDismiss = { showAdBlockSheet = false },
                onToggleSiteAdBlock = viewModel::toggleSiteAdBlock,
                onToggleSitePopupGuard = viewModel::toggleSitePopupGuard,
                onSetGlobalAdBlock = viewModel::setGlobalAdBlock,
                onSetGlobalAntiAdblock = viewModel::setGlobalAntiAdblock,
                onSetGlobalPopupGuard = viewModel::setGlobalPopupGuard,
                onUpdateFilterLists = {
                    viewModel.updateFilterLists { res ->
                        val msg = res.fold(
                            onSuccess = { "Updated: $it active rules" },
                            onFailure = { "Update failed: ${it.message}" }
                        )
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }

        if (showVideoSheet) {
            DetectedVideosSheet(
                videos = detectedVideos,
                onDismiss = { showVideoSheet = false },
                onRescan = viewModel::triggerDeepVideoScan,
                onOpenDownloads = {
                    showVideoSheet = false
                    showDownloads = true
                },
                onDownload = { video, variant ->
                    viewModel.downloadDetectedVideo(video, variant)
                },
                onPlay = { video, variant ->
                    showVideoSheet = false
                    val playUri = if (variant?.audioUrl != null) video.url else (variant?.url ?: video.url)
                    playerRequest = PlayerRequest(
                        title = video.title,
                        uri = playUri,
                        referer = video.referer,
                        userAgent = video.userAgent,
                        cookies = video.cookies
                    )
                }
            )
        }

        if (showTabsSheet) {
            TabsSwitcherSheet(
                tabs = tabs,
                activeTabId = activeTab?.id,
                onDismiss = { showTabsSheet = false },
                onSelectTab = viewModel::selectTab,
                onCloseTab = viewModel::closeTab,
                onNewTab = { incognito -> viewModel.createNewTab(incognito = incognito) }
            )
        }

        if (showBookmarksSheet) {
            BookmarksSheet(
                bookmarks = bookmarks,
                onDismiss = { showBookmarksSheet = false },
                onOpenUrl = viewModel::loadUrlOrSearch,
                onRemoveBookmark = { viewModel.toggleBookmark(it.title, it.url, true) }
            )
        }

        if (showHistorySheet) {
            HistorySheet(
                history = history,
                onDismiss = { showHistorySheet = false },
                onOpenUrl = viewModel::loadUrlOrSearch,
                onDeleteItem = viewModel::deleteHistoryItem,
                onClearAll = viewModel::clearHistory
            )
        }

        if (showSettingsSheet) {
            BrowserSettingsSheet(
                preferences = preferences,
                lastDohError = lastDohError,
                vpnStatus = vpnStatus,
                vpnHasConfig = vpnHasConfig,
                vpnSummary = vpnConfigSummary,
                vpnLastError = vpnLastError,
                isOrbotInstalled = viewModel.isOrbotInstalled(),
                isWarpInstalled = viewModel.isWarpInstalled(),
                onDismiss = { showSettingsSheet = false },
                onSetSearchEngine = viewModel::setSearchEngine,
                onSetNativeHomeScreen = viewModel::setNativeHomeScreen,
                onSetBottomBar = viewModel::setBottomAddressBar,
                onSetForceDark = viewModel::setForceDarkWeb,
                onSetDohProvider = viewModel::setDohProvider,
                onSetStrictDoh = viewModel::setStrictDoh,
                onSetProxyMode = viewModel::setProxyMode,
                onSetCustomProxy = viewModel::setCustomProxy,
                onTestProxy = viewModel::testProxyReachable,
                onSaveVpnConfig = viewModel::saveVpnConfig,
                onClearVpnConfig = viewModel::clearVpnConfig,
                onConnectVpn = onRequestStartBuiltInVpn,
                onDisconnectVpn = viewModel::disconnectVpn,
                onLaunchOrbot = {
                    if (!viewModel.launchOrbotApp()) {
                        Toast.makeText(context, "Orbot app not found", Toast.LENGTH_SHORT).show()
                    }
                },
                onLaunchWarp = {
                    if (!viewModel.launchWarpApp()) {
                        Toast.makeText(context, "1.1.1.1 WARP app not found", Toast.LENGTH_SHORT).show()
                    }
                },
                onOpenVpnSettings = viewModel::openAndroidVpnSettings,
                onOpenNetworkSettings = viewModel::openAndroidNetworkSettings
            )
        }

        if (showRecoverySheet) {
            pendingSiteIssue?.let { issue ->
                SiteAccessRecoverySheet(
                    issue = issue,
                    currentDoh = preferences.dohProvider,
                    diagnostic = diagnosticState,
                    isDiagnosing = isDiagnosing,
                    vpnHasConfig = vpnHasConfig,
                    vpnStatus = vpnStatus,
                    isOrbotInstalled = viewModel.isOrbotInstalled(),
                    isWarpInstalled = viewModel.isWarpInstalled(),
                    onRunDiagnostic = viewModel::runConnectionDiagnostic,
                    onDismiss = { showRecoverySheet = false },
                    onEnableCloudflareDohAndRetry = {
                        showRecoverySheet = false
                        pendingSiteIssue = null
                        viewModel.enableDohAndRetry(DohProvider.CLOUDFLARE, issue.url)
                    },
                    onConnectBuiltInVpn = {
                        showRecoverySheet = false
                        onRequestStartBuiltInVpn()
                    },
                    onClearSiteDataPrivate = {
                        showRecoverySheet = false
                        pendingSiteIssue = null
                        viewModel.clearSiteDataAndRetry(issue.url, openInPrivate = true)
                    },
                    onOpenNetworkSettingsSheet = {
                        showRecoverySheet = false
                        showSettingsSheet = true
                    },
                    onEnableOrbotAndLaunch = {
                        viewModel.setProxyMode(ProxyMode.ORBOT)
                        showRecoverySheet = false
                        viewModel.launchOrbotApp()
                    },
                    onLaunchWarp = {
                        showRecoverySheet = false
                        viewModel.launchWarpApp()
                    },
                    onOpenVpnSettings = {
                        showRecoverySheet = false
                        viewModel.openAndroidVpnSettings()
                    }
                )
            }
        }
    }

    popupDialogWebView?.let { dialogWv ->
        PopupWebViewDialog(
            webView = dialogWv,
            onClose = {
                popupDialogWebView = null
            }
        )
    }

    externalIntentPending?.let { intentUrl ->
        AlertDialog(
            onDismissRequest = { externalIntentPending = null },
            title = { Text("Open external app?") },
            text = { Text(intentUrl, maxLines = 3) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.launchExternalUri(intentUrl)
                    externalIntentPending = null
                }) { Text("Open") }
            },
            dismissButton = {
                TextButton(onClick = { externalIntentPending = null }) { Text("Block") }
            }
        )
    }

    playerRequest?.let { req ->
        Media3PlayerDialog(
            request = req,
            isInPipMode = isInPipMode,
            pipDismissSignal = pipDismissSignal,
            onVideoSizeChanged = { w, h ->
                pipAspectW = w
                pipAspectH = h
            },
            onEnterPip = { w, h -> onRequestPip(w, h) },
            onDismiss = { playerRequest = null }
        )
    }

    fullscreenVideo?.let { fs ->
        FullscreenWebVideoOverlay(
            state = fs,
            isInPipMode = isInPipMode,
            onEnterPip = { w, h -> onRequestPip(w, h) },
            onExit = viewModel::exitFullscreenVideo
        )
    }
}

internal fun nextManualFullscreenOrientation(isCurrentlyLandscape: Boolean): Int =
    if (isCurrentlyLandscape) {
        ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
    } else {
        ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
    }

@Composable
private fun FullscreenWebVideoOverlay(
    state: FullscreenVideoState,
    isInPipMode: Boolean,
    onEnterPip: (width: Int, height: Int) -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val localView = LocalView.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var requestedFullscreenOrientation by remember(state.customView) {
        mutableStateOf(ActivityInfo.SCREEN_ORIENTATION_USER)
    }

    DisposableEffect(state.customView) {
        val activity = context as? Activity
        val window = activity?.window
        val controller = if (window != null) {
            WindowCompat.getInsetsController(window, localView)
        } else null

        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        controller?.apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            (state.customView.parent as? ViewGroup)?.removeView(state.customView)
        }
    }

    DisposableEffect(state.customView, requestedFullscreenOrientation) {
        val activity = context as? Activity
        activity?.requestedOrientation = requestedFullscreenOrientation
        onDispose { }
    }

    BackHandler { onExit() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { container ->
                val custom = state.customView
                if (container.getChildAt(0) !== custom) {
                    container.removeAllViews()
                    (custom.parent as? ViewGroup)?.removeView(custom)
                    container.addView(
                        custom,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                }
            }
        )

        if (!isInPipMode) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .displayCutoutPadding()
                    .statusBarsPadding()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IconButton(
                    onClick = {
                        if (isLandscape) onEnterPip(16, 9) else onEnterPip(9, 16)
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Icon(
                        imageVector = Icons.Default.PictureInPictureAlt,
                        contentDescription = "Picture-in-Picture",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = {
                        requestedFullscreenOrientation = nextManualFullscreenOrientation(isLandscape)
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Icon(
                        imageVector = Icons.Default.ScreenRotation,
                        contentDescription = "Rotate fullscreen video",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WebViewHostContainer(
    tabId: String,
    getOrCreateWebView: (String) -> WebView,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            FrameLayout(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        update = { container ->
            val target = getOrCreateWebView(tabId)
            val currentChild = container.getChildAt(0)
            if (currentChild !== target) {
                container.removeAllViews()
                (target.parent as? ViewGroup)?.removeView(target)
                container.addView(
                    target,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }
        }
    )
}

@Composable
private fun OmniboxRow(
    tab: BrowserTab?,
    searchEngineLabel: String,
    focusRequester: FocusRequester,
    onFocusChange: (Boolean) -> Unit,
    detectedVideoCount: Int,
    adBlockActive: Boolean,
    vpnConnected: Boolean,
    onSubmitUrl: (String) -> Unit,
    onReloadOrStop: () -> Unit,
    onOpenAdBlock: () -> Unit,
    onOpenVideos: () -> Unit,
    onTapVpnBadge: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val rawUrl = tab?.url.orEmpty()
    val displayUrl = if (rawUrl == HOME_SCREEN_URL) "" else rawUrl
    var addressValue by remember(tab?.id, displayUrl) {
        mutableStateOf(TextFieldValue(displayUrl))
    }
    var isFocused by remember { mutableStateOf(false) }
    val isHttps = displayUrl.startsWith("https://", ignoreCase = true)

    Surface(color = MybrowPalette.DeepAbyss, tonalElevation = 0.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenAdBlock, modifier = Modifier.size(38.dp)) {
                BadgedBox(
                    badge = {
                        val blocked = tab?.blockedAdsCount ?: 0
                        if (blocked > 0) {
                            Badge(
                                containerColor = MybrowPalette.NeonTentacle,
                                contentColor = MybrowPalette.DeepAbyss
                            ) { Text(if (blocked > 99) "99+" else "$blocked") }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = "AdBlock Shield",
                        tint = if (adBlockActive) MybrowPalette.ElectricCyan else MybrowPalette.PelagicSlate
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { focusRequester.requestFocus() }
                    .background(MybrowPalette.MidnightTrench)
                    .border(
                        width = if (isFocused) 1.5.dp else 1.dp,
                        color = if (isFocused) MybrowPalette.ElectricCyan else MybrowPalette.FrameBorder,
                        shape = RoundedCornerShape(24.dp)
                    )
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = when {
                            tab?.isIncognito == true -> Icons.Default.VisibilityOff
                            isFocused -> Icons.Default.Search
                            isHttps -> Icons.Default.Lock
                            else -> Icons.Default.Search
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = when {
                            tab?.isIncognito == true -> MybrowPalette.NeonTentacle
                            isFocused || isHttps -> MybrowPalette.ElectricCyan
                            else -> MybrowPalette.PelagicSlate
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (addressValue.text.isEmpty()) {
                            Text(
                                text = "Search $searchEngineLabel or type URL",
                                style = TextStyle(
                                    color = MybrowPalette.PelagicSlate,
                                    fontSize = 14.sp
                                ),
                                maxLines = 1
                            )
                        }
                        BasicTextField(
                            value = addressValue,
                            onValueChange = { addressValue = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = MybrowPalette.SeafoamMist,
                                fontSize = 14.sp
                            ),
                            cursorBrush = SolidColor(MybrowPalette.ElectricCyan),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = {
                                val submitted = addressValue.text.trim()
                                if (submitted.isNotEmpty()) {
                                    onSubmitUrl(submitted)
                                }
                                focusManager.clearFocus()
                            }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onFocusChanged { state ->
                                    val gainedFocus = state.isFocused && !isFocused
                                    val lostFocus = !state.isFocused && isFocused
                                    isFocused = state.isFocused
                                    onFocusChange(state.isFocused)
                                    if (gainedFocus) {
                                        // Clear URL immediately on tap so user can type cleanly
                                        addressValue = TextFieldValue("")
                                    } else if (lostFocus) {
                                        // Restore current URL if focus dismissed without submitting
                                        addressValue = TextFieldValue(displayUrl)
                                    }
                                }
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    if (isFocused && addressValue.text.isNotEmpty()) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Clear",
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { addressValue = TextFieldValue("") },
                            tint = MybrowPalette.PelagicSlate
                        )
                    } else if (isFocused && displayUrl.isNotEmpty()) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Edit current URL",
                            modifier = Modifier
                                .size(18.dp)
                                .clickable {
                                    addressValue = TextFieldValue(displayUrl, selection = TextRange(displayUrl.length))
                                },
                            tint = MybrowPalette.ElectricCyan
                        )
                    } else if (displayUrl.isNotEmpty()) {
                        Icon(
                            if (tab?.isLoading == true) Icons.Default.Close else Icons.Default.Refresh,
                            contentDescription = if (tab?.isLoading == true) "Stop" else "Reload",
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { onReloadOrStop() },
                            tint = MybrowPalette.PelagicSlate
                        )
                    }
                }
            }

            if (vpnConnected) {
                Spacer(Modifier.width(4.dp))
                Surface(
                    color = MybrowPalette.MidnightTrench,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .border(1.dp, MybrowPalette.NeonTentacle, RoundedCornerShape(12.dp))
                        .clickable { onTapVpnBadge() }
                ) {
                    Text(
                        text = "VPN",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MybrowPalette.NeonTentacle,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }
            }

            IconButton(onClick = onOpenVideos, modifier = Modifier.size(38.dp)) {
                BadgedBox(
                    badge = {
                        if (detectedVideoCount > 0) {
                            Badge(
                                containerColor = MybrowPalette.NeonTentacle,
                                contentColor = MybrowPalette.DeepAbyss
                            ) { Text("$detectedVideoCount") }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.VideoLibrary,
                        contentDescription = "Detected Videos",
                        tint = if (detectedVideoCount > 0) MybrowPalette.ElectricCyan else MybrowPalette.PelagicSlate
                    )
                }
            }
        }
    }
}

@Composable
private fun TabStripRow(
    tabs: List<BrowserTab>,
    activeTabId: String?,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MybrowPalette.DeepAbyss)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val isActive = tab.id == activeTabId
                Column(
                    modifier = Modifier
                        .widthIn(min = 96.dp, max = 165.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isActive) MybrowPalette.MidnightTrench else MybrowPalette.DeepAbyss)
                        .border(
                            width = 1.dp,
                            color = if (isActive) MybrowPalette.ElectricCyan.copy(alpha = 0.6f) else MybrowPalette.FrameBorder,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectTab(tab.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (tab.isIncognito) {
                            Icon(
                                imageVector = Icons.Default.VisibilityOff,
                                contentDescription = null,
                                tint = MybrowPalette.NeonTentacle,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = tab.title.ifBlank { "New Tab" },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isActive) MybrowPalette.SeafoamMist else MybrowPalette.PelagicSlate,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (tabs.size > 1) {
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close tab",
                                tint = MybrowPalette.PelagicSlate,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { onCloseTab(tab.id) }
                            )
                        }
                    }
                    if (isActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(MybrowPalette.ElectricCyan)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onNewTab, modifier = Modifier.size(28.dp)) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "New Tab",
                tint = MybrowPalette.ElectricCyan,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun BookmarksBarRow(
    bookmarks: List<BookmarkEntity>,
    onOpenUrl: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MybrowPalette.MidnightTrench)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        bookmarks.take(10).forEach { bm ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(MybrowPalette.DeepAbyss.copy(alpha = 0.65f))
                    .border(1.dp, MybrowPalette.FrameBorder, RoundedCornerShape(12.dp))
                    .clickable { onOpenUrl(bm.url) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Bookmark,
                    contentDescription = null,
                    tint = MybrowPalette.NeonTentacle,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = bm.title.ifBlank { bm.url },
                    style = MaterialTheme.typography.labelSmall,
                    color = MybrowPalette.SeafoamMist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 120.dp)
                )
            }
        }
    }
}

@Composable
private fun BottomNavRow(
    tab: BrowserTab?,
    tabCount: Int,
    activeDownloadCount: Int,
    isBookmarked: Boolean,
    vpnConnected: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenTabs: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenHistory: () -> Unit,
    onToggleDesktop: () -> Unit,
    onFindInPage: () -> Unit,
    onEnterPip: (() -> Unit)?,
    onNewPrivateTab: () -> Unit,
    onToggleVpn: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, enabled = tab?.canGoBack == true, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = if (tab?.canGoBack == true) MybrowPalette.SeafoamMist else MybrowPalette.PelagicSlate.copy(alpha = 0.45f)
            )
        }
        IconButton(onClick = onForward, enabled = tab?.canGoForward == true, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "Forward",
                tint = if (tab?.canGoForward == true) MybrowPalette.SeafoamMist else MybrowPalette.PelagicSlate.copy(alpha = 0.45f)
            )
        }
        IconButton(onClick = onHome, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.Home, contentDescription = "Home", tint = MybrowPalette.SeafoamMist)
        }
        IconButton(onClick = onOpenDownloads, modifier = Modifier.size(40.dp)) {
            BadgedBox(
                badge = {
                    if (activeDownloadCount > 0) {
                        Badge(
                            containerColor = MybrowPalette.NeonTentacle,
                            contentColor = MybrowPalette.DeepAbyss
                        ) { Text("$activeDownloadCount") }
                    }
                }
            ) {
                Icon(Icons.Default.Download, contentDescription = "Downloads Manager", tint = MybrowPalette.SeafoamMist)
            }
        }
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MybrowPalette.MidnightTrench)
                .border(1.6.dp, MybrowPalette.ElectricCyan, RoundedCornerShape(6.dp))
                .clickable { onOpenTabs() },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (tabCount > 99) "99+" else "$tabCount",
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                color = MybrowPalette.SeafoamMist
            )
        }

        Box {
            IconButton(onClick = { showMenu = true }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = MybrowPalette.SeafoamMist)
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(
                    text = { Text(if (isBookmarked) "Remove Bookmark" else "Add Bookmark") },
                    leadingIcon = { Icon(if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, null) },
                    onClick = { showMenu = false; onToggleBookmark() }
                )
                DropdownMenuItem(
                    text = { Text("Bookmarks") },
                    leadingIcon = { Icon(Icons.Default.Bookmark, null) },
                    onClick = { showMenu = false; onOpenBookmarks() }
                )
                DropdownMenuItem(
                    text = { Text("History") },
                    leadingIcon = { Icon(Icons.Default.History, null) },
                    onClick = { showMenu = false; onOpenHistory() }
                )
                DropdownMenuItem(
                    text = { Text(if (tab?.isDesktopMode == true) "Mobile Site" else "Desktop Site") },
                    leadingIcon = { Icon(Icons.Default.Computer, null) },
                    onClick = { showMenu = false; onToggleDesktop() }
                )
                DropdownMenuItem(
                    text = { Text("Find in Page") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    onClick = { showMenu = false; onFindInPage() }
                )
                if (onEnterPip != null) {
                    DropdownMenuItem(
                        text = { Text("Picture-in-Picture") },
                        leadingIcon = { Icon(Icons.Default.PictureInPictureAlt, null) },
                        onClick = { showMenu = false; onEnterPip() }
                    )
                }
                DropdownMenuItem(
                    text = { Text("New Private Tab") },
                    leadingIcon = { Icon(Icons.Default.VisibilityOff, null) },
                    onClick = { showMenu = false; onNewPrivateTab() }
                )
                DropdownMenuItem(
                    text = { Text(if (vpnConnected) "VPN: Connected (Tap to Off)" else "Built-in VPN") },
                    leadingIcon = {
                        Icon(
                            Icons.Default.VpnLock,
                            null,
                            tint = if (vpnConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = { showMenu = false; onToggleVpn() }
                )
                DropdownMenuItem(
                    text = { Text("Settings") },
                    leadingIcon = { Icon(Icons.Default.Settings, null) },
                    onClick = { showMenu = false; onOpenSettings() }
                )
            }
        }
    }
}

@Composable
private fun FindInPageBar(
    onQueryChange: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    Surface(tonalElevation = 2.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; onQueryChange(it) },
                placeholder = { Text("Find in page") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onPrev) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous") }
            IconButton(onClick = onNext) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next") }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close find") }
        }
    }
}

@Composable
private fun PopupWebViewDialog(
    webView: WebView,
    onClose: () -> Unit
) {
    DisposableEffect(webView) {
        onDispose {
            runCatching {
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler {
            if (webView.canGoBack()) {
                webView.goBack()
            } else {
                onClose()
            }
        }
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = webView.title?.takeIf { it.isNotBlank() } ?: "Popup Window",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = "Close popup")
                    }
                }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = {
                        (webView.parent as? ViewGroup)?.removeView(webView)
                        webView
                    }
                )
            }
        }
    }
}
