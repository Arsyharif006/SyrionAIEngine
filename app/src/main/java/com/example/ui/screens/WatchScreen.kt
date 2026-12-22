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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.WatchPlugin
import com.example.model.WatchItem
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnyGreenReady
import com.example.ui.theme.BunnySurface
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite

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
    var activeCategory by remember { mutableStateOf("Trending Now") }

    val categories = remember(selectedPlugin) {
        if (selectedPlugin.isAnime) listOf("Ongoing", "Top Anime", "Movies", "Populer")
        else listOf("Trending Now", "Popular Movie", "Drama & Series", "Top Rated")
    }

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
                color = BunnyWhite
            )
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
            placeholder = { Text("Cari di ${selectedPlugin.name}", color = BunnyTextSecondary) },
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
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Plugin Row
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
                            val defaultCat = if (plugin.isAnime) "Ongoing" else "Trending Now"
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
                                color = if (selected) BunnyWhite else BunnyBorder,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = plugin.badge,
                            style = MaterialTheme.typography.titleLarge,
                            color = BunnyWhite
                        )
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
                        text = "PLUGIN",
                        style = MaterialTheme.typography.labelSmall,
                        color = BunnyGreenReady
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
                        .padding(vertical = 6.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BunnyWhite)
            }
        } else if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Belum ada judul ditemukan",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BunnyTextSecondary
                )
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
                    }
                }
            }
        }
    }
}
