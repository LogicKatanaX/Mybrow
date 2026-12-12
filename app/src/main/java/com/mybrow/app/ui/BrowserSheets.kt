package com.mybrow.app.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mybrow.app.browser.BrowserEvent
import com.mybrow.app.browser.BrowserTab
import com.mybrow.app.data.BookmarkEntity
import com.mybrow.app.data.BrowserPreferences
import com.mybrow.app.data.DohProvider
import com.mybrow.app.data.HistoryEntity
import com.mybrow.app.data.ProxyMode
import com.mybrow.app.data.SearchEngine
import com.mybrow.app.data.SiteRuleEntity
import com.mybrow.app.network.ConnectionDiagnostic
import com.mybrow.app.network.DiagnosticStageStatus
import com.mybrow.app.network.NetworkManager
import com.mybrow.app.network.VpnStatus
import com.mybrow.app.network.WgConfigSummary
import com.mybrow.app.sniffer.DetectedVideo
import com.mybrow.app.sniffer.VideoVariant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdBlockControlSheet(
    currentHost: String?,
    tab: BrowserTab?,
    preferences: BrowserPreferences,
    siteRule: SiteRuleEntity?,
    loadedRuleCount: Int,
    isUpdatingFilters: Boolean,
    lastBlockedPopupUrl: String? = null,
    onAllowLastPopup: (String) -> Unit = {},
    onDismiss: () -> Unit,
    onToggleSiteAdBlock: (String) -> Unit,
    onToggleSitePopupGuard: (String) -> Unit,
    onSetGlobalAdBlock: (Boolean) -> Unit,
    onSetGlobalAntiAdblock: (Boolean) -> Unit,
    onSetGlobalPopupGuard: (Boolean) -> Unit,
    onUpdateFilterLists: () -> Unit
) {
    val siteEnabled = siteRule?.adBlockEnabled ?: true
    val sitePopupEnabled = siteRule?.popupGuardEnabled ?: true

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Shield & Anti-Adblock", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "$loadedRuleCount rules loaded",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!currentHost.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (siteEnabled && preferences.globalAdBlockEnabled) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(currentHost, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (siteEnabled) "AdBlock active on this site" else "Paused on this site",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(
                            onClick = { onToggleSiteAdBlock(currentHost) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (siteEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            )
                        ) {
                            Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (siteEnabled) "ON" else "OFF")
                        }
                    }
                }
            }

            // Tab telemetry counters
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StatPill("Ads Blocked", "${tab?.blockedAdsCount ?: 0}")
                StatPill("Popups Blocked", "${tab?.blockedPopupsCount ?: 0}")
                StatPill("Walls Bypassed", "${tab?.antiAdblockTriggeredCount ?: 0}")
            }

            HorizontalDivider()

            SwitchRow(
                title = "Heavy AdBlocker (Global)",
                subtitle = "uBlock-style network & cosmetic filtering",
                checked = preferences.globalAdBlockEnabled,
                onCheckedChange = onSetGlobalAdBlock
            )
            SwitchRow(
                title = "Anti-Adblock Bypass",
                subtitle = "Surrogate scripts & overlay cleaner (no stoppage)",
                checked = preferences.globalAntiAdblockEnabled,
                onCheckedChange = onSetGlobalAntiAdblock
            )
            SwitchRow(
                title = "Popup & Redirect Guard (Global)",
                subtitle = "Block auto-popups while keeping OAuth & tabs",
                checked = preferences.globalPopupGuardEnabled,
                onCheckedChange = onSetGlobalPopupGuard
            )
            if (!currentHost.isNullOrBlank()) {
                SwitchRow(
                    title = "Popup Guard on $currentHost",
                    subtitle = "Toggle per-site popup filtering",
                    checked = sitePopupEnabled,
                    onCheckedChange = { onToggleSitePopupGuard(currentHost) }
                )
            }

            OutlinedButton(
                onClick = onUpdateFilterLists,
                enabled = !isUpdatingFilters,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isUpdatingFilters) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Updating EasyList & Annoyances…")
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Update Filter Lists (EasyList / uBO)")
                }
            }

            if (!lastBlockedPopupUrl.isNullOrBlank()) {
                TextButton(
                    onClick = { onAllowLastPopup(lastBlockedPopupUrl) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Open last blocked popup (${lastBlockedPopupUrl.take(40)}…)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetectedVideosSheet(
    videos: List<DetectedVideo>,
    onDismiss: () -> Unit,
    onRescan: () -> Unit,
    onOpenDownloads: () -> Unit,
    onDownload: (DetectedVideo, VideoVariant?) -> Unit,
    onPlay: (DetectedVideo, VideoVariant?) -> Unit
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Downloadable Videos (${videos.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onRescan) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Deep Scan")
                }
                TextButton(onClick = onOpenDownloads) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Manager")
                }
            }

            if (videos.isEmpty()) {
                Text(
                    "No streams detected yet. Start playing the video on the page, then tap Deep Scan.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(videos, key = { it.id }) { video ->
                        val isDrm = video.qualityLabel.contains("DRM", ignoreCase = true)
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    video.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    buildString {
                                        append(video.qualityLabel)
                                        if (video.sizeBytes > 0L) append(" · ${formatBytes(video.sizeBytes)}")
                                        append(" · ${video.type.name}")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (video.variants.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        video.variants.forEach { variant ->
                                            AssistChip(
                                                onClick = {
                                                    onDownload(video, variant)
                                                    Toast.makeText(context, "Queued ${variant.qualityLabel}", Toast.LENGTH_SHORT).show()
                                                },
                                                label = { Text("DL ${variant.qualityLabel}") },
                                                leadingIcon = {
                                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                                                }
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    IconButton(onClick = {
                                        copyToClipboard(context, video.url)
                                        Toast.makeText(context, "Video URL copied", Toast.LENGTH_SHORT).show()
                                    }) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy URL")
                                    }
                                    if (!isDrm) {
                                        IconButton(onClick = { onPlay(video, video.variants.firstOrNull()) }) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = "Play in Media3")
                                        }
                                        Button(
                                            onClick = {
                                                onDownload(video, video.variants.firstOrNull())
                                                Toast.makeText(context, "Download started", Toast.LENGTH_SHORT).show()
                                            }
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Download")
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabsSwitcherSheet(
    tabs: List<BrowserTab>,
    activeTabId: String?,
    onDismiss: () -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: (incognito: Boolean) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Tabs (${tabs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onNewTab(true); onDismiss() }) {
                        Icon(Icons.Default.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Private")
                    }
                    Button(onClick = { onNewTab(false); onDismiss() }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New Tab")
                    }
                }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tabs, key = { it.id }) { tab ->
                    val isActive = tab.id == activeTabId
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectTab(tab.id); onDismiss() },
                        colors = CardDefaults.cardColors(
                            containerColor = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (tab.isIncognito) {
                                Icon(Icons.Default.VisibilityOff, contentDescription = "Private", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tab.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(tab.url, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { onCloseTab(tab.id) }) {
                                Icon(Icons.Default.Close, contentDescription = "Close tab")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksSheet(
    bookmarks: List<BookmarkEntity>,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onRemoveBookmark: (BookmarkEntity) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Bookmarks (${bookmarks.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            if (bookmarks.isEmpty()) {
                Text("No bookmarks yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(bookmarks, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenUrl(item.url); onDismiss() }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                Text(item.url, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { onRemoveBookmark(item) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete bookmark")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistorySheet(
    history: List<HistoryEntity>,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onClearAll: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("History", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (history.isNotEmpty()) {
                    TextButton(onClick = onClearAll) { Text("Clear All") }
                }
            }
            if (history.isEmpty()) {
                Text("No browsing history.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(history, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenUrl(item.url); onDismiss() }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                Text(item.url, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { onDeleteItem(item.id) }) {
                                Icon(Icons.Default.Close, contentDescription = "Remove")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserSettingsSheet(
    preferences: BrowserPreferences,
    lastDohError: String?,
    vpnStatus: VpnStatus,
    vpnHasConfig: Boolean,
    vpnSummary: WgConfigSummary?,
    vpnLastError: String?,
    isOrbotInstalled: Boolean,
    isWarpInstalled: Boolean,
    onDismiss: () -> Unit,
    onSetSearchEngine: (SearchEngine) -> Unit,
    onSetNativeHomeScreen: (Boolean) -> Unit,
    onSetBottomBar: (Boolean) -> Unit,
    onSetForceDark: (Boolean) -> Unit,
    onSetDohProvider: (DohProvider) -> Unit,
    onSetStrictDoh: (Boolean) -> Unit,
    onSetProxyMode: (ProxyMode) -> Unit,
    onSetCustomProxy: (scheme: String, host: String, port: Int) -> Unit,
    onTestProxy: (host: String, port: Int, onResult: (Result<Long>) -> Unit) -> Unit,
    onSaveVpnConfig: (String) -> Result<WgConfigSummary>,
    onClearVpnConfig: () -> Unit,
    onConnectVpn: () -> Unit,
    onDisconnectVpn: () -> Unit,
    onLaunchOrbot: () -> Unit,
    onLaunchWarp: () -> Unit,
    onOpenVpnSettings: () -> Unit,
    onOpenNetworkSettings: () -> Unit
) {
    val context = LocalContext.current
    var proxyScheme by remember(preferences.customProxyScheme) { mutableStateOf(preferences.customProxyScheme) }
    var proxyHost by remember(preferences.customProxyHost) { mutableStateOf(preferences.customProxyHost) }
    var proxyPort by remember(preferences.customProxyPort) { mutableStateOf(preferences.customProxyPort.toString()) }
    var proxyTestMessage by remember { mutableStateOf<String?>(null) }
    var showPasteConfDialog by remember { mutableStateOf(false) }

    val confFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                Toast.makeText(context, "Could not read .conf file", Toast.LENGTH_SHORT).show()
            } else {
                onSaveVpnConfig(text).onSuccess {
                    Toast.makeText(context, "WireGuard config imported (${it.endpoint})", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "Invalid config: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Browser & Network Settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Search Engine", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchEngine.entries.forEach { engine ->
                    FilterChip(
                        selected = preferences.searchEngine == engine,
                        onClick = { onSetSearchEngine(engine) },
                        label = { Text(engine.label) }
                    )
                }
            }
            SwitchRow(
                title = "Google Start Screen",
                subtitle = "Instant built-in home page on startup & new tabs",
                checked = preferences.nativeHomeScreen,
                onCheckedChange = onSetNativeHomeScreen
            )
            SwitchRow(
                title = "Bottom Address Bar",
                subtitle = "One-handed navigation at bottom of screen",
                checked = preferences.bottomAddressBar,
                onCheckedChange = onSetBottomBar
            )
            SwitchRow(
                title = "Dark Web Pages",
                subtitle = "Algorithmic dark mode for websites",
                checked = preferences.forceDarkWeb,
                onCheckedChange = onSetForceDark
            )

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Encrypted DNS (DoH)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Fixes ISP DNS filtering (cannot bypass TLS SNI DPI resets without VPN/Orbot)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DohProvider.entries.forEach { provider ->
                    FilterChip(
                        selected = preferences.dohProvider == provider,
                        onClick = { onSetDohProvider(provider) },
                        label = { Text(provider.label) }
                    )
                }
            }
            if (preferences.dohProvider != DohProvider.SYSTEM) {
                SwitchRow(
                    title = "Strict DoH (No System DNS Fallback)",
                    subtitle = "Fail instead of falling back if ISP blocks DoH",
                    checked = preferences.strictDoh,
                    onCheckedChange = onSetStrictDoh
                )
            }
            if (!lastDohError.isNullOrBlank()) {
                Text(
                    text = "DoH warning: $lastDohError",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VpnLock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Proxy / Orbot (IP & SNI Reset)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Routes WebView & IDM downloads through Orbot or your proxy",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProxyMode.entries.forEach { mode ->
                    FilterChip(
                        selected = preferences.proxyMode == mode,
                        onClick = { proxyTestMessage = null; onSetProxyMode(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }

            if (preferences.proxyMode == ProxyMode.ORBOT) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        if (isOrbotInstalled) "Orbot (127.0.0.1:8118)" else "Install Orbot (Tor) to use this mode",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            onTestProxy("127.0.0.1", NetworkManager.ORBOT_HTTP_PORT) { res ->
                                proxyTestMessage = res.fold(
                                    onSuccess = { "Orbot proxy reachable (${it}ms)" },
                                    onFailure = { "Orbot not listening on 8118 (${it.message})" }
                                )
                            }
                        }) { Text("Test") }
                        if (isOrbotInstalled) {
                            OutlinedButton(onClick = onLaunchOrbot) { Text("Open") }
                        }
                    }
                }
            }

            if (preferences.proxyMode == ProxyMode.CUSTOM) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = proxyScheme == "http",
                        onClick = { proxyScheme = "http" },
                        label = { Text("HTTP") }
                    )
                    FilterChip(
                        selected = proxyScheme == "socks5",
                        onClick = { proxyScheme = "socks5" },
                        label = { Text("SOCKS5") }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = proxyHost,
                        onValueChange = { proxyHost = it },
                        label = { Text("Proxy Host / IP") },
                        singleLine = true,
                        modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = proxyPort,
                        onValueChange = { proxyPort = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Port") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = proxyHost.isNotBlank(),
                        onClick = {
                            val portInt = proxyPort.toIntOrNull()?.coerceIn(1, 65535) ?: 8080
                            onTestProxy(proxyHost, portInt) { res ->
                                proxyTestMessage = res.fold(
                                    onSuccess = { "Proxy reachable (${it}ms)" },
                                    onFailure = { "Proxy unreachable: ${it.message}" }
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Test Proxy") }
                    Button(
                        onClick = {
                            val portInt = proxyPort.toIntOrNull()?.coerceIn(1, 65535) ?: 8080
                            onSetCustomProxy(proxyScheme, proxyHost, portInt)
                            Toast.makeText(context, "Proxy updated ($proxyScheme://$proxyHost:$portInt)", Toast.LENGTH_SHORT).show()
                        },
                        enabled = proxyHost.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) { Text("Apply Proxy") }
                }
            }

            proxyTestMessage?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isWarpInstalled) {
                    OutlinedButton(onClick = onLaunchWarp, modifier = Modifier.weight(1f)) {
                        Text("Open 1.1.1.1 WARP")
                    }
                }
                OutlinedButton(onClick = onOpenVpnSettings, modifier = Modifier.weight(1f)) {
                    Text("VPN Settings")
                }
            }

            HorizontalDivider()

            // Built-in WireGuard VPN Section
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VpnLock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Built-in VPN (WireGuard)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        when (vpnStatus) {
                            VpnStatus.CONNECTED -> "Connected · ${vpnSummary?.endpoint ?: "Active"}"
                            VpnStatus.CONNECTING -> "Connecting…"
                            VpnStatus.ERROR -> vpnLastError ?: "Connection error"
                            VpnStatus.DISCONNECTED -> if (vpnHasConfig) "Ready · ${vpnSummary?.endpoint}" else "Import or paste a WireGuard .conf"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (vpnStatus == VpnStatus.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (vpnHasConfig) {
                    Switch(
                        checked = vpnStatus == VpnStatus.CONNECTED || vpnStatus == VpnStatus.CONNECTING,
                        onCheckedChange = { wantConnect ->
                            if (wantConnect) onConnectVpn() else onDisconnectVpn()
                        }
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { confFilePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f)
                ) { Text("Import .conf") }
                OutlinedButton(
                    onClick = { showPasteConfDialog = true },
                    modifier = Modifier.weight(1f)
                ) { Text("Paste .conf") }
                if (vpnHasConfig) {
                    IconButton(onClick = onClearVpnConfig) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove VPN config")
                    }
                }
            }

            OutlinedButton(
                onClick = onOpenNetworkSettings,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Android Network & Private DNS Settings")
            }
        }
    }

    if (showPasteConfDialog) {
        var confText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPasteConfDialog = false },
            title = { Text("Paste WireGuard .conf") },
            text = {
                OutlinedTextField(
                    value = confText,
                    onValueChange = { confText = it },
                    label = { Text("[Interface] ... [Peer] ...") },
                    minLines = 6,
                    maxLines = 10
                )
            },
            confirmButton = {
                TextButton(
                    enabled = confText.isNotBlank(),
                    onClick = {
                        onSaveVpnConfig(confText).onSuccess {
                            showPasteConfDialog = false
                            Toast.makeText(context, "WireGuard config saved", Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(context, "Invalid config: ${it.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showPasteConfDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteAccessRecoverySheet(
    issue: BrowserEvent.SiteAccessIssue,
    currentDoh: DohProvider,
    diagnostic: ConnectionDiagnostic?,
    isDiagnosing: Boolean,
    vpnHasConfig: Boolean,
    vpnStatus: VpnStatus,
    isOrbotInstalled: Boolean,
    isWarpInstalled: Boolean,
    onRunDiagnostic: (String) -> Unit,
    onDismiss: () -> Unit,
    onEnableCloudflareDohAndRetry: () -> Unit,
    onConnectBuiltInVpn: () -> Unit,
    onClearSiteDataPrivate: () -> Unit,
    onOpenNetworkSettingsSheet: () -> Unit,
    onEnableOrbotAndLaunch: () -> Unit,
    onLaunchWarp: () -> Unit,
    onOpenVpnSettings: () -> Unit
) {
    LaunchedEffect(issue.url) {
        onRunDiagnostic(issue.url)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (issue.isConnectionResetOrDns) "Connection Reset / Blocked" else "Access Denied (${issue.reason})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            // 3-Stage Live Diagnostic Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Connection Diagnostic", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (isDiagnosing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            TextButton(onClick = { onRunDiagnostic(issue.url) }) { Text("Retest") }
                        }
                    }
                    if (diagnostic != null) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            DiagStageBadge("DNS", diagnostic.dnsOk)
                            DiagStageBadge("TCP :${diagnostic.port}", diagnostic.tcpOk)
                            DiagStageBadge("TLS SNI", diagnostic.tlsOk)
                        }
                        Text(
                            text = diagnostic.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (diagnostic.status == DiagnosticStageStatus.OK) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    } else if (isDiagnosing) {
                        Text("Testing DNS -> TCP -> TLS SNI handshake…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (diagnostic?.status == DiagnosticStageStatus.SNI_TLS_RESET) {
                if (vpnHasConfig && vpnStatus != VpnStatus.CONNECTED) {
                    Button(onClick = onConnectBuiltInVpn, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.VpnLock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Connect Built-in VPN (Fix SNI Reset)")
                    }
                } else if (isWarpInstalled) {
                    Button(onClick = onLaunchWarp, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.VpnLock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open 1.1.1.1 WARP (Fix SNI Reset)")
                    }
                } else {
                    Button(onClick = onOpenNetworkSettingsSheet, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.VpnLock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Configure Built-in VPN / Proxy")
                    }
                }
            } else if (issue.isConnectionResetOrDns && currentDoh == DohProvider.SYSTEM) {
                Button(
                    onClick = onEnableCloudflareDohAndRetry,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Dns, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Enable Cloudflare DoH (1.1.1.1) & Retry")
                }
            }

            OutlinedButton(
                onClick = onClearSiteDataPrivate,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.VisibilityOff, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Clear Site Cookies & Open Private Tab")
            }

            if (isOrbotInstalled) {
                OutlinedButton(
                    onClick = onEnableOrbotAndLaunch,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.VpnLock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Route via Orbot / Tor & Open Orbot")
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenNetworkSettingsSheet,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Proxy / DoH")
                }
                OutlinedButton(
                    onClick = onOpenVpnSettings,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("VPN Settings")
                }
            }
        }
    }
}

@Composable
private fun DiagStageBadge(label: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(
            imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Error,
            contentDescription = null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = "$label ${if (ok) "OK" else "FAIL"}",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium
        )
    }
}
