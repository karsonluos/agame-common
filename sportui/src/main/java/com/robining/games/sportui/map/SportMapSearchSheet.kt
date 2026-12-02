package com.robining.games.sportui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.map.MapCoordinate
import com.robining.games.sportui.format.SportUnitFormatter
import com.robining.games.sportui.theme.LocalSportPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Locale

data class SportSearchPlace(
    val title: String,
    val subtitle: String,
    val coordinate: MapCoordinate,
    val tag: String? = null,
)

data class SportMapSearchConfig(
    val enableCoordinateParsing: Boolean = true,
    val minQueryLength: Int = 2,
    val debounceMillis: Long = 350L,
    val autoFocus: Boolean = true,
    val showClearButton: Boolean = true,
)

data class SportMapSearchLabels(
    val title: String = "Search",
    val cancel: String = "Cancel",
    val placeholder: String = "Search place or enter coordinates",
    val clearContentDescription: String = "Clear",
    val coordinateResultTitle: String = "Go to Coordinates",
    val coordinatePickName: String = "Coordinates",
    val emptyHint: String = "Enter a place name or latitude, longitude",
    val noResultsHint: String = "No matching places found",
    val unavailableHint: String = "Search is temporarily unavailable",
)

/**
 * Configurable place & coordinate search bottom sheet.
 * Automatically parses typed decimal / N-S-E-W coordinate pairs and delegates
 * keyword queries to the host's [onSearch] provider (Geocoder, Mapbox, Google, etc.).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SportMapSearchSheet(
    onDismiss: () -> Unit,
    onSearch: suspend (String) -> List<SportSearchPlace>,
    onPick: (SportSearchPlace) -> Unit,
    modifier: Modifier = Modifier,
    config: SportMapSearchConfig = SportMapSearchConfig(),
    labels: SportMapSearchLabels = com.robining.games.sportui.i18n.sportMapSearchLabels(),
    trailingHeader: (@Composable () -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusRequester = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SportSearchPlace>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val parsedCoordinate = remember(query, config.enableCoordinateParsing) {
        if (config.enableCoordinateParsing) SportUnitFormatter.parseCoordinate(query) else null
    }

    LaunchedEffect(query, parsedCoordinate) {
        results = emptyList()
        error = null
        loading = false
        val trimmed = query.trim()
        if (trimmed.length < config.minQueryLength || parsedCoordinate != null) return@LaunchedEffect
        delay(config.debounceMillis)
        loading = true
        try {
            results = onSearch(trimmed)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = labels.unavailableHint
        } finally {
            loading = false
        }
    }

    LaunchedEffect(config.autoFocus) {
        if (config.autoFocus) focusRequester.requestFocus()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.background,
        contentColor = palette.onSurface,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 8.dp),
            ) {
                com.robining.games.sportui.glass.GlassCircleButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Cancel,
                        contentDescription = labels.cancel,
                        tint = palette.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = labels.title,
                    modifier = Modifier.align(Alignment.Center),
                    color = palette.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (trailingHeader != null) {
                    Box(Modifier.align(Alignment.CenterEnd)) { trailingHeader() }
                }
            }

            SportSearchInputBar(
                value = query,
                onValueChange = { query = it },
                placeholder = labels.placeholder,
                showClearButton = config.showClearButton,
                clearContentDescription = labels.clearContentDescription,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .focusRequester(focusRequester),
            )

            Spacer(Modifier.height(10.dp))

            when {
                parsedCoordinate != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surface),
                    ) {
                        SearchPlaceRow(
                            icon = Icons.Default.MyLocation,
                            title = labels.coordinateResultTitle,
                            subtitle = String.format(
                                Locale.US,
                                "%.6f, %.6f",
                                parsedCoordinate.latitude,
                                parsedCoordinate.longitude,
                            ),
                            isLast = true,
                        ) {
                            onPick(
                                SportSearchPlace(
                                    title = labels.coordinatePickName,
                                    subtitle = "",
                                    coordinate = parsedCoordinate,
                                ),
                            )
                        }
                    }
                }

                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = palette.accent)
                    }
                }

                results.isNotEmpty() -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .weight(1f, fill = false)
                            .imePadding()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surface),
                    ) {
                        itemsIndexed(results) { index, place ->
                            SearchPlaceRow(
                                icon = Icons.Default.LocationOn,
                                title = place.title,
                                subtitle = place.subtitle,
                                isLast = index == results.lastIndex,
                            ) {
                                onPick(place)
                            }
                        }
                    }
                }

                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = error ?: if (query.isBlank()) labels.emptyHint else labels.noResultsHint,
                            modifier = Modifier.padding(horizontal = 36.dp),
                            color = palette.onSurfaceSecondary,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SportSearchInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    showClearButton: Boolean,
    clearContentDescription: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSportPalette.current
    Row(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(50))
            .background(palette.surface)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Search, null, tint = palette.onSurfaceSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, color = palette.onSurfaceSecondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 15.sp, color = palette.onSurface),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (showClearButton && value.isNotEmpty()) {
            Icon(
                imageVector = Icons.Default.Cancel,
                contentDescription = clearContentDescription,
                tint = palette.onSurfaceSecondary,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onValueChange("") },
            )
        }
    }
}

@Composable
private fun SearchPlaceRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isLast: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalSportPalette.current
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = palette.onSurfaceSecondary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = palette.onSurface, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(subtitle, color = palette.onSurfaceSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (!isLast) {
            HorizontalDivider(Modifier.padding(start = 46.dp), thickness = 0.5.dp, color = palette.divider)
        }
    }
}
