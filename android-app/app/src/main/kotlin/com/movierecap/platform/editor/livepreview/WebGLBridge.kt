package com.movierecap.platform.editor.livepreview

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Narrow Kotlin <-> WebGL bridge.
 *
 * JS surface (called via evaluateJavascript only):
 *   PreviewBridge.applyUpdate(json) / play() / pause() / seek(ms) / setPlaybackRate(r)
 *
 * JS -> Kotlin is restricted to the single [JsBridge.onPreviewEvent] method
 * exposed through addJavascriptInterface. Navigation is locked to the local
 * asset origin and no sensitive/native methods are ever exposed to content.
 */
@SuppressLint("SetJavaScriptEnabled")
class WebGLBridge(
    private val webView: WebView,
    private val onEvent: (type: String, payloadJson: String) -> Unit,
) {
    init {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            mediaPlaybackRequiresUserGesture = false
        }
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.addJavascriptInterface(JsBridge(onEvent), "AndroidBridge")
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Restrict navigation to the bundled preview assets only.
                return !request.url.toString().startsWith("file:///android_asset/webgl-preview/")
            }
        }
        webView.loadUrl("file:///android_asset/webgl-preview/index.html")
    }

    fun applyTimeline(json: String) = eval("window.PreviewBridge && window.PreviewBridge.applyUpdate(${jsString(json)})")
    fun play() = eval("window.PreviewBridge && window.PreviewBridge.play()")
    fun pause() = eval("window.PreviewBridge && window.PreviewBridge.pause()")
    fun seek(positionMs: Long) = eval("window.PreviewBridge && window.PreviewBridge.seek($positionMs)")
    fun setPlaybackRate(rate: Float) = eval("window.PreviewBridge && window.PreviewBridge.setPlaybackRate($rate)")
    fun resize(width: Int, height: Int) = eval("window.PreviewBridge && window.PreviewBridge.resize($width, $height)")
    fun destroy() = eval("window.PreviewBridge && window.PreviewBridge.destroy()")

    private fun eval(script: String) {
        webView.post { webView.evaluateJavascript(script, null) }
    }

    /** Serialize a Kotlin string as a safe JavaScript string literal. */
    private fun jsString(s: String): String = buildString {
        append('"')
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\u2028', '\u2029' -> append("\\u" + c.code.toString(16).padStart(4, '0'))
                else -> append(c)
            }
        }
        append('"')
    }

    /** The only interface object exposed to page JavaScript. */
    class JsBridge(private val onEvent: (type: String, payloadJson: String) -> Unit) {
        @JavascriptInterface
        fun onPreviewEvent(type: String, payloadJson: String) {
            // Validate the event type allowlist before dispatching.
            if (ALLOWED_EVENTS.contains(type)) onEvent(type, payloadJson)
        }

        private companion object {
            val ALLOWED_EVENTS = setOf("ready", "state", "seek", "ended", "play", "pause", "playback_rate", "bridge_rejected")
        }
    }
}