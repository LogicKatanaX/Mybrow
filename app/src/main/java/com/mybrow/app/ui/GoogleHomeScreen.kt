package com.mybrow.app.ui

import android.net.Uri
import androidx.compose.foundation.Image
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mybrow.app.R
import com.mybrow.app.data.BookmarkEntity
import com.mybrow.app.data.SearchEngine
import com.mybrow.app.ui.theme.MybrowPalette

private data class QuickShortcut(
    val title: String,
    val url: String,
    val letter: String,
    val badgeColor: Color
)

private val defaultQuickShortcuts = listOf(
    QuickShortcut("Google", "https://www.google.com", "G", MybrowPalette.ElectricCyan),
    QuickShortcut("YouTube", "https://m.youtube.com", "Y", Color(0xFFFF5F7E)),
    QuickShortcut("Gmail", "https://mail.google.com", "M", MybrowPalette.NeonTentacle),
    QuickShortcut("Wikipedia", "https://en.m.wikipedia.org", "W", MybrowPalette.SeafoamMist),
    QuickShortcut("News", "https://news.google.com", "N", Color(0xFF34D399)),
    QuickShortcut("Images", "https://images.google.com", "I", Color(0xFFFBBF24)),
    QuickShortcut("Reddit", "https://www.reddit.com", "R", Color(0xFFFF7849)),
    QuickShortcut("GitHub", "https://github.com", "G", MybrowPalette.PelagicSlate)
)

private val shortcutPalette = listOf(
    MybrowPalette.ElectricCyan,
    MybrowPalette.NeonTentacle,
    Color(0xFF34D399),
    Color(0xFFFBBF24),
    Color(0xFFFF5F7E),
    MybrowPalette.SeafoamMist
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
            .background(MybrowPalette.DeepAbyss)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(14.dp))

        // Official Mybrow circular emblem framed in Electric Cyan + Neon Tentacle accent
        Box(
            modifier = Modifier
                .size(74.dp)
                .clip(CircleShape)
                .border(2.dp, MybrowPalette.ElectricCyan, CircleShape)
                .background(MybrowPalette.MidnightTrench),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_mybrow_logo),
                contentDescription = "Mybrow Logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        }

        Spacer(Modifier.height(12.dp))

        if (isIncognito) {
            Surface(
                color = MybrowPalette.MidnightTrench,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .border(1.dp, MybrowPalette.NeonTentacle.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.VisibilityOff,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = MybrowPalette.NeonTentacle
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Private Tab",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MybrowPalette.SeafoamMist
                    )
                }
            }
        }

        // Google-inspired crisp wordmark + Mybrow accent styling
        if (searchEngine == SearchEngine.GOOGLE) {
            val googleWordmark = buildAnnotatedString {
                withStyle(SpanStyle(color = MybrowPalette.ElectricCyan)) { append("G") }
                withStyle(SpanStyle(color = MybrowPalette.NeonTentacle)) { append("o") }
                withStyle(SpanStyle(color = Color(0xFFFBBF24))) { append("o") }
                withStyle(SpanStyle(color = MybrowPalette.ElectricCyan)) { append("g") }
                withStyle(SpanStyle(color = Color(0xFF34D399))) { append("l") }
                withStyle(SpanStyle(color = MybrowPalette.SeafoamMist)) { append("e") }
            }
            Text(
                text = googleWordmark,
                fontSize = 38.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-1).sp
            )
        } else {
            Text(
                text = searchEngine.label,
                fontSize = 34.sp,
                fontWeight = FontWeight.SemiBold,
                color = MybrowPalette.SeafoamMist
            )
        }

        Spacer(Modifier.height(20.dp))

        // Midnight Trench search pill with Electric Cyan focus accent
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(MybrowPalette.MidnightTrench)
                .border(
                    width = 1.2.dp,
                    color = MybrowPalette.ElectricCyan.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(28.dp)
                )
                .clickable { onFocusSearchBar() }
                .padding(start = 18.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Search",
                tint = MybrowPalette.ElectricCyan,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Search ${searchEngine.label} or type URL",
                style = MaterialTheme.typography.bodyLarge,
                color = MybrowPalette.PelagicSlate,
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
                    tint = MybrowPalette.PelagicSlate,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        Spacer(Modifier.height(26.dp))

        // 4x2 Speed Dial / Bookmarks grid inside Midnight Trench surfaces
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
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

        Spacer(Modifier.height(28.dp))

        // Deep Abyss privacy & extension status pills
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (adBlockActive) {
                Surface(
                    color = MybrowPalette.MidnightTrench,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.border(
                        width = 1.dp,
                        color = MybrowPalette.ElectricCyan.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(16.dp)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MybrowPalette.ElectricCyan
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Shield Active",
                            style = MaterialTheme.typography.labelSmall,
                            color = MybrowPalette.SeafoamMist
                        )
                    }
                }
            }
            if (vpnConnected) {
                Surface(
                    color = MybrowPalette.MidnightTrench,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.border(
                        width = 1.dp,
                        color = MybrowPalette.NeonTentacle.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(16.dp)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.VpnLock,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MybrowPalette.NeonTentacle
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "VPN Connected",
                            style = MaterialTheme.typography.labelSmall,
                            color = MybrowPalette.SeafoamMist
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
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MybrowPalette.MidnightTrench)
                .border(1.dp, shortcut.badgeColor.copy(alpha = 0.55f), CircleShape),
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
            color = MybrowPalette.SeafoamMist,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
