package com.mybrow.app.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mybrow.app.data.BookmarkEntity
import com.mybrow.app.data.SearchEngine

private data class QuickShortcut(
    val title: String,
    val url: String,
    val letter: String,
    val badgeColor: Color
)

private val defaultQuickShortcuts = listOf(
    QuickShortcut("Google", "https://www.google.com", "G", Color(0xFF4285F4)),
    QuickShortcut("YouTube", "https://m.youtube.com", "Y", Color(0xFFFF0000)),
    QuickShortcut("Gmail", "https://mail.google.com", "M", Color(0xFFEA4335)),
    QuickShortcut("Wikipedia", "https://en.m.wikipedia.org", "W", Color(0xFF54595D)),
    QuickShortcut("News", "https://news.google.com", "N", Color(0xFF34A853)),
    QuickShortcut("Images", "https://images.google.com", "I", Color(0xFFFBBC05)),
    QuickShortcut("Reddit", "https://www.reddit.com", "R", Color(0xFFFF4500)),
    QuickShortcut("GitHub", "https://github.com", "G", Color(0xFF24292E))
)

private val shortcutPalette = listOf(
    Color(0xFF4285F4),
    Color(0xFFEA4335),
    Color(0xFF34A853),
    Color(0xFF9C27B0),
    Color(0xFF00897B),
    Color(0xFFEF6C00),
    Color(0xFF3949AB),
    Color(0xFF5C6BC0)
)

@Composable
fun GoogleHomeScreen(
    searchEngine: SearchEngine,
    isIncognito: Boolean,
    adBlockActive: Boolean,
    vpnConnected: Boolean,
    bookmarks: List<BookmarkEntity>,
    onFocusSearchBar: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val shortcuts = remember(bookmarks) {
        val merged = mutableListOf<QuickShortcut>()
        val seenUrls = HashSet<String>()
        bookmarks.take(4).forEachIndexed { idx, bm ->
            val normalized = bm.url.trimEnd('/')
            if (seenUrls.add(normalized)) {
                val hostLetter = runCatching { Uri.parse(bm.url).host?.removePrefix("www.")?.firstOrNull() }
                    .getOrNull()
                    ?: bm.title.firstOrNull()
                    ?: 'B'
                merged.add(
                    QuickShortcut(
                        title = bm.title.ifBlank { bm.url },
                        url = bm.url,
                        letter = hostLetter.uppercaseChar().toString(),
                        badgeColor = shortcutPalette[idx % shortcutPalette.size]
                    )
                )
            }
        }
        defaultQuickShortcuts.forEach { preset ->
            if (merged.size >= 8) return@forEach
            val normalized = preset.url.trimEnd('/')
            if (seenUrls.add(normalized)) {
                merged.add(preset)
            }
        }
        merged
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(28.dp))

        if (isIncognito) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.VisibilityOff,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Private Tab",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        // Google-inspired crisp wordmark (adapts if user changed default engine in Settings)
        if (searchEngine == SearchEngine.GOOGLE) {
            val googleWordmark = buildAnnotatedString {
                withStyle(SpanStyle(color = Color(0xFF4285F4))) { append("G") }
                withStyle(SpanStyle(color = Color(0xFFEA4335))) { append("o") }
                withStyle(SpanStyle(color = Color(0xFFFBBC05))) { append("o") }
                withStyle(SpanStyle(color = Color(0xFF4285F4))) { append("g") }
                withStyle(SpanStyle(color = Color(0xFF34A853))) { append("l") }
                withStyle(SpanStyle(color = Color(0xFFEA4335))) { append("e") }
            }
            Text(
                text = googleWordmark,
                fontSize = 44.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-1).sp
            )
        } else {
            Text(
                text = searchEngine.label,
                fontSize = 36.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(Modifier.height(24.dp))

        // Pill search bar matching flagship Google start screen; tapping clears & focuses the Omnibox
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(28.dp)
                )
                .clickable { onFocusSearchBar() }
                .padding(start = 18.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Search",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Search ${searchEngine.label} or type URL",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = { onOpenUrl(searchEngine.homeUrl) },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.OpenInBrowser,
                    contentDescription = "Open live ${searchEngine.label} homepage",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        // 4x2 Speed Dial / Bookmarks grid
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            shortcuts.chunked(4).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems.forEach { item ->
                        ShortcutTile(
                            shortcut = item,
                            onClick = { onOpenUrl(item.url) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(4 - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        Spacer(Modifier.height(32.dp))

        // Subtle privacy & shield indicator
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (adBlockActive) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "AdBlock Active",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (vpnConnected) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VpnLock,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "VPN Connected",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortcutTile(
    shortcut: QuickShortcut,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(shortcut.badgeColor.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = shortcut.letter,
                color = shortcut.badgeColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = shortcut.title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
