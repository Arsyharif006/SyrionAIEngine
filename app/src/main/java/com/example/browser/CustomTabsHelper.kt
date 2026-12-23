package com.example.browser

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsService

object CustomTabsHelper {

    enum class BrowserEngine(val displayLabel: String) {
        BRAVE("Brave Custom Tab"),
        CHROME("Chrome Custom Tab"),
        CUSTOM_TAB("Browser Custom Tab"),
        EXTERNAL("Browser Sistem")
    }

    private val preferredPackages = listOf(
        "com.brave.browser",
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.brave.browser_beta",
        "com.sec.android.app.sbrowser",
        "com.opera.browser",
        "com.microsoft.emmx"
    )

    fun resolvePreferredCustomTabsPackage(context: Context): String? {
        val pm = context.packageManager
        val activityIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
        val resolvedInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(activityIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(activityIntent, 0)
        }

        val supportingPackages = resolvedInfos.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val serviceIntent = Intent(CustomTabsService.ACTION_CUSTOM_TABS_CONNECTION).setPackage(pkg)
            val serviceResolve = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveService(serviceIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveService(serviceIntent, 0)
            }
            if (serviceResolve != null) pkg else null
        }.toSet()

        for (pkg in preferredPackages) {
            if (pkg in supportingPackages) return pkg
        }
        return runCatching {
            CustomTabsClient.getPackageName(context, preferredPackages, false)
        }.getOrNull() ?: supportingPackages.firstOrNull()
    }

    fun openUrlInChromeOrBrave(context: Context, rawUrl: String): BrowserEngine {
        val normalizedUrl = if (rawUrl.startsWith("http://", ignoreCase = true) ||
            rawUrl.startsWith("https://", ignoreCase = true)
        ) {
            rawUrl
        } else {
            "https://$rawUrl"
        }
        val uri = Uri.parse(normalizedUrl)
        val pkg = resolvePreferredCustomTabsPackage(context)

        val darkColors = CustomTabColorSchemeParams.Builder()
            .setToolbarColor(Color.parseColor("#04060B"))
            .setNavigationBarColor(Color.parseColor("#000000"))
            .setSecondaryToolbarColor(Color.parseColor("#0B0D14"))
            .build()

        val builder = CustomTabsIntent.Builder()
            .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
            .setDefaultColorSchemeParams(darkColors)
            .setShowTitle(true)
            .setUrlBarHidingEnabled(true)
            .setShareState(CustomTabsIntent.SHARE_STATE_ON)

        val customTabsIntent = builder.build()
        if (!pkg.isNullOrBlank()) {
            customTabsIntent.intent.setPackage(pkg)
        }
        if (context !is Activity) {
            customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val launchedCustomTab = runCatching {
            customTabsIntent.launchUrl(context, uri)
            true
        }.getOrDefault(false)

        if (launchedCustomTab) {
            return when {
                pkg?.contains("brave", ignoreCase = true) == true -> BrowserEngine.BRAVE
                pkg?.contains("chrome", ignoreCase = true) == true -> BrowserEngine.CHROME
                else -> BrowserEngine.CUSTOM_TAB
            }
        }

        runCatching {
            val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
        return BrowserEngine.EXTERNAL
    }
}
