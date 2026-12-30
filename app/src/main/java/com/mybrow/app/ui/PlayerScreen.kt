package com.mybrow.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.mybrow.app.MybrowApp
import com.mybrow.app.ui.theme.MybrowPalette

data class PlayerRequest(
    val title: String,
    val uri: String,
    val referer: String? = null,
    val userAgent: String? = null,
    val cookies: String? = null
)

@OptIn(UnstableApi::class)
@Composable
fun Media3PlayerDialog(
    request: PlayerRequest,
    isInPipMode: Boolean = false,
    pipDismissSignal: Int = 0,
    onVideoSizeChanged: (width: Int, height: Int) -> Unit = { _, _ -> },
    onEnterPip: (width: Int, height: Int) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var videoWidth by remember(request.uri) { mutableIntStateOf(16) }
    var videoHeight by remember(request.uri) { mutableIntStateOf(9) }
    var isBuffering by remember(request.uri) { mutableStateOf(true) }
    var playerError by remember(request.uri) { mutableStateOf<String?>(null) }

    val player = remember(request.uri) {
        val headers = buildMap {
            request.referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
            request.cookies?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
        }
        val app = context.applicationContext as MybrowApp
        // Share MybrowApp.okHttpClient so DoH DNS, custom proxy, HTTP/2 & redirects match WebView
        val httpFactory = OkHttpDataSource.Factory(app.okHttpClient)
            .apply {
                request.userAgent?.takeIf { it.isNotBlank() }?.let { setUserAgent(it) }
                if (headers.isNotEmpty()) setDefaultRequestProperties(headers)
            }
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)

        val lowerUri = request.uri.lowercase()
        val isHls = lowerUri.contains(".m3u8") || lowerUri.contains("m3u8") || lowerUri.contains("mpegurl")

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 1_500, 2_500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(request.uri))
            .apply {
                if (isHls) setMimeType(MimeTypes.APPLICATION_M3U8)
            }
            .build()

        val mediaSource = if (isHls && request.uri.startsWith("http")) {
            HlsMediaSource.Factory(dataSourceFactory)
                .setAllowChunklessPreparation(true)
                .createMediaSource(mediaItem)
        } else {
            null
        }

        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                if (mediaSource != null) {
                    setMediaSource(mediaSource)
                } else {
                    setMediaItem(mediaItem)
                }
                prepare()
                playWhenReady = true
            }
    }

    LaunchedEffect(pipDismissSignal) {
        if (pipDismissSignal > 0) {
            player.pause()
        }
    }

    DisposableEffect(player) {
        val activity = context as? Activity
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) {
                    videoWidth = size.width
                    videoHeight = size.height
                    onVideoSizeChanged(size.width, size.height)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    playerError = null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                playerError = error.localizedMessage ?: error.errorCodeName
            }
        }
        player.addListener(listener)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            player.removeListener(listener)
            player.release()
        }
    }

    // Hosted in-activity (instead of a separate Dialog window) so Android PiP shrinks the video cleanly
    BackHandler { onDismiss() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = !isInPipMode
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { pv ->
                pv.useController = !isInPipMode
                if (isInPipMode) pv.hideController()
            }
        )

        if (isBuffering && playerError == null) {
            CircularProgressIndicator(
                color = MybrowPalette.ElectricCyan,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        playerError?.let { err ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .background(MybrowPalette.DeepAbyss.copy(alpha = 0.92f), MaterialTheme.shapes.medium)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Playback issue: $err",
                    color = MybrowPalette.SeafoamMist,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MybrowPalette.ElectricCyan,
                            contentColor = MybrowPalette.DeepAbyss
                        ),
                        onClick = {
                            playerError = null
                            isBuffering = true
                            player.prepare()
                            player.playWhenReady = true
                        }
                    ) { Text("Retry") }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(request.uri), "video/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Open in VLC / Gallery"))
                            }.onFailure {
                                Toast.makeText(context, "No external video player found", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Icon(Icons.Default.OpenInNew, null, tint = MybrowPalette.NeonTentacle)
                        Text(" Open in VLC", color = MybrowPalette.SeafoamMist)
                    }
                }
            }
        }

        if (!isInPipMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .background(MybrowPalette.DeepAbyss.copy(alpha = 0.72f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close player",
                        tint = MybrowPalette.SeafoamMist
                    )
                }
                Text(
                    text = request.title,
                    color = MybrowPalette.SeafoamMist,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.padding(horizontal = 2.dp))
                IconButton(onClick = { onEnterPip(videoWidth, videoHeight) }) {
                    Icon(
                        imageVector = Icons.Default.PictureInPictureAlt,
                        contentDescription = "Picture-in-Picture",
                        tint = MybrowPalette.ElectricCyan
                    )
                }
            }
        }
    }
}
