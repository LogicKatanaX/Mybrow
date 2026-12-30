package com.mybrow.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mybrow.app.data.BrowserPreferences
import com.mybrow.app.data.DownloadCategory
import com.mybrow.app.data.DownloadEntity
import com.mybrow.app.data.DownloadStatus
import com.mybrow.app.ui.theme.MybrowPalette
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    activeDownloads: List<DownloadEntity>,
    completedDownloads: List<DownloadEntity>,
    preferences: BrowserPreferences,
    onBack: () -> Unit,
    onPlayVideo: (PlayerRequest) -> Unit,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onRefreshUrl: (Long, String) -> Unit,
    onRename: (Long, String) -> Unit,
    onCancelActive: (DownloadEntity) -> Unit,
    onDeleteCompleted: (List<DownloadEntity>) -> Unit,
    onEnqueueManualUrl: (String, String?) -> Unit,
    onSetThreads: (Int) -> Unit,
    onSetMaxConcurrent: (Int) -> Unit,
    onSetWifiOnly: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedCategory by remember { mutableStateOf<DownloadCategory?>(null) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var refreshTarget by remember { mutableStateOf<DownloadEntity?>(null) }
    var renameTarget by remember { mutableStateOf<DownloadEntity?>(null) }

    val filteredCompleted = remember(completedDownloads, selectedCategory) {
        if (selectedCategory == null) completedDownloads
        else completedDownloads.filter { it.category == selectedCategory }
    }

    Scaffold(
        containerColor = MybrowPalette.DeepAbyss,
        contentColor = MybrowPalette.SeafoamMist,
        topBar = {
            TopAppBar(
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = MybrowPalette.DeepAbyss,
                    titleContentColor = MybrowPalette.SeafoamMist,
                    navigationIconContentColor = MybrowPalette.SeafoamMist,
                    actionIconContentColor = MybrowPalette.ElectricCyan
                ),
                title = {
                    if (selectedIds.isNotEmpty()) {
                        Text("${selectedIds.size} selected")
                    } else {
                        Text("Downloads")
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (selectedIds.isNotEmpty()) selectedIds = emptySet() else onBack()
                    }) {
                        Icon(
                            if (selectedIds.isNotEmpty()) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    if (selectedIds.isNotEmpty()) {
                        IconButton(onClick = {
                            val toDelete = completedDownloads.filter { it.id in selectedIds }
                            onDeleteCompleted(toDelete)
                            selectedIds = emptySet()
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete selected")
                        }
                    } else {
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(Icons.Default.Tune, contentDescription = "Download settings")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MybrowPalette.ElectricCyan,
                contentColor = MybrowPalette.DeepAbyss
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add download URL")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MybrowPalette.DeepAbyss,
                contentColor = MybrowPalette.SeafoamMist
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = {
                        selectedTab = 0
                        selectedIds = emptySet()
                    },
                    text = { Text("Active (${activeDownloads.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Completed (${completedDownloads.size})") }
                )
            }

            if (selectedTab == 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All") }
                    )
                    DownloadCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                            label = { Text(cat.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
            }

            if (selectedTab == 0) {
                if (activeDownloads.isEmpty()) {
                    EmptyDownloadsState("No active downloads.\nUse the browser or tap + to add a direct/HLS link.")
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(activeDownloads, key = { it.id }) { item ->
                            ActiveDownloadCard(
                                item = item,
                                onPause = { onPause(item.id) },
                                onResume = { onResume(item.id) },
                                onRetry = { onRetry(item.id) },
                                onRefreshLink = { refreshTarget = item },
                                onCancel = { onCancelActive(item) }
                            )
                        }
                    }
                }
            } else {
                if (filteredCompleted.isEmpty()) {
                    EmptyDownloadsState("No completed files in this category yet.\nSaved files appear in Downloads/Mybrow.")
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredCompleted, key = { it.id }) { item ->
                            CompletedDownloadCard(
                                item = item,
                                isSelected = item.id in selectedIds,
                                onToggleSelect = {
                                    selectedIds = if (item.id in selectedIds) {
                                        selectedIds - item.id
                                    } else {
                                        selectedIds + item.id
                                    }
                                },
                                onOpenOrPlay = {
                                    val uriStr = item.contentUri
                                    if (uriStr == null) {
                                        Toast.makeText(context, "File URI unavailable", Toast.LENGTH_SHORT).show()
                                    } else if (item.category == DownloadCategory.VIDEO) {
                                        onPlayVideo(PlayerRequest(item.fileName, uriStr))
                                    } else {
                                        openExternalFile(context, uriStr, item.mimeType)
                                    }
                                },
                                onOpenExternal = {
                                    item.contentUri?.let { openExternalFile(context, it, item.mimeType) }
                                },
                                onShare = {
                                    item.contentUri?.let { shareFile(context, it, item.mimeType) }
                                },
                                onRename = { renameTarget = item },
                                onCopyUrl = {
                                    copyToClipboard(context, item.url)
                                    Toast.makeText(context, "Source URL copied", Toast.LENGTH_SHORT).show()
                                },
                                onDelete = { onDeleteCompleted(listOf(item)) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddUrlDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { url, name ->
                onEnqueueManualUrl(url, name)
                showAddDialog = false
                selectedTab = 0
            }
        )
    }

    refreshTarget?.let { target ->
        RefreshUrlDialog(
            fileName = target.fileName,
            initialUrl = target.url,
            onDismiss = { refreshTarget = null },
            onConfirm = { newUrl ->
                onRefreshUrl(target.id, newUrl)
                refreshTarget = null
            }
        )
    }

    renameTarget?.let { target ->
        RenameDialog(
            initialName = target.fileName,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                onRename(target.id, newName)
                renameTarget = null
            }
        )
    }

    if (showSettingsDialog) {
        DownloadSettingsDialog(
            preferences = preferences,
            onDismiss = { showSettingsDialog = false },
            onSetThreads = onSetThreads,
            onSetMaxConcurrent = onSetMaxConcurrent,
            onSetWifiOnly = onSetWifiOnly
        )
    }
}

@Composable
private fun ActiveDownloadCard(
    item: DownloadEntity,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onRefreshLink: () -> Unit,
    onCancel: () -> Unit
) {
    val progress = if (item.totalBytes > 0L) {
        (item.downloadedBytes.toFloat() / item.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MybrowPalette.MidnightTrench)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                item.qualityLabel?.let { label ->
                    Spacer(Modifier.width(8.dp))
                    AssistChip(onClick = {}, label = { Text(label, style = MaterialTheme.typography.labelSmall) })
                }
            }

            Spacer(Modifier.height(6.dp))
            if (item.totalBytes > 0L) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            } else if (item.status == DownloadStatus.DOWNLOADING || item.status == DownloadStatus.MERGING) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val sizeText = if (item.totalBytes > 0L) {
                    "${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)}"
                } else {
                    formatBytes(item.downloadedBytes)
                }
                Text(sizeText, style = MaterialTheme.typography.bodySmall)

                val statusText = when (item.status) {
                    DownloadStatus.DOWNLOADING -> {
                        val speed = "${formatBytes(item.speedBytesPerSec)}/s"
                        val eta = if (item.etaSeconds > 0) " · ${formatEta(item.etaSeconds)}" else ""
                        "$speed$eta"
                    }
                    DownloadStatus.MERGING -> "Remuxing MP4…"
                    DownloadStatus.PAUSED -> "Paused"
                    DownloadStatus.QUEUED -> "Queued"
                    DownloadStatus.FAILED -> "Failed: ${item.errorMessage ?: "Error"}"
                    else -> item.status.name
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                when (item.status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                        IconButton(onClick = onPause) {
                            Icon(Icons.Default.Pause, contentDescription = "Pause")
                        }
                    }
                    DownloadStatus.PAUSED -> {
                        IconButton(onClick = onResume) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Resume")
                        }
                    }
                    DownloadStatus.FAILED -> {
                        IconButton(onClick = onRetry) {
                            Icon(Icons.Default.Refresh, contentDescription = "Retry")
                        }
                        IconButton(onClick = onRefreshLink) {
                            Icon(Icons.Default.Link, contentDescription = "Refresh expired link")
                        }
                    }
                    else -> {}
                }
                IconButton(onClick = onCancel) {
                    Icon(Icons.Default.Delete, contentDescription = "Cancel and delete")
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompletedDownloadCard(
    item: DownloadEntity,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onOpenOrPlay: () -> Unit,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onCopyUrl: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { if (isSelected) onToggleSelect() else onOpenOrPlay() },
                onLongClick = onToggleSelect
            ),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                Color(0xFF1A2F78)
            } else {
                MybrowPalette.MidnightTrench
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${formatBytes(item.downloadedBytes)} · ${item.category.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onOpenOrPlay) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Open or play")
                }
                IconButton(onClick = onOpenExternal) {
                    Icon(Icons.Default.OpenInNew, contentDescription = "Open with Gallery / VLC")
                }
                IconButton(onClick = onShare) {
                    Icon(Icons.Default.Share, contentDescription = "Share")
                }
                IconButton(onClick = onRename) {
                    Icon(Icons.Default.Edit, contentDescription = "Rename")
                }
                IconButton(onClick = onCopyUrl) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy link")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete")
                }
            }
        }
    }
}

@Composable
private fun EmptyDownloadsState(message: String) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AddUrlDialog(onDismiss: () -> Unit, onConfirm: (String, String?) -> Unit) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New IDM / Video Download") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Direct or .m3u8 URL") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("File name (optional)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = url.trim().startsWith("http"),
                onClick = { onConfirm(url.trim(), name.trim().ifBlank { null }) }
            ) { Text("Download") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun RefreshUrlDialog(
    fileName: String,
    initialUrl: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var url by remember { mutableStateOf(initialUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Refresh Expired Link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Paste a fresh URL for $fileName to resume remaining chunks:", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = url, onValueChange = { url = it }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = url.startsWith("http"), onClick = { onConfirm(url.trim()) }) {
                Text("Resume")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun RenameDialog(initialName: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Item") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name.trim()) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun DownloadSettingsDialog(
    preferences: BrowserPreferences,
    onDismiss: () -> Unit,
    onSetThreads: (Int) -> Unit,
    onSetMaxConcurrent: (Int) -> Unit,
    onSetWifiOnly: (Boolean) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("IDM Download Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Threads per download: ${preferences.threadsPerDownload}")
                Slider(
                    value = preferences.threadsPerDownload.toFloat(),
                    onValueChange = { onSetThreads(it.toInt()) },
                    valueRange = 1f..8f,
                    steps = 6
                )
                Text("Max simultaneous downloads: ${preferences.maxConcurrentDownloads}")
                Slider(
                    value = preferences.maxConcurrentDownloads.toFloat(),
                    onValueChange = { onSetMaxConcurrent(it.toInt()) },
                    valueRange = 1f..3f,
                    steps = 1
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Wi-Fi only")
                    Switch(checked = preferences.wifiOnlyDownloads, onCheckedChange = onSetWifiOnly)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

fun formatBytes(bytes: Long): String {
    if (bytes < 0L) return "Unknown"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

private fun formatEta(seconds: Long): String {
    if (seconds < 60L) return "${seconds}s"
    val mins = seconds / 60L
    val secs = seconds % 60L
    return "${mins}m ${secs}s"
}

private fun openExternalFile(context: Context, uriStr: String, mimeType: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uriStr), mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open with"))
    }.onFailure {
        Toast.makeText(context, "No app found to open this file", Toast.LENGTH_SHORT).show()
    }
}

private fun shareFile(context: Context, uriStr: String, mimeType: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share file"))
    }
}

fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("URL", text))
}
