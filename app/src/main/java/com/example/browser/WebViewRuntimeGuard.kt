package com.example.browser

import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.File

/**
 * Guards Chromium WebView against renderer crashes in software-GL / headless emulator
 * environments that lack a hardware DRM render node (/dev/dri/renderD*).
 */
object WebViewRuntimeGuard {

    @Volatile
    private var rendererCrashedInSession: Boolean = false

    private val softwareEnvironmentDetected: Boolean by lazy {
        isEmulatorEnvironment() || !hasDrmRenderNode()
    }

    fun shouldUseSoftwareLayer(): Boolean = rendererCrashedInSession || softwareEnvironmentDetected

    fun markRendererCrashed() {
        rendererCrashedInSession = true
    }

    fun configureSafeRendering(
        webView: WebView,
        forceSoftware: Boolean = shouldUseSoftwareLayer()
    ) {
        if (forceSoftware) {
            webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        }
        webView.settings.apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = !forceSoftware
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                offscreenPreRaster = false
            }
        }
    }

    fun destroyWebViewSafely(webView: WebView?) {
        val wv = webView ?: return
        runCatching {
            wv.stopLoading()
            wv.onPause()
            wv.webChromeClient = null
            wv.webViewClient = WebViewClient()
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.removeAllViews()
            wv.destroy()
        }
    }

    private fun hasDrmRenderNode(): Boolean {
        return runCatching {
            val driDir = File("/dev/dri")
            if (!driDir.exists() || !driDir.isDirectory) return@runCatching false
            val nodes = driDir.listFiles() ?: return@runCatching false
            nodes.any { it.name.startsWith("renderD") }
        }.getOrDefault(false)
    }

    private fun isEmulatorEnvironment(): Boolean {
        val fingerprint = Build.FINGERPRINT.orEmpty().lowercase()
        val model = Build.MODEL.orEmpty().lowercase()
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        val device = Build.DEVICE.orEmpty().lowercase()
        val product = Build.PRODUCT.orEmpty().lowercase()
        val hardware = Build.HARDWARE.orEmpty().lowercase()
        if (fingerprint == "robolectric") return false
        return fingerprint.startsWith("generic") ||
            fingerprint.startsWith("unknown") ||
            fingerprint.contains("emulator") ||
            model.contains("google_sdk") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            manufacturer.contains("genymotion") ||
            (brand.startsWith("generic") && device.startsWith("generic")) ||
            product.contains("sdk_gphone") ||
            product.contains("emulator") ||
            product.contains("vbox") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            hardware.contains("cutf") ||
            hardware.contains("vsoc")
    }
}
