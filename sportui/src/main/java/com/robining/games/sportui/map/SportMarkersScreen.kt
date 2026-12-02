package com.robining.games.sportui.map

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.map.MapCoordinate
import com.robining.games.sportui.format.SportAltitudeUnit
import com.robining.games.sportui.format.SportCoordinateFormat
import com.robining.games.sportui.format.SportUnitFormatter
import com.robining.games.sportui.theme.LocalSportPalette

data class SportMarkerItem(
    val id: Long,
    val name: String,
    val coordinate: MapCoordinate,
    val altitudeMeters: Double? = null,
    val categoryId: String = "",
    val categoryLabel: String = "",
    val groupLabel: String = "",
    val timeLabel: String = "",
    val address: String = "",
    val description: String = "",
    val isStarred: Boolean = false,
    val hasPhotos: Boolean = false,
)

data class SportMarkerCategoryFilter(
    val id: String,
    val label: String,
)

data class SportMarkersConfig(
    val coordinateFormat: SportCoordinateFormat = SportCoordinateFormat.DMS,
    val altitudeUnit: SportAltitudeUnit = SportAltitudeUnit.METERS,
    val enableSearch: Boolean = true,
    val enableCategoryChips: Boolean = true,
    val enableStarredFilter: Boolean = true,
    val enableBatchDelete: Boolean = true,
    val enableExport: Boolean = true,
)

data class SportMarkersLabels(
    val title: String = "Markers",
    val searchPlaceholder: String = "Search markers",
    val clearContentDescription: String = "Clear",
    val allFilter: String = "All",
    val starredFilter: String = "Starred",
    val emptyText: String = "No markers yet",
    val cancel: String = "Cancel",
    val delete: String = "Delete",
    val deleteConfirmTitle: String = "Delete Markers",
    val deleteConfirmMessage: (Int) -> String = { count -> "Delete $count selected marker(s)?" },
    val selectedCountLabel: (Int) -> String = { count -> "$count selected" },
    val groupCountLabel: (Int) -> String = { count -> "$count" },
)

private const val FILTER_ALL = "__all__"
private const val FILTER_STARRED = "__starred__"

/**
 * Configurable saved markers / waypoints list screen with search, category & starred
 * chips, date-grouped rounded cards, batch selection & deletion, and export action.
 */
@Composable
fun SportMarkersScreen(
    markers: List<SportMarkerItem>,
    onMarkerClick: (SportMarkerItem) -> Unit,
    modifier: Modifier = Modifier,
    categories: List<SportMarkerCategoryFilter> = emptyList(),
    config: SportMarkersConfig = SportMarkersConfig(),
    labels: SportMarkersLabels = com.robining.games.sportui.i18n.sportMarkersLabels(),
    bottomInset: Dp = 0.dp,
    onDeleteMarkers: ((Set<Long>) -> Unit)? = null,
    onExport: (() -> Unit)? = null,
    thumbnailContent: (@Composable (SportMarkerItem) -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilterId by remember { mutableStateOf(FILTER_ALL) }
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }
    var confirmDelete by remember { mutableStateOf(false) }

    BackHandler(enabled = selecting && !confirmDelete) {
        selecting = false
        selectedIds = emptySet()
    }

    val filtered = remember(markers, searchQuery, selectedFilterId) {
        val q = searchQuery.trim()
        markers.filter { item ->
            val matchesSearch = q.isEmpty() ||
                item.name.contains(q, ignoreCase = true) ||
                item.description.contains(q, ignoreCase = true) ||
                item.address.contains(q, ignoreCase = true)
            val matchesFilter = when (selectedFilterId) {
                FILTER_ALL -> true
                FILTER_STARRED -> item.isStarred
                else -> item.categoryId == selectedFilterId
            }
            matchesSearch && matchesFilter
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        if (selecting) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { selecting = false; selectedIds = emptySet() }) {
                    Text(labels.cancel)
                }
                Text(
                    text = labels.selectedCountLabel(selectedIds.size),
                    modifier = Modifier.weight(1f),
                    color = palette.onSurfaceSecondary,
                    fontSize = 14.sp,
                )
                TextButton(
                    onClick = { confirmDelete = true },
                    enabled = selectedIds.isNotEmpty(),
                ) {
                    Text(
                        labels.delete,
                        color = if (selectedIds.isEmpty()) palette.onSurfaceSecondary else Color(0xFFFF3B30),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = labels.title,
                    modifier = Modifier.weight(1f),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.onSurface,
                )
                if (config.enableBatchDelete && onDeleteMarkers != null && markers.isNotEmpty()) {
                    com.robining.games.sportui.glass.GlassCircleButton(onClick = { selecting = true }) {
                        Icon(Icons.Default.DeleteOutline, labels.delete, tint = palette.onSurface, modifier = Modifier.size(20.dp))
                    }
                }
                if (config.enableExport && onExport != null) {
                    com.robining.games.sportui.glass.GlassCircleButton(onClick = onExport) {
                        Icon(Icons.Default.IosShare, null, tint = palette.onSurface, modifier = Modifier.size(20.dp))
                    }
                }
            }
            if (config.enableSearch) {
                SportSearchInputBar(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = labels.searchPlaceholder,
                    showClearButton = true,
                    clearContentDescription = labels.clearContentDescription,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }

        if (config.enableCategoryChips) {
            val chipItems = buildList {
                add(SportMarkerCategoryFilter(FILTER_ALL, labels.allFilter))
                if (config.enableStarredFilter) {
                    add(SportMarkerCategoryFilter(FILTER_STARRED, labels.starredFilter))
                }
                addAll(categories)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                chipItems.forEach { chip ->
                    val isSelected = selectedFilterId == chip.id
                    val count = when (chip.id) {
                        FILTER_ALL, FILTER_STARRED -> 0
                        else -> markers.count { it.categoryId == chip.id }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (isSelected) palette.accent else palette.surface)
                            .clickable { selectedFilterId = chip.id }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = if (count > 0) "${chip.label} · $count" else chip.label,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) palette.onAccent else palette.onSurface,
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomInset + 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = labels.emptyText,
                    modifier = Modifier.padding(horizontal = 40.dp),
                    color = palette.onSurfaceSecondary,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            val grouped = remember(filtered) { filtered.groupBy { it.groupLabel } }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomInset + 16.dp),
            ) {
                grouped.forEach { (groupTitle, items) ->
                    if (groupTitle.isNotBlank()) {
                        item(key = "header-$groupTitle") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(groupTitle, color = palette.onSurfaceSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text(labels.groupCountLabel(items.size), color = palette.onSurfaceSecondary, fontSize = 14.sp)
                            }
                        }
                    }
                    itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                        SportMarkerRowCard(
                            item = item,
                            config = config,
                            selecting = selecting,
                            selected = item.id in selectedIds,
                            isFirst = index == 0,
                            isLast = index == items.lastIndex,
                            thumbnailContent = thumbnailContent,
                        ) {
                            if (selecting) {
                                selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                            } else {
                                onMarkerClick(item)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete && onDeleteMarkers != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = palette.surface,
            title = { Text(labels.deleteConfirmTitle, color = palette.onSurface) },
            text = { Text(labels.deleteConfirmMessage(selectedIds.size), color = palette.onSurfaceSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteMarkers(selectedIds)
                        selectedIds = emptySet()
                        selecting = false
                        confirmDelete = false
                    },
                ) {
                    Text(labels.delete, color = Color(0xFFFF3B30))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(labels.cancel) }
            },
        )
    }
}

@Composable
private fun SportMarkerRowCard(
    item: SportMarkerItem,
    config: SportMarkersConfig,
    selecting: Boolean,
    selected: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    thumbnailContent: (@Composable (SportMarkerItem) -> Unit)?,
    onClick: () -> Unit,
) {
    val palette = LocalSportPalette.current
    val shape = RoundedCornerShape(
        topStart = if (isFirst) 16.dp else 0.dp,
        topEnd = if (isFirst) 16.dp else 0.dp,
        bottomStart = if (isLast) 16.dp else 0.dp,
        bottomEnd = if (isLast) 16.dp else 0.dp,
    )
    val coordText = SportUnitFormatter.formatCoordinate(
        item.coordinate.latitude,
        item.coordinate.longitude,
        config.coordinateFormat,
    )
    val altText = item.altitudeMeters?.let { SportUnitFormatter.formatAltitude(it, config.altitudeUnit) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (thumbnailContent != null) {
                thumbnailContent(item)
            } else {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Place, null, tint = palette.accent, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.name,
                        modifier = Modifier.weight(1f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = palette.onSurface,
                    )
                    if (item.isStarred) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Filled.Star, null, tint = Color(0xFFFFB800), modifier = Modifier.size(16.dp))
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val meta = buildString {
                        append(coordText)
                        if (altText != null) append(" · ").append(altText)
                    }
                    Text(
                        text = meta,
                        modifier = Modifier.weight(1f),
                        fontSize = 12.sp,
                        color = palette.onSurfaceSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.hasPhotos) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Outlined.PhotoLibrary, null, tint = palette.onSurfaceSecondary, modifier = Modifier.size(14.dp))
                    }
                    if (item.timeLabel.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Text(item.timeLabel, fontSize = 12.sp, color = palette.onSurfaceSecondary, maxLines = 1)
                    }
                }
            }
            if (selecting) {
                Spacer(Modifier.width(8.dp))
                Checkbox(checked = selected, onCheckedChange = { onClick() }, modifier = Modifier.size(32.dp))
            }
        }
        if (!isLast) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                thickness = 0.5.dp,
                color = palette.divider,
            )
        }
    }
}
