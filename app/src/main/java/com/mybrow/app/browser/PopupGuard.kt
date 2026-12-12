package com.mybrow.app.browser

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.mybrow.app.adblock.AdBlockManager
import java.io.ByteArrayInputStream

/**
 * Pro-grade WebChromeClient.onCreateWindow firewall:
 * - Blocks non-user-gesture popups and rapid-fire popup bursts.
 * - Inspects the popup URL via both shouldOverrideUrlLoading AND shouldInterceptRequest
 *   before content renders, neutralizing JS location.replace / about:blank ad popups.
 * - Routes OAuth/login/payment dialogs into a linked modal WebView preserving window.opener,
 *   and legitimate target="_blank" navigations into child tabs.
 */
class PopupGuard(
    private val context: Context,
    private val adBlockManager: AdBlockManager
) {
    sealed class PopupDecision {
        data class Blocked(val url: String) : PopupDecision()
        data class OpenInNewTab(val url: String, val adoptedWebView: WebView) : PopupDecision()
        data class OpenInDialog(val initialUrl: String, val dialogWebView: WebView) : PopupDecision()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastPopupTimestampMs: Long = 0L

    fun handleCreateWindow(
        parentWebView: WebView,
        parentHost: String?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?,
        isSessionAllowed: (String) -> Boolean,
        configureChildWebView: (WebView) -> Unit,
        onDecision: (PopupDecision) -> Unit,
        onCloseRequested: (WebView) -> Unit
    ): Boolean {
        val guardActive = adBlockManager.isPopupGuardActiveForHost(parentHost)
        if (!isUserGesture && guardActive) {
            onDecision(PopupDecision.Blocked("about:blank"))
            return false
        }

        val now = System.currentTimeMillis()
        if (guardActive && (now - lastPopupTimestampMs) < BURST_COOLDOWN_MS) {
            onDecision(PopupDecision.Blocked("about:blank"))
            return false
        }

        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false

        // Fast-path check if user tapped an anchor whose href is already known
        val hitTest = parentWebView.hitTestResult
        val hitType = hitTest.type
        val hitUrl = hitTest.extra
        val tappedActualLink = hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
            hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE

        if (guardActive && !hitUrl.isNullOrBlank() && !isSessionAllowed(hitUrl)) {
            if (adBlockManager.shouldBlockPopupUrl(hitUrl, parentHost) ||
                (!tappedActualLink && !isDialog && !isAuthOrPaymentHost(hitUrl) && isCrossHost(hitUrl, parentHost))
            ) {
                onDecision(PopupDecision.Blocked(hitUrl))
                return false
            }
        }

        val childWebView = WebView(context)
        configureChildWebView(childWebView)

        var decided = false

        fun rejectPopup(url: String) {
            decided = true
            mainHandler.post {
                runCatching {
                    childWebView.stopLoading()
                    childWebView.loadUrl("about:blank")
                    childWebView.destroy()
                }
                onDecision(PopupDecision.Blocked(url))
            }
        }

        fun shouldBlockByPolicy(targetUrl: String): Boolean {
            if (!guardActive || isSessionAllowed(targetUrl)) return false
            if (adBlockManager.shouldBlockPopupUrl(targetUrl, parentHost)) return true
            if (isDialog || isAuthOrPaymentHost(targetUrl)) return false
            // If the user did NOT tap an actual <a> link (e.g. tapped video/blank div),
            // any cross-host window.open() is a click-hijack pop-under unless explicitly allowed.
            if (!tappedActualLink && isCrossHost(targetUrl, parentHost)) {
                return true
            }
            return false
        }

        fun acceptPopup(url: String) {
            decided = true
            lastPopupTimestampMs = System.currentTimeMillis()
            val openAsDialog = isDialog || isAuthOrPaymentHost(url)
            mainHandler.post {
                if (openAsDialog) {
                    onDecision(PopupDecision.OpenInDialog(url, childWebView))
                } else {
                    onDecision(PopupDecision.OpenInNewTab(url, childWebView))
                }
            }
        }

        childWebView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val req = request ?: return null
                val url = req.url?.toString() ?: return null
                if (req.isForMainFrame && url != "about:blank" && shouldBlockByPolicy(url)) {
                    rejectPopup(url)
                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val targetUrl = request?.url?.toString() ?: return false
                if (targetUrl != "about:blank") {
                    if (shouldBlockByPolicy(targetUrl)) {
                        rejectPopup(targetUrl)
                        return true
                    }
                    if (!decided) {
                        acceptPopup(targetUrl)
                    }
                    return false
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!url.isNullOrBlank() && url != "about:blank") {
                    if (shouldBlockByPolicy(url)) {
                        rejectPopup(url)
                        return
                    }
                    if (!decided) {
                        acceptPopup(url)
                    }
                }
            }
        }

        childWebView.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onCloseWindow(window: WebView?) {
                if (window != null) onCloseRequested(window)
            }
        }

        transport.webView = childWebView
        resultMsg.sendToTarget()
        return true
    }

    private fun isCrossHost(targetUrl: String, parentHost: String?): Boolean {
        if (parentHost.isNullOrBlank()) return false
        val targetHost = runCatching { Uri.parse(targetUrl).host?.lowercase() }.getOrNull().orEmpty()
        if (targetHost.isEmpty()) return false
        val p = parentHost.lowercase()
        return targetHost != p && !targetHost.endsWith(".$p") && !p.endsWith(".$targetHost")
    }

    private fun isAuthOrPaymentHost(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        if (host.isEmpty()) return false
        return AUTH_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    companion object {
        private const val BURST_COOLDOWN_MS = 1200L
        private val AUTH_HOSTS = setOf(
            "accounts.google.com",
            "appleid.apple.com",
            "login.microsoftonline.com",
            "login.live.com",
            "github.com",
            "facebook.com",
            "paypal.com",
            "checkout.stripe.com"
        )
    }
}
