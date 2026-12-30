package com.mybrow.app

import android.Manifest
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.mybrow.app.downloader.DownloadService
import com.mybrow.app.ui.BrowserViewModel
import com.mybrow.app.ui.MybrowRootScreen
import com.mybrow.app.ui.theme.MybrowTheme
import kotlin.math.roundToInt

internal fun clampPipAspectRatio(width: Int, height: Int): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return 16 to 9
    val rawRatio = width.toDouble() / height.toDouble()
    val minRatio = 1.0 / 2.39
    val maxRatio = 2.39
    return when {
        rawRatio < minRatio -> 100 to 239
        rawRatio > maxRatio -> 239 to 100
        else -> {
            // Normalize large pixel dimensions cleanly while preserving exact aspect ratio
            val scale = 1000.0 / maxOf(width, height).coerceAtLeast(1)
            val scaledW = (width * scale).roundToInt().coerceAtLeast(1)
            val scaledH = (height * scale).roundToInt().coerceAtLeast(1)
            scaledW to scaledH
        }
    }
}

class MainActivity : ComponentActivity() {

    private val viewModel: BrowserViewModel by viewModels()
    private var openDownloadsFlag by mutableStateOf(false)
    private var isInPipMode by mutableStateOf(false)
    private var pipDismissSignal by mutableIntStateOf(0)
    private var canAutoEnterPip: Boolean = false
    private var pipAspectWidth: Int = 16
    private var pipAspectHeight: Int = 9
    private var exitedPipAtMs: Long = 0L

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Best-effort; downloads still function if denied */ }

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.connectVpn()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.parseColor("#040A2E")),
            navigationBarStyle = SystemBarStyle.dark(Color.parseColor("#040A2E"))
        )
        requestNotificationPermissionIfNeeded()
        handleIncomingIntent(intent)

        setContent {
            MybrowTheme {
                MybrowRootScreen(
                    viewModel = viewModel,
                    initialOpenDownloads = openDownloadsFlag,
                    onConsumeOpenDownloads = { openDownloadsFlag = false },
                    isInPipMode = isInPipMode,
                    pipDismissSignal = pipDismissSignal,
                    onUpdatePipState = ::updatePipParams,
                    onRequestPip = ::enterPipMode,
                    onRequestStartBuiltInVpn = {
                        val prepareIntent = viewModel.prepareVpnIntent()
                        if (prepareIntent != null) {
                            vpnPermissionLauncher.launch(prepareIntent)
                        } else {
                            viewModel.connectVpn()
                        }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && canAutoEnterPip && !isInPipMode) {
            enterPipMode(pipAspectWidth, pipAspectHeight)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        val wasInPip = isInPipMode
        isInPipMode = isInPictureInPictureMode
        viewModel.notifyPipTransition()
        if (wasInPip && !isInPictureInPictureMode) {
            exitedPipAtMs = System.currentTimeMillis()
        }
    }

    override fun onStop() {
        super.onStop()
        if (exitedPipAtMs > 0L &&
            (System.currentTimeMillis() - exitedPipAtMs) < 1500L &&
            !isChangingConfigurations
        ) {
            exitedPipAtMs = 0L
            viewModel.pauseActiveMediaOnPipDismiss()
            pipDismissSignal++
        }
    }

    private fun supportsSystemPip(): Boolean =
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun buildPipParams(width: Int, height: Int, autoEnter: Boolean): PictureInPictureParams {
        val (w, h) = clampPipAspectRatio(width, height)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(w, h))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
        }
        return builder.build()
    }

    private fun updatePipParams(canAutoEnter: Boolean, width: Int, height: Int) {
        canAutoEnterPip = canAutoEnter
        if (width > 0 && height > 0) {
            pipAspectWidth = width
            pipAspectHeight = height
        }
        if (!supportsSystemPip()) return
        runCatching {
            setPictureInPictureParams(buildPipParams(pipAspectWidth, pipAspectHeight, canAutoEnter))
        }
    }

    private fun enterPipMode(width: Int, height: Int) {
        if (!supportsSystemPip()) {
            Toast.makeText(this, "Picture-in-Picture is not supported on this device", Toast.LENGTH_SHORT).show()
            return
        }
        val targetW = if (width > 0) width else pipAspectWidth
        val targetH = if (height > 0) height else pipAspectHeight
        viewModel.notifyPipTransition()
        runCatching {
            enterPictureInPictureMode(buildPipParams(targetW, targetH, canAutoEnterPip))
        }.onFailure {
            Toast.makeText(this, "Could not enter Picture-in-Picture", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(DownloadService.EXTRA_OPEN_DOWNLOADS, false)) {
            openDownloadsFlag = true
        }
        val dataUri = intent.data?.toString()
        if (intent.action == Intent.ACTION_VIEW && !dataUri.isNullOrBlank()) {
            viewModel.createNewTab(url = dataUri, incognito = false)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
