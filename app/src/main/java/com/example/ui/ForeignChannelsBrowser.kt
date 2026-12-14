package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ForeignCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ForeignAccent = Color(0xFF38BDF8)
private val ForeignGold = Color(0xFFF5B82E)

/**
 * "Yabancı Kanallar" tab: Ülke -> Tür -> Kanal listesi.
 * Fully D-pad friendly: every tile is focusable, the first tile is focused when a level opens
 * and the remote's BACK key goes one level up.
 */
@Composable
internal fun ForeignChannelsBrowser(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
    channelList: @Composable (Modifier) -> Unit
) {
    val country by viewModel.foreignCountry.collectAsState()
    val genre by viewModel.foreignGenre.collectAsState()
    val allChannels by viewModel.allChannels.collectAsState()
    val isSyncing by viewModel.isSyncingSources.collectAsState()
    val isIntlEnabled by viewModel.isInternationalEnabled.collectAsState()
    val isHideDead by viewModel.isHideDeadFeedsEnabled.collectAsState()

    BackHandler(enabled = country != null) { viewModel.foreignNavigateUp() }

    val overview by produceState(
        initialValue = emptyList<com.example.data.Channel>(),
        allChannels, isHideDead, isIntlEnabled
    ) {
        value = withContext(Dispatchers.Default) { viewModel.getForeignOverviewChannels() }
    }
    val countries = remember(overview) { ForeignCatalog.countries(overview) }
    val genres = remember(overview, country) {
        country?.let { ForeignCatalog.genres(overview, it) } ?: emptyList()
    }
    val countryInfo = remember(country) { country?.let { ForeignCatalog.countryInfo(it) } }

    Column(modifier = modifier) {
        ForeignBreadcrumb(
            countryLabel = countryInfo?.let { "${it.flag} ${it.name}" },
            genreLabel = genre?.let { "${it.emoji} ${it.label}" },
            onRoot = { viewModel.selectForeignCountry(null) },
            onCountry = { viewModel.selectForeignGenre(null) }
        )
        Spacer(modifier = Modifier.height(6.dp))

        when {
            country == null && countries.isEmpty() -> ForeignEmptyState(
                isSyncing = isSyncing,
                isIntlEnabled = isIntlEnabled,
                onEnable = { viewModel.setInternationalEnabled(true) },
                onRefresh = { viewModel.syncLiveSourcesInBackground() },
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
            country == null -> ForeignTileGrid(
                levelKey = "countries",
                tiles = countries.map { entry ->
                    ForeignTile(
                        key = entry.country.code,
                        icon = entry.country.flag,
                        title = entry.country.name,
                        subtitle = "${entry.channelCount} kanal"
                    )
                },
                onClick = { tile -> viewModel.selectForeignCountry(tile.key) },
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
            genre == null -> ForeignTileGrid(
                levelKey = "genres-$country",
                tiles = genres.map { entry ->
                    ForeignTile(
                        key = entry.genre.name,
                        icon = entry.genre.emoji,
                        title = entry.genre.label,
                        subtitle = "${entry.channelCount} kanal"
                    )
                },
                onClick = { tile -> viewModel.selectForeignGenre(ForeignCatalog.Genre.fromName(tile.key)) },
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
            else -> channelList(Modifier.fillMaxWidth().weight(1f))
        }
    }
}

private data class ForeignTile(val key: String, val icon: String, val title: String, val subtitle: String)

@Composable
private fun ForeignBreadcrumb(
    countryLabel: String?,
    genreLabel: String?,
    onRoot: () -> Unit,
    onCountry: () -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().testTag("foreign_breadcrumb"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item {
            BreadcrumbChip(
                label = "🌍 Ülkeler",
                active = countryLabel == null,
                onClick = onRoot
            )
        }
        if (countryLabel != null) {
            item { BreadcrumbSeparator() }
            item {
                BreadcrumbChip(label = countryLabel, active = genreLabel == null, onClick = onCountry)
            }
        }
        if (genreLabel != null) {
            item { BreadcrumbSeparator() }
            item { BreadcrumbChip(label = genreLabel, active = true, onClick = {}) }
        }
    }
}

@Composable
private fun BreadcrumbSeparator() {
    Text(text = "›", color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), fontSize = 14.sp)
}

@Composable
private fun BreadcrumbChip(label: String, active: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Text(
        text = label,
        fontSize = 12.sp,
        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
        color = if (active) ForeignGold else MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(if (focused) ForeignAccent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.06f))
            .border(if (focused) 2.dp else 0.6.dp, if (focused) ForeignAccent else Color.White.copy(alpha = 0.12f), shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
private fun ForeignTileGrid(
    levelKey: String,
    tiles: List<ForeignTile>,
    onClick: (ForeignTile) -> Unit,
    modifier: Modifier = Modifier
) {
    val gridState = rememberLazyGridState()
    val firstFocus = remember(levelKey) { FocusRequester() }
    LaunchedEffect(levelKey, tiles.isNotEmpty()) {
        if (tiles.isNotEmpty()) {
            gridState.scrollToItem(0)
            runCatching { firstFocus.requestFocus() }
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 132.dp),
        state = gridState,
        modifier = modifier.testTag("foreign_grid_$levelKey"),
        contentPadding = PaddingValues(4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(tiles, key = { _, t -> t.key }) { index, tile ->
            ForeignTileCard(
                tile = tile,
                onClick = { onClick(tile) },
                modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier
            )
        }
    }
}

@Composable
private fun ForeignTileCard(tile: ForeignTile, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "foreignTileScale")
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .scale(scale)
            .heightIn(min = 86.dp)
            .clip(shape)
            .background(
                if (focused) ForeignAccent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f)
            )
            .border(
                width = if (focused) 2.5.dp else 0.8.dp,
                color = if (focused) ForeignGold else Color.White.copy(alpha = 0.12f),
                shape = shape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = tile.icon, fontSize = 26.sp)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = tile.title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = tile.subtitle,
            fontSize = 10.5.sp,
            color = if (focused) ForeignGold else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            maxLines = 1
        )
    }
}

@Composable
private fun ForeignEmptyState(
    isSyncing: Boolean,
    isIntlEnabled: Boolean,
    onEnable: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = "🌍", fontSize = 34.sp)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = when {
                    isSyncing -> "Yabancı kanallar yükleniyor…"
                    !isIntlEnabled -> "Yabancı kanallar kapalı"
                    else -> "Henüz yabancı kanal bulunamadı"
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (!isSyncing) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BreadcrumbChipButton(
                        label = if (isIntlEnabled) "Şimdi güncelle" else "Yabancı kanalları aç",
                        modifier = Modifier.focusRequester(focus),
                        onClick = { if (isIntlEnabled) onRefresh() else onEnable() }
                    )
                }
            }
        }
    }
}

@Composable
private fun BreadcrumbChipButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Text(
        text = label,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = if (focused) Color.Black else ForeignGold,
        modifier = modifier
            .width(200.dp)
            .clip(shape)
            .background(if (focused) ForeignGold else ForeignGold.copy(alpha = 0.14f))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    )
}
