package com.robining.games.sportui.map

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.R
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.theme.LocalSportPalette

/**
 * Configurable map engine option for [SportMapEnginePickerScreen].
 *
 * When [previewRes] is `0`, [SportMapEnginePickerScreen] automatically resolves the built-in
 * preview image for well-known engine IDs (`mapbox`, `openfreemap`, `osm`, `google`).
 */
data class SportMapEngineOption(
    val id: String,
    val title: String,
    val subtitle: String = "",
    @param:DrawableRes val previewRes: Int = 0,
    val locked: Boolean = false,
)

object SportMapEngineDefaults {
    @DrawableRes
    fun previewResFor(engineId: String): Int = when (engineId.lowercase()) {
        "mapbox" -> R.drawable.sportui_map_mapbox
        "openfreemap" -> R.drawable.sportui_map_openfreemap
        "osm", "openstreetmap" -> R.drawable.sportui_map_osm
        "google", "googlemap", "google_maps" -> R.drawable.sportui_map_google
        else -> 0
    }

    /** Ready-to-use localized engine options with built-in map preview cards. */
    @Composable
    fun builtInOptions(
        engineIds: List<String> = listOf("openfreemap", "osm", "mapbox", "google"),
        lockedIds: Set<String> = emptySet(),
    ): List<SportMapEngineOption> = engineIds.map { id ->
        when (id.lowercase()) {
            "mapbox" -> SportMapEngineOption(
                id = "mapbox",
                title = "Mapbox",
                subtitle = stringResource(R.string.sportui_map_engine_mapbox_desc),
                previewRes = R.drawable.sportui_map_mapbox,
                locked = id in lockedIds,
            )
            "openfreemap" -> SportMapEngineOption(
                id = "openfreemap",
                title = "OpenFreeMap",
                subtitle = stringResource(R.string.sportui_map_engine_openfreemap_desc),
                previewRes = R.drawable.sportui_map_openfreemap,
                locked = id in lockedIds,
            )
            "osm", "openstreetmap" -> SportMapEngineOption(
                id = "osm",
                title = "OpenStreetMap",
                subtitle = stringResource(R.string.sportui_map_engine_osm_desc),
                previewRes = R.drawable.sportui_map_osm,
                locked = id in lockedIds,
            )
            "google", "googlemap", "google_maps" -> SportMapEngineOption(
                id = "google",
                title = "Google Maps",
                subtitle = stringResource(R.string.sportui_map_engine_google_desc),
                previewRes = R.drawable.sportui_map_google,
                locked = id in lockedIds,
            )
            else -> SportMapEngineOption(id = id, title = id, locked = id in lockedIds)
        }
    }
}

/**
 * Map engine selection screen inspired by MyTracks' full-width preview card picker.
 * Includes built-in preview maps for Mapbox / OpenFreeMap / OSM / Google, supports custom
 * engines and lock badges, and adapts automatically to dark/light themes & system locale.
 *
 * Because the built-in preview images already carry engine branding and titles, text overlays
 * are hidden on preview cards by default ([showTextOverPreview] = `false`) and only shown as a
 * fallback when an option has no preview image.
 */
@Composable
fun SportMapEnginePickerScreen(
    options: List<SportMapEngineOption>,
    selectedId: String,
    onSelect: (SportMapEngineOption) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.sportui_map_engine_title),
    hapticFeedback: Boolean = true,
    selectedBorderColor: Color = Color(0xFF002FA7),
    showTextOverPreview: Boolean = false,
) {
    val palette = LocalSportPalette.current
    val haptic = LocalHapticFeedback.current
    val unselectedBorder = if (palette.isLight) Color.White else palette.divider

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassCircleButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.sportui_back),
                    tint = palette.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.onSurface,
            )
            Spacer(Modifier.width(44.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            options.forEach { option ->
                val selected = option.id == selectedId
                val resolvedPreview = if (option.previewRes != 0) option.previewRes else SportMapEngineDefaults.previewResFor(option.id)
                val showText = resolvedPreview == 0 || showTextOverPreview
                val shape = RoundedCornerShape(24.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f)
                        .clip(shape)
                        .background(if (palette.isLight) palette.surface else palette.surfaceAlt)
                        .border(
                            width = if (selected) 4.dp else 1.5.dp,
                            color = if (selected) selectedBorderColor else unselectedBorder,
                            shape = shape,
                        )
                        .clickable {
                            if (hapticFeedback) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelect(option)
                        },
                ) {
                    if (resolvedPreview != 0) {
                        Image(
                            painter = painterResource(resolvedPreview),
                            contentDescription = option.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (showTextOverPreview) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            0.50f to Color.Black.copy(alpha = 0.18f),
                                            1f to Color.Black.copy(alpha = 0.68f),
                                        ),
                                    ),
                            )
                        }
                    }

                    if (showText) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 64.dp, bottom = 14.dp),
                        ) {
                            Text(
                                text = option.title,
                                color = if (resolvedPreview != 0) Color.White else palette.onSurface,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (option.subtitle.isNotBlank()) {
                                Text(
                                    text = option.subtitle,
                                    color = if (resolvedPreview != 0) Color.White.copy(alpha = 0.85f) else palette.onSurfaceSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }

                    if (option.locked) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.50f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = "PRO", tint = Color.White, modifier = Modifier.size(13.dp))
                                Text("PRO", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else if (selected) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Selected",
                            tint = selectedBorderColor,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .size(26.dp)
                                .background(Color.White, CircleShape),
                        )
                    }
                }
            }
        }
    }
}
