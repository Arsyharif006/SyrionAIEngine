package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.WatchPlugin
import com.example.model.WatchItem
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.SyrionBlueGlow
import com.example.ui.theme.SyrionElectricBlue

@Composable
fun WatchScreen(
    plugins: List<WatchPlugin>,
    selectedPlugin: WatchPlugin,
    items: List<WatchItem>,
    isLoading: Boolean,
    onBack: () -> Unit,
    onSelectPlugin: (WatchPlugin, String, String) -> Unit,
    onOpenDetailUrl: (String, String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var activeCategory by remember(selectedPlugin.id) { mutableStateOf(selectedPlugin.defaultCategory) }

    val categories = selectedPlugin.categories

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BunnyBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("tonton_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Kembali",
                    tint = BunnyWhite
                )
            }
            Text(
                text = "Tonton",
                style = MaterialTheme.typography.headlineMedium,
                color = BunnyWhite,
                modifier = Modifier.weight(1f)
            )
            Surface(
                onClick = {
                    onOpenDetailUrl(
                        selectedPlugin.browseUrl(activeCategory, searchQuery),
                        selectedPlugin.name
                    )
                },
                shape = RoundedCornerShape(18.dp),
                color = BunnySurfaceElevated,
                border = BorderStroke(1.dp, SyrionElectricBlue.copy(alpha = 0.55f)),
                modifier = Modifier
                    .padding(end = 8.dp)
                    .heightIn(min = 48.dp)
                    .testTag("tonton_open_site_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = "Buka situs ${selectedPlugin.name}",
                        tint = SyrionBlueGlow,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Buka Situs",
                        style = MaterialTheme.typography.labelLarge,
                        color = BunnyWhite
                    )
                }
            }
        }

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = {
                searchQuery = it
                if (it.length >= 2 || it.isEmpty()) {
                    onSelectPlugin(selectedPlugin, activeCategory, it)
                }
            },
            placeholder = { Text("Cari di ${selectedPlugin.name}...", color = BunnyTextSecondary) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = BunnyTextSecondary
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = BunnySurface,
                unfocusedContainerColor = BunnySurface,
                focusedBorderColor = BunnyBorderBright,
                unfocusedBorderColor = BunnyBorder,
                focusedTextColor = BunnyWhite,
                unfocusedTextColor = BunnyWhite
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("tonton_search_input")
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Plugin Row: LK21 (Film), NontonDrama (Drama), Samehadaku (Anime), Komiku (Manga)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(plugins, key = { it.id }) { plugin ->
                val selected = plugin.id == selectedPlugin.id
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clickable {
                            val defaultCat = plugin.defaultCategory
                            activeCategory = defaultCat
                            onSelectPlugin(plugin, defaultCat, searchQuery)
                        }
                        .testTag("tonton_plugin_${plugin.id}")
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(BunnySurfaceElevated)
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) SyrionElectricBlue else BunnyBorder,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        var iconFailed by remember(plugin.id) { mutableStateOf(false) }
                        var iconLoaded by remember(plugin.id) { mutableStateOf(false) }
                        val host = remember(plugin.baseUrl) {
                            runCatching { android.net.Uri.parse(plugin.baseUrl).host.orEmpty() }.getOrDefault("")
                        }
                        if (!iconLoaded) {
                            Text(
                                text = plugin.badge,
                                style = MaterialTheme.typography.titleLarge,
                                color = BunnyWhite
                            )
                        }
                        if (host.isNotBlank() && !iconFailed) {
                            AsyncImage(
                                model = "https://www.google.com/s2/favicons?domain=$host&sz=128",
                                contentDescription = plugin.name,
                                contentScale = ContentScale.Crop,
                                onSuccess = { iconLoaded = true },
                                onError = { iconFailed = true },
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                            )
                        }
                    }
                    Text(
                        text = plugin.name,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = if (selected) BunnyWhite else BunnyTextSecondary,
                        maxLines = 1
                    )
                    Text(
                        text = plugin.kind.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) SyrionBlueGlow else BunnyTextSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Category Row
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(categories) { cat ->
                val active = cat == activeCategory
                Text(
                    text = cat,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                    ),
                    color = if (active) BunnyWhite else BunnyTextSecondary,
                    modifier = Modifier
                        .clickable {
                            activeCategory = cat
                            onSelectPlugin(selectedPlugin, cat, searchQuery)
                        }
                        .padding(vertical = 8.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = SyrionElectricBlue)
            }
        } else if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = BunnySurface,
                    border = BorderStroke(1.dp, BunnyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Movie,
                            contentDescription = null,
                            tint = SyrionBlueGlow,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "Katalog ${selectedPlugin.name} belum dimuat",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = BunnyWhite,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Ketuk Muat Ulang untuk mengambil daftar terbaru atau buka ${selectedPlugin.name} langsung di Browser Syrion.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onSelectPlugin(selectedPlugin, activeCategory, searchQuery) },
                                border = BorderStroke(1.dp, BunnyBorderBright),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("tonton_reload_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    tint = BunnyWhite,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Muat Ulang", color = BunnyWhite)
                            }
                            Button(
                                onClick = {
                                    onOpenDetailUrl(
                                        selectedPlugin.browseUrl(activeCategory, searchQuery),
                                        selectedPlugin.name
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SyrionElectricBlue,
                                    contentColor = BunnyWhite
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("tonton_open_site_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Buka ${selectedPlugin.name}")
                            }
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clickable {
                                if (item.detailUrl.isNotBlank()) {
                                    onOpenDetailUrl(item.detailUrl, item.title)
                                }
                            }
                            .testTag("tonton_item_${item.id}")
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = BunnySurface,
                            border = BorderStroke(1.dp, BunnyBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.68f)
                        ) {
                            AsyncImage(
                                model = item.posterUrl,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyWhite,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.subtitle.isNotBlank()) {
                            Text(
                                text = item.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = BunnyTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
