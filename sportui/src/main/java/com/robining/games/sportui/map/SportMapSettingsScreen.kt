package com.robining.games.sportui.map

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.R
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.theme.LocalSportPalette

data class SportSettingChoice(
    val key: String,
    val label: String,
    val locked: Boolean = false,
)

sealed interface SportSettingEntry {
    data class SingleChoice(
        val id: String,
        val title: String,
        val selectedKey: String,
        val choices: List<SportSettingChoice>,
        val onSelect: (String) -> Unit,
        val onLockedSelect: ((String) -> Unit)? = null,
    ) : SportSettingEntry

    data class Toggle(
        val id: String,
        val title: String,
        val checked: Boolean,
        val onCheckedChange: (Boolean) -> Unit,
    ) : SportSettingEntry

    data class Action(
        val id: String,
        val title: String,
        val value: String = "",
        val onClick: () -> Unit,
    ) : SportSettingEntry
}

data class SportSettingSection(
    val entries: List<SportSettingEntry>,
)

/**
 * Full out-of-the-box state for [SportMapSettingsScreen], covering measurement units,
 * compass & coordinates, map appearance/source/OSM style, track defaults, and gauge ranges.
 */
data class SportMapSettingsState(
    val speedUnit: String = "kmh",
    val altitudeUnit: String = "m",
    val distanceUnit: String = "km",
    val compassMode: String = "magnetic",
    val coordinateFormat: String = "dms",
    val directionUnit: String = "degrees",
    val sunTimeStandard: String = "official",
    val mapStyle: String = "dark",
    val mapSource: String = "openfreemap",
    val osmStyle: String = "standard",
    val trafficEnabled: Boolean = false,
    val showTotalDistance: Boolean = false,
    val defaultTrackType: String = "6",
    val maxSpeedRange: Int = 300,
    val maxAltitudeRange: Int = 10000,
)

/**
 * Controls which built-in items and map sources appear in the out-of-the-box [SportMapSettingsScreen].
 */
data class SportMapSettingsConfig(
    val showSpeedUnit: Boolean = true,
    val showAltitudeUnit: Boolean = true,
    val showDistanceUnit: Boolean = true,
    val showCompassMode: Boolean = true,
    val showCoordinateFormat: Boolean = true,
    val showDirectionUnit: Boolean = true,
    val showSunTimeStandard: Boolean = true,
    val showMapStyle: Boolean = true,
    val showMapSource: Boolean = true,
    val showOsmStyle: Boolean = false,
    val showTraffic: Boolean = true,
    val showTotalDistance: Boolean = true,
    val showDefaultTrackType: Boolean = true,
    val defaultTrackTypeChoices: List<SportSettingChoice>? = null,
    val showMaxSpeedRange: Boolean = true,
    val showMaxAltitudeRange: Boolean = true,
    val availableMapSources: List<String> = listOf("mapbox", "openfreemap", "osm", "google"),
    val lockedMapSources: Set<String> = emptySet(),
)

/**
 * Ready-to-use complete Map Settings screen (3 sections, 15 configurable items) matching
 * Speedometer's full map & telemetry preferences, localized in 5 languages.
 *
 * Hosts can hide any item via [config], attach visual engine picker via [onOpenMapEnginePicker],
 * handle PRO-locked choices via [onLockedChoiceClick], or append [extraSections].
 */
@Composable
fun SportMapSettingsScreen(
    state: SportMapSettingsState,
    onStateChange: (SportMapSettingsState) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.sportui_map_settings_title),
    config: SportMapSettingsConfig = SportMapSettingsConfig(),
    initialSubPageId: String? = null,
    onOpenMapEnginePicker: (() -> Unit)? = null,
    onLockedChoiceClick: ((entryId: String, choiceKey: String) -> Unit)? = null,
    extraSections: List<SportSettingSection> = emptyList(),
    bottomBannerPadding: Dp = 0.dp,
) {
    val sections = buildDefaultMapSettingSections(
        state = state,
        onStateChange = onStateChange,
        config = config,
        onOpenMapEnginePicker = onOpenMapEnginePicker,
        onLockedChoiceClick = onLockedChoiceClick,
    ) + extraSections

    SportMapSettingsScreen(
        sections = sections,
        onBack = onBack,
        modifier = modifier,
        title = title,
        initialSubPageId = initialSubPageId,
        bottomBannerPadding = bottomBannerPadding,
    )
}

@Composable
private fun buildDefaultMapSettingSections(
    state: SportMapSettingsState,
    onStateChange: (SportMapSettingsState) -> Unit,
    config: SportMapSettingsConfig,
    onOpenMapEnginePicker: (() -> Unit)?,
    onLockedChoiceClick: ((entryId: String, choiceKey: String) -> Unit)?,
): List<SportSettingSection> {
    val mapSourceLabels = mapOf(
        "mapbox" to "Mapbox",
        "openfreemap" to "OpenFreeMap",
        "osm" to "OpenStreetMap",
        "google" to "Google Maps",
    )

    val section1 = buildList {
        if (config.showSpeedUnit) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "speed_unit",
                    title = stringResource(R.string.sportui_settings_speed_unit),
                    selectedKey = state.speedUnit,
                    choices = listOf(
                        SportSettingChoice("kmh", "km/h"),
                        SportSettingChoice("mph", "mph"),
                        SportSettingChoice("knot", "kn"),
                        SportSettingChoice("mps", "m/s"),
                    ),
                    onSelect = { onStateChange(state.copy(speedUnit = it)) },
                ),
            )
        }
        if (config.showAltitudeUnit) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "altitude_unit",
                    title = stringResource(R.string.sportui_settings_altitude_unit),
                    selectedKey = state.altitudeUnit,
                    choices = listOf(
                        SportSettingChoice("m", "m"),
                        SportSettingChoice("ft", "ft"),
                    ),
                    onSelect = { onStateChange(state.copy(altitudeUnit = it)) },
                ),
            )
        }
        if (config.showDistanceUnit) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "distance_unit",
                    title = stringResource(R.string.sportui_settings_distance_unit),
                    selectedKey = state.distanceUnit,
                    choices = listOf(
                        SportSettingChoice("km", "km"),
                        SportSettingChoice("mi", "mi"),
                        SportSettingChoice("nm", "nm"),
                        SportSettingChoice("ft", "ft"),
                        SportSettingChoice("m", "m"),
                    ),
                    onSelect = { onStateChange(state.copy(distanceUnit = it)) },
                ),
            )
        }
        if (config.showCompassMode) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "compass_mode",
                    title = stringResource(R.string.sportui_settings_compass_mode),
                    selectedKey = state.compassMode,
                    choices = listOf(
                        SportSettingChoice("magnetic", stringResource(R.string.sportui_compass_magnetic)),
                        SportSettingChoice("true", stringResource(R.string.sportui_compass_true)),
                    ),
                    onSelect = { onStateChange(state.copy(compassMode = it)) },
                ),
            )
        }
        if (config.showCoordinateFormat) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "coordinate_format",
                    title = stringResource(R.string.sportui_settings_coordinate_format),
                    selectedKey = state.coordinateFormat,
                    choices = listOf(
                        SportSettingChoice("dms", "DD°MM′SS.SSS″"),
                        SportSettingChoice("ddm", "DD°MM.MMMMM′"),
                        SportSettingChoice("decimal", "DD.DDDDDDD°"),
                        SportSettingChoice("utm", "UTM"),
                        SportSettingChoice("mgrs", "MGRS"),
                    ),
                    onSelect = { onStateChange(state.copy(coordinateFormat = it)) },
                ),
            )
        }
        if (config.showDirectionUnit) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "direction_unit",
                    title = stringResource(R.string.sportui_settings_direction_unit),
                    selectedKey = state.directionUnit,
                    choices = listOf(
                        SportSettingChoice("degrees", stringResource(R.string.sportui_direction_degrees)),
                        SportSettingChoice("mil", stringResource(R.string.sportui_direction_mil)),
                        SportSettingChoice("points", stringResource(R.string.sportui_direction_points)),
                    ),
                    onSelect = { onStateChange(state.copy(directionUnit = it)) },
                ),
            )
        }
        if (config.showSunTimeStandard) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "sun_time",
                    title = stringResource(R.string.sportui_settings_sun_time),
                    selectedKey = state.sunTimeStandard,
                    choices = listOf(
                        SportSettingChoice("official", stringResource(R.string.sportui_sun_official)),
                        SportSettingChoice("civil", stringResource(R.string.sportui_sun_civil)),
                        SportSettingChoice("nautical", stringResource(R.string.sportui_sun_nautical)),
                        SportSettingChoice("astronomical", stringResource(R.string.sportui_sun_astronomical)),
                    ),
                    onSelect = { onStateChange(state.copy(sunTimeStandard = it)) },
                ),
            )
        }
        if (config.showMapStyle) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "map_style",
                    title = stringResource(R.string.sportui_settings_map_style),
                    selectedKey = state.mapStyle,
                    choices = listOf(
                        SportSettingChoice("system", stringResource(R.string.sportui_map_style_system)),
                        SportSettingChoice("light", stringResource(R.string.sportui_map_style_light)),
                        SportSettingChoice("dark", stringResource(R.string.sportui_map_style_dark)),
                    ),
                    onSelect = { onStateChange(state.copy(mapStyle = it)) },
                ),
            )
        }
        if (config.showMapSource) {
            if (onOpenMapEnginePicker != null) {
                add(
                    SportSettingEntry.Action(
                        id = "map_source",
                        title = stringResource(R.string.sportui_settings_map_source),
                        value = mapSourceLabels[state.mapSource] ?: state.mapSource,
                        onClick = onOpenMapEnginePicker,
                    ),
                )
            } else {
                add(
                    SportSettingEntry.SingleChoice(
                        id = "map_source",
                        title = stringResource(R.string.sportui_settings_map_source),
                        selectedKey = state.mapSource,
                        choices = config.availableMapSources.map { id ->
                            SportSettingChoice(
                                key = id,
                                label = mapSourceLabels[id] ?: id,
                                locked = id in config.lockedMapSources,
                            )
                        },
                        onSelect = { onStateChange(state.copy(mapSource = it)) },
                        onLockedSelect = { key -> onLockedChoiceClick?.invoke("map_source", key) },
                    ),
                )
            }
        }
        if (config.showOsmStyle) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "osm_style",
                    title = stringResource(R.string.sportui_settings_osm_style),
                    selectedKey = "standard",
                    choices = listOf(
                        SportSettingChoice("standard", stringResource(R.string.sportui_osm_style_standard)),
                    ),
                    onSelect = { onStateChange(state.copy(osmStyle = "standard")) },
                ),
            )
        }
        if (config.showTraffic) {
            add(
                SportSettingEntry.Toggle(
                    id = "traffic",
                    title = stringResource(R.string.sportui_settings_traffic),
                    checked = state.trafficEnabled,
                    onCheckedChange = { onStateChange(state.copy(trafficEnabled = it)) },
                ),
            )
        }
    }

    val section2 = buildList {
        if (config.showTotalDistance) {
            add(
                SportSettingEntry.Toggle(
                    id = "show_total_distance",
                    title = stringResource(R.string.sportui_settings_show_total_distance),
                    checked = state.showTotalDistance,
                    onCheckedChange = { onStateChange(state.copy(showTotalDistance = it)) },
                ),
            )
        }
        if (config.showDefaultTrackType) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "default_track_type",
                    title = stringResource(R.string.sportui_settings_default_track_type),
                    selectedKey = state.defaultTrackType,
                    choices = config.defaultTrackTypeChoices ?: listOf(
                        SportSettingChoice("6", stringResource(R.string.sportui_track_type_motorcycle)),
                        SportSettingChoice("7", stringResource(R.string.sportui_track_type_car)),
                        SportSettingChoice("5", stringResource(R.string.sportui_track_type_bike)),
                        SportSettingChoice("0", stringResource(R.string.sportui_track_type_walk)),
                        SportSettingChoice("1", stringResource(R.string.sportui_track_type_run)),
                        SportSettingChoice("2", stringResource(R.string.sportui_track_type_hiking)),
                        SportSettingChoice("3", stringResource(R.string.sportui_track_type_climb)),
                        SportSettingChoice("4", stringResource(R.string.sportui_track_type_ski)),
                        SportSettingChoice("8", stringResource(R.string.sportui_track_type_boat)),
                        SportSettingChoice("9", stringResource(R.string.sportui_track_type_airplane)),
                    ),
                    onSelect = { onStateChange(state.copy(defaultTrackType = it)) },
                ),
            )
        }
    }

    val section3 = buildList {
        if (config.showMaxSpeedRange) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "max_speed_range",
                    title = stringResource(R.string.sportui_settings_max_speed_range),
                    selectedKey = state.maxSpeedRange.toString(),
                    choices = listOf("100", "160", "200", "300", "400", "500").map { SportSettingChoice(it, it) },
                    onSelect = { key -> key.toIntOrNull()?.let { onStateChange(state.copy(maxSpeedRange = it)) } },
                ),
            )
        }
        if (config.showMaxAltitudeRange) {
            add(
                SportSettingEntry.SingleChoice(
                    id = "max_altitude_range",
                    title = stringResource(R.string.sportui_settings_max_altitude_range),
                    selectedKey = state.maxAltitudeRange.toString(),
                    choices = listOf("1000", "3000", "5000", "8848", "10000").map { SportSettingChoice(it, it) },
                    onSelect = { key -> key.toIntOrNull()?.let { onStateChange(state.copy(maxAltitudeRange = it)) } },
                ),
            )
        }
    }

    return listOf(section1, section2, section3)
        .filter { it.isNotEmpty() }
        .map { SportSettingSection(it) }
}

/**
 * Modular, data-driven map & measurement settings screen with built-in single-choice sub-pages.
 * Hosts compose whichever sections/entries their app needs (units, compass, coordinates, map style/source, ranges).
 */
@Composable
fun SportMapSettingsScreen(
    sections: List<SportSettingSection>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.sportui_map_settings_title),
    initialSubPageId: String? = null,
    bottomBannerPadding: Dp = 0.dp,
) {
    val palette = LocalSportPalette.current
    val navPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPadding = 40.dp + maxOf(bottomBannerPadding, navPadding)
    var activeSubPageId by remember(initialSubPageId) { mutableStateOf(initialSubPageId) }

    val activeSubPage = remember(sections, activeSubPageId) {
        if (activeSubPageId == null) null
        else sections.asSequence()
            .flatMap { it.entries.asSequence() }
            .filterIsInstance<SportSettingEntry.SingleChoice>()
            .firstOrNull { it.id == activeSubPageId }
    }

    val navigateBack: () -> Unit = {
        if (activeSubPage != null && activeSubPageId != initialSubPageId) {
            activeSubPageId = initialSubPageId
        } else {
            onBack()
        }
    }
    BackHandler(onBack = navigateBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        ) {
            GlassCircleButton(onClick = navigateBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.sportui_back),
                    tint = palette.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = activeSubPage?.title ?: title,
                modifier = Modifier.padding(top = 12.dp),
                color = palette.onSurface,
                fontSize = 34.sp,
                lineHeight = 42.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        if (activeSubPage == null) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                sections.filter { it.entries.isNotEmpty() }.forEachIndexed { secIdx, section ->
                    item(key = "section-$secIdx") {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(28.dp))
                                .background(palette.surface),
                        ) {
                            section.entries.forEachIndexed { idx, entry ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 20.dp),
                                        color = palette.divider,
                                    )
                                }
                                when (entry) {
                                    is SportSettingEntry.SingleChoice -> {
                                        val selectedLabel = entry.choices
                                            .firstOrNull { it.key == entry.selectedKey }
                                            ?.label
                                            .orEmpty()
                                        SettingNavRow(
                                            label = entry.title,
                                            value = selectedLabel,
                                            onClick = { activeSubPageId = entry.id },
                                        )
                                    }
                                    is SportSettingEntry.Action -> {
                                        SettingNavRow(
                                            label = entry.title,
                                            value = entry.value,
                                            onClick = entry.onClick,
                                        )
                                    }
                                    is SportSettingEntry.Toggle -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(58.dp)
                                                .padding(horizontal = 20.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(entry.title, color = palette.onSurface, fontSize = 17.sp)
                                            Switch(
                                                checked = entry.checked,
                                                onCheckedChange = entry.onCheckedChange,
                                                colors = SwitchDefaults.colors(
                                                    checkedThumbColor = Color.White,
                                                    checkedTrackColor = palette.positive,
                                                    uncheckedThumbColor = Color.White,
                                                    uncheckedTrackColor = if (palette.isLight) Color(0xFFE5E5EA) else Color(0xFF3A3A3C),
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = bottomPadding),
            ) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(28.dp))
                            .background(palette.surface),
                    ) {
                        activeSubPage.choices.forEachIndexed { idx, choice ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    color = palette.divider,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(58.dp)
                                    .clickable {
                                        if (choice.locked) {
                                            activeSubPage.onLockedSelect?.invoke(choice.key)
                                        } else {
                                            activeSubPage.onSelect(choice.key)
                                        }
                                    }
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = choice.label,
                                    color = palette.onSurface,
                                    fontSize = 17.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                when {
                                    choice.locked -> {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = "Locked",
                                            tint = palette.onSurfaceSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    choice.key == activeSubPage.selectedKey -> {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Selected",
                                            tint = palette.accent,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingNavRow(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    val palette = LocalSportPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = palette.onSurface, fontSize = 17.sp, modifier = Modifier.weight(1f))
        if (value.isNotBlank()) {
            Text(
                text = value,
                color = palette.onSurfaceSecondary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End,
            )
            Spacer(Modifier.width(6.dp))
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = palette.onSurfaceSecondary,
            modifier = Modifier.size(20.dp),
        )
    }
}
