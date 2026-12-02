package com.robining.games.sportui.tracks

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.glass.glassSurface
import com.robining.games.sportui.theme.LocalSportPalette
import kotlinx.coroutines.delay

/** Decoupled summary model representing one recorded trip in [SportTracksScreen]. */
data class SportTrackSummary(
    val id: Long,
    val title: String,
    val typeKey: String,
    val typeLabel: String,
    val dayKey: String,
    val dayHeaderLabel: String,
    val distanceLabel: String,
    val durationLabel: String,
    val isFavorite: Boolean = false,
    val searchKeywords: String = "",
    val thumbnail: Bitmap? = null,
)

/**
 * Recorded tracks list screen with debounced search, favorite/type filter chips,
 * day grouping, long-press favorite toggle, and multi-select batch deletion.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SportTracksScreen(
    tracks: List<SportTrackSummary>,
    onTrackClick: (SportTrackSummary) -> Unit,
    onToggleFavorite: (trackId: Long, favorite: Boolean) -> Unit,
    onDeleteTracks: (Set<Long>) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_tracks_title),
    searchPlaceholder: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_tracks_search_hint),
    allFilterLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_all),
    favoritesFilterLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_favorites),
    emptyLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_tracks_empty),
    selectAllLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_select_all),
    deselectAllLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_deselect_all),
    deleteLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_delete),
    cancelLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_cancel),
    selectedCountLabel: (Int) -> String = { count -> "$count selected" },
    deleteConfirmMessage: (Int) -> String = { count -> "Delete $count selected track(s)?" },
    bottomBannerPadding: Dp = 0.dp,
    thumbnailContent: (@Composable (SportTrackSummary) -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var editing by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    var searchText by rememberSaveable { mutableStateOf("") }
    var debouncedSearch by remember { mutableStateOf("") }
    var selectedTypes by remember { mutableStateOf<Set<String>>(emptySet()) }
    var favoritesOnly by remember { mutableStateOf(false) }

    LaunchedEffect(searchText) {
        if (searchText.isBlank()) {
            debouncedSearch = ""
        } else {
            delay(250L)
            debouncedSearch = searchText
        }
    }

    val typeCounts = remember(tracks) {
        tracks.groupingBy { it.typeKey to it.typeLabel }.eachCount()
    }
    val filteredTracks = remember(tracks, debouncedSearch, selectedTypes, favoritesOnly) {
        tracks.filter { track ->
            val matchesChip = if (selectedTypes.isEmpty() && !favoritesOnly) {
                true
            } else {
                (selectedTypes.isNotEmpty() && track.typeKey in selectedTypes) ||
                    (favoritesOnly && track.isFavorite)
            }
            val q = debouncedSearch.trim()
            val matchesSearch = q.isEmpty() ||
                track.title.contains(q, ignoreCase = true) ||
                track.typeLabel.contains(q, ignoreCase = true) ||
                track.searchKeywords.contains(q, ignoreCase = true)
            matchesChip && matchesSearch
        }
    }
    val allFilteredIds = remember(filteredTracks) { filteredTracks.mapTo(linkedSetOf()) { it.id } }
    val grouped = remember(filteredTracks) {
        filteredTracks.groupBy { it.dayKey to it.dayHeaderLabel }
            .entries
            .sortedByDescending { it.key.first }
    }

    LaunchedEffect(tracks) {
        selectedIds = selectedIds.intersect(allFilteredIds)
    }

    BackHandler(enabled = editing) {
        editing = false
        selectedIds = emptySet()
    }
    BackHandler(enabled = !editing, onBack = onBack)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                GlassCircleButton(
                    onClick = {
                        if (editing) {
                            editing = false
                            selectedIds = emptySet()
                        } else {
                            onBack()
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(44.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.onSurface, modifier = Modifier.size(22.dp))
                }
                Text(
                    text = if (editing) selectedCountLabel(selectedIds.size) else title,
                    color = palette.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                GlassCircleButton(
                    onClick = {
                        editing = !editing
                        if (!editing) selectedIds = emptySet()
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(44.dp),
                ) {
                    Icon(
                        imageVector = if (editing) Icons.Default.Close else Icons.Default.MoreHoriz,
                        contentDescription = "Edit",
                        tint = palette.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            if (!editing) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    TextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .glassSurface(CircleShape, surfaceColor = if (palette.isLight) Color.White else palette.surfaceAlt),
                        shape = CircleShape,
                        singleLine = true,
                        placeholder = { Text(searchPlaceholder, color = palette.onSurfaceSecondary) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = palette.onSurface, modifier = Modifier.size(20.dp)) },
                        trailingIcon = {
                            if (searchText.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear",
                                    tint = palette.onSurfaceSecondary,
                                    modifier = Modifier.clickable { searchText = "" },
                                )
                            }
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            cursorColor = palette.accent,
                            focusedTextColor = palette.onSurface,
                            unfocusedTextColor = palette.onSurface,
                        ),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackFilterChip(
                            label = allFilterLabel,
                            selected = selectedTypes.isEmpty() && !favoritesOnly,
                            onClick = {
                                selectedTypes = emptySet()
                                favoritesOnly = false
                            },
                        )
                        TrackFilterChip(
                            label = "★ $favoritesFilterLabel",
                            selected = favoritesOnly,
                            onClick = { favoritesOnly = !favoritesOnly },
                        )
                        typeCounts.entries
                            .filter { it.value > 0 }
                            .sortedBy { it.key.first }
                            .forEach { (typePair, count) ->
                                val (typeKey, typeLabel) = typePair
                                TrackFilterChip(
                                    label = "$typeLabel · $count",
                                    selected = typeKey in selectedTypes,
                                    onClick = {
                                        selectedTypes = if (typeKey in selectedTypes) selectedTypes - typeKey
                                        else selectedTypes + typeKey
                                    },
                                )
                            }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    top = 10.dp,
                    bottom = (if (editing) 96.dp else 40.dp) + maxOf(navBottom, bottomBannerPadding),
                ),
            ) {
                if (grouped.isEmpty()) {
                    item {
                        Text(
                            text = emptyLabel,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 96.dp),
                            color = palette.onSurfaceSecondary,
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                grouped.forEach { (dayPair, dayTracks) ->
                    item(key = "header-${dayPair.first}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                                .padding(horizontal = 32.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(dayPair.second, color = palette.onSurfaceSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(dayTracks.size.toString(), color = palette.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    itemsIndexed(dayTracks, key = { _, item -> item.id }) { index, track ->
                        val cardColor = if (palette.isLight) palette.surface else palette.surfaceAlt
                        val topRadius = if (index == 0) 24.dp else 0.dp
                        val bottomRadius = if (index == dayTracks.lastIndex) 24.dp else 0.dp
                        val checked = track.id in selectedIds
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp)
                                .clip(RoundedCornerShape(topStart = topRadius, topEnd = topRadius, bottomStart = bottomRadius, bottomEnd = bottomRadius))
                                .background(cardColor)
                                .combinedClickable(
                                    onClick = {
                                        if (editing) {
                                            selectedIds = if (checked) selectedIds - track.id else selectedIds + track.id
                                        } else {
                                            onTrackClick(track)
                                        }
                                    },
                                    onLongClick = if (editing) null else ({ onToggleFavorite(track.id, !track.isFavorite) }),
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 84.dp)
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (editing) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { isChecked ->
                                            selectedIds = if (isChecked) selectedIds + track.id else selectedIds - track.id
                                        },
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(58.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (palette.isLight) Color(0xFFE5E5EA) else Color(0xFF2B2B2E)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    when {
                                        thumbnailContent != null -> thumbnailContent(track)
                                        track.thumbnail != null -> Image(
                                            bitmap = track.thumbnail.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        else -> Icon(Icons.Default.Route, contentDescription = null, tint = palette.accent, modifier = Modifier.size(26.dp))
                                    }
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = track.title.ifBlank { track.typeLabel },
                                        color = palette.onSurface,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Route, contentDescription = null, tint = palette.onSurfaceSecondary, modifier = Modifier.size(13.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(track.distanceLabel, color = palette.onSurfaceSecondary, fontSize = 13.sp, maxLines = 1)
                                        Spacer(Modifier.width(10.dp))
                                        Icon(Icons.Default.Schedule, contentDescription = null, tint = palette.onSurfaceSecondary, modifier = Modifier.size(13.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(track.durationLabel, color = palette.onSurfaceSecondary, fontSize = 13.sp, maxLines = 1)
                                    }
                                }
                                if (track.isFavorite && !editing) {
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = "Favorite",
                                        tint = Color(0xFFFFB000),
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clickable { onToggleFavorite(track.id, false) }
                                            .padding(6.dp),
                                    )
                                }
                            }
                            if (index != dayTracks.lastIndex) {
                                HorizontalDivider(color = palette.divider, modifier = Modifier.padding(horizontal = 16.dp))
                            }
                        }
                    }
                }
            }
        }

        if (editing) {
            val allSelected = allFilteredIds.isNotEmpty() && selectedIds.containsAll(allFilteredIds)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(palette.surface)
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = {
                    selectedIds = if (allSelected) emptySet() else allFilteredIds
                }) {
                    Text(if (allSelected) deselectAllLabel else selectAllLabel, color = palette.onSurface, fontSize = 16.sp)
                }
                TextButton(onClick = { showDeleteConfirmation = true }, enabled = selectedIds.isNotEmpty()) {
                    Text(
                        text = if (selectedIds.isNotEmpty()) "$deleteLabel (${selectedIds.size})" else deleteLabel,
                        color = if (selectedIds.isNotEmpty()) palette.danger else palette.onSurfaceSecondary.copy(alpha = 0.45f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            containerColor = palette.surface,
            title = { Text(deleteLabel, color = palette.onSurface, fontWeight = FontWeight.Bold) },
            text = { Text(deleteConfirmMessage(selectedIds.size), color = palette.onSurfaceSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    val toDelete = selectedIds
                    showDeleteConfirmation = false
                    editing = false
                    selectedIds = emptySet()
                    onDeleteTracks(toDelete)
                }) {
                    Text(deleteLabel, color = palette.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text(cancelLabel, color = palette.onSurface)
                }
            },
        )
    }
}

@Composable
private fun TrackFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalSportPalette.current
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                when {
                    selected -> palette.accent
                    palette.isLight -> Color.Black.copy(alpha = 0.08f)
                    else -> Color.White.copy(alpha = 0.12f)
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else palette.onSurface.copy(alpha = 0.85f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
