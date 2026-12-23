package com.example.ui.components

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.assistant.DeviceAppLauncher
import com.example.model.SiteShortcut
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyDanger
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionMidnightAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object AndroidAppIconLoader {

    private val iconCache = object : LruCache<String, ImageBitmap>(128) {}
    private val resolvedSitePkgCache = ConcurrentHashMap<String, String>()

    private val KNOWN_SITE_PACKAGES: Map<String, List<String>> = mapOf(
        "youtube" to listOf("com.google.android.youtube", "app.revanced.android.youtube"),
        "youtube.com" to listOf("com.google.android.youtube", "app.revanced.android.youtube"),
        "youtu.be" to listOf("com.google.android.youtube"),
        "chatgpt" to listOf("com.openai.chatgpt"),
        "chatgpt.com" to listOf("com.openai.chatgpt"),
        "openai.com" to listOf("com.openai.chatgpt"),
        "claude" to listOf("com.anthropic.claude"),
        "claude.ai" to listOf("com.anthropic.claude"),
        "github" to listOf("com.github.android"),
        "github.com" to listOf("com.github.android"),
        "reddit" to listOf("com.reddit.frontpage"),
        "reddit.com" to listOf("com.reddit.frontpage"),
        "instagram" to listOf("com.instagram.android"),
        "instagram.com" to listOf("com.instagram.android"),
        "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "tiktok.com" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
        "facebook.com" to listOf("com.facebook.katana", "com.facebook.lite"),
        "x" to listOf("com.twitter.android"),
        "x.com" to listOf("com.twitter.android"),
        "twitter.com" to listOf("com.twitter.android"),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "whatsapp.com" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "telegram" to listOf("org.telegram.messenger", "org.thunderdog.challegram"),
        "t.me" to listOf("org.telegram.messenger"),
        "spotify" to listOf("com.spotify.music"),
        "spotify.com" to listOf("com.spotify.music"),
        "discord" to listOf("com.discord"),
        "discord.com" to listOf("com.discord"),
        "netflix" to listOf("com.netflix.mediaclient"),
        "netflix.com" to listOf("com.netflix.mediaclient"),
        "perplexity" to listOf("ai.perplexity.app.android"),
        "perplexity.ai" to listOf("ai.perplexity.app.android"),
        "pinterest" to listOf("com.pinterest"),
        "pinterest.com" to listOf("com.pinterest"),
        "shopee" to listOf("com.shopee.id"),
        "shopee.co.id" to listOf("com.shopee.id"),
        "tokopedia" to listOf("com.tokopedia.tkpd"),
        "tokopedia.com" to listOf("com.tokopedia.tkpd"),
        "gemini" to listOf("com.google.android.apps.bard")
    )

    fun getCachedBitmap(packageName: String): ImageBitmap? {
        if (packageName.isBlank()) return null
        return synchronized(iconCache) { iconCache.get(packageName) }
    }

    fun loadAppIconBitmap(context: Context, packageName: String, sizePx: Int = 96): ImageBitmap? {
        if (packageName.isBlank()) return null
        getCachedBitmap(packageName)?.let { return it }

        val drawable = runCatching {
            context.packageManager.getApplicationIcon(packageName)
        }.getOrNull() ?: return null

        val bmp = drawableToImageBitmap(drawable, sizePx) ?: return null
        synchronized(iconCache) {
            iconCache.put(packageName, bmp)
        }
        return bmp
    }

    fun resolveInstalledPackageForSite(context: Context, site: SiteShortcut): String? {
        val cacheKey = "${site.id}|${site.domain}|${site.name}"
        resolvedSitePkgCache[cacheKey]?.let { cached ->
            return cached.takeIf { it.isNotEmpty() }
        }

        val pm = context.packageManager
        val domainClean = site.domain.lowercase().removePrefix("www.").removePrefix("m.")
        val siteIdClean = site.id.lowercase()
        val domainStem = domainClean.substringBefore('.').trim()
        val nameClean = site.name.lowercase().replace(Regex("""[^a-z0-9]"""), "")

        val candidates = buildList {
            KNOWN_SITE_PACKAGES[siteIdClean]?.let { addAll(it) }
            KNOWN_SITE_PACKAGES[domainClean]?.let { addAll(it) }
            KNOWN_SITE_PACKAGES[domainStem]?.let { addAll(it) }
        }.distinct()

        for (pkg in candidates) {
            if (isPackageInstalled(pm, pkg)) {
                resolvedSitePkgCache[cacheKey] = pkg
                return pkg
            }
        }

        // Dynamic scan of installed launcher apps matching site name or domain stem
        val installed = DeviceAppLauncher.listInstalledApps(context)
        val matched = installed.firstOrNull { app ->
            val appNorm = app.label.lowercase().replace(Regex("""[^a-z0-9]"""), "")
            val pkgLow = app.packageName.lowercase()
            (nameClean.length >= 3 && (appNorm == nameClean || appNorm.contains(nameClean))) ||
                (domainStem.length >= 3 && (appNorm == domainStem || pkgLow.contains(".$domainStem")))
        }?.packageName

        resolvedSitePkgCache[cacheKey] = matched.orEmpty()
        return matched
    }

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean {
        return runCatching {
            pm.getApplicationInfo(pkg, 0)
            true
        }.getOrDefault(false)
    }

    private fun drawableToImageBitmap(drawable: Drawable, sizePx: Int): ImageBitmap? {
        return runCatching {
            val w = sizePx.coerceAtLeast(48)
            val h = sizePx.coerceAtLeast(48)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bitmap.asImageBitmap()
        }.getOrNull()
    }
}

@Composable
fun AppPackageIcon(
    packageName: String,
    appLabel: String,
    modifier: Modifier = Modifier.size(40.dp),
    shape: Shape = RoundedCornerShape(12.dp),
    isLocked: Boolean = false
) {
    val context = LocalContext.current
    val initialCached = remember(packageName) { AndroidAppIconLoader.getCachedBitmap(packageName) }
    val bitmap by produceState<ImageBitmap?>(initialValue = initialCached, key1 = packageName) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                AndroidAppIconLoader.loadAppIconBitmap(context, packageName)
            }
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = appLabel,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .alpha(if (isLocked) 0.55f else 1f)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(if (isLocked) BunnyDanger.copy(alpha = 0.2f) else SyrionMidnightAccent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = appLabel.take(1).uppercase().ifBlank { "?" },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = BunnyWhite
                )
            }
        }

        if (isLocked) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(BunnyBlack)
                    .border(1.dp, BunnyDanger, CircleShape)
                    .padding(2.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = "Terkunci",
                    tint = BunnyDanger,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
    }
}

@Composable
fun SiteOrAppIcon(
    site: SiteShortcut,
    modifier: Modifier = Modifier.size(44.dp),
    tint: Color = BunnyWhite,
    preferVectorOnlyWhenMissing: Boolean = false
) {
    val context = LocalContext.current
    val resolvedPkg by produceState<String?>(initialValue = null, key1 = site.id, key2 = site.domain) {
        value = withContext(Dispatchers.IO) {
            AndroidAppIconLoader.resolveInstalledPackageForSite(context, site)
        }
    }
    val initialBmp = remember(resolvedPkg) {
        resolvedPkg?.let { AndroidAppIconLoader.getCachedBitmap(it) }
    }
    val appBitmap by produceState<ImageBitmap?>(initialValue = initialBmp, key1 = resolvedPkg) {
        val pkg = resolvedPkg
        value = if (pkg != null) {
            withContext(Dispatchers.IO) {
                AndroidAppIconLoader.loadAppIconBitmap(context, pkg)
            }
        } else {
            null
        }
    }

    var faviconFailed by remember(site.domain) { mutableStateOf(false) }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when {
            appBitmap != null -> {
                Image(
                    bitmap = appBitmap!!,
                    contentDescription = site.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            }
            !preferVectorOnlyWhenMissing && site.domain.isNotBlank() && !faviconFailed -> {
                val faviconUrl = "https://www.google.com/s2/favicons?domain=${site.domain}&sz=128"
                var faviconLoaded by remember(site.domain) { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(if (faviconLoaded) BunnySurfaceElevated else Color.Transparent)
                        .then(
                            if (faviconLoaded) Modifier.border(1.dp, BunnyBorder, CircleShape)
                            else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (!faviconLoaded) {
                        Text(
                            text = site.badgeChar,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (site.isLoggedIn) tint else BunnyTextSecondary
                        )
                    }
                    AsyncImage(
                        model = faviconUrl,
                        contentDescription = site.name,
                        contentScale = ContentScale.Crop,
                        onSuccess = { faviconLoaded = true },
                        onError = { faviconFailed = true },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(5.dp)
                            .clip(CircleShape)
                    )
                }
            }
            else -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = site.badgeChar,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (site.isLoggedIn) tint else BunnyTextSecondary
                    )
                }
            }
        }
    }
}
