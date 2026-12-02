package com.robining.games.sportui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.theme.LocalSportPalette

enum class SportPermissionUiStatus {
    CHECKING,
    ON,
    OFF,
    NEEDS_SETTINGS,
}

/**
 * Built-in permission module types that hosts can mix and match in [SportPermissionSettingsScreen].
 */
enum class SportPermissionKind {
    LOCATION,
    BACKGROUND_LOCATION,
    NOTIFICATION,
    CAMERA,
    ACTIVITY_RECOGNITION,
    CUSTOM,
}

data class SportPermissionItem(
    val kind: SportPermissionKind,
    val title: String,
    val description: String,
    val icon: ImageVector = defaultPermissionIcon(kind),
    /** Optional custom status evaluator for [SportPermissionKind.CUSTOM] or host overrides. */
    val statusEvaluator: ((Context) -> SportPermissionUiStatus)? = null,
    /** Optional custom click handler; defaults to opening app or location settings. */
    val onClick: ((Context) -> Unit)? = null,
)

data class SportPermissionGroup(
    val title: String,
    val items: List<SportPermissionItem>,
)

object SportPermissionHelper {
    fun evaluateStatus(context: Context, kind: SportPermissionKind): SportPermissionUiStatus = when (kind) {
        SportPermissionKind.LOCATION -> {
            val granted = isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
                isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION)
            when {
                !granted -> SportPermissionUiStatus.OFF
                !isLocationServiceEnabled(context) -> SportPermissionUiStatus.NEEDS_SETTINGS
                else -> SportPermissionUiStatus.ON
            }
        }
        SportPermissionKind.BACKGROUND_LOCATION -> {
            val fgGranted = isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
                isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (!fgGranted) {
                SportPermissionUiStatus.NEEDS_SETTINGS
            } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                SportPermissionUiStatus.ON
            } else if (isGranted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
                SportPermissionUiStatus.ON
            } else {
                SportPermissionUiStatus.OFF
            }
        }
        SportPermissionKind.NOTIFICATION -> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                SportPermissionUiStatus.ON
            } else if (isGranted(context, Manifest.permission.POST_NOTIFICATIONS)) {
                SportPermissionUiStatus.ON
            } else {
                SportPermissionUiStatus.OFF
            }
        }
        SportPermissionKind.CAMERA -> {
            if (isGranted(context, Manifest.permission.CAMERA)) SportPermissionUiStatus.ON
            else SportPermissionUiStatus.OFF
        }
        SportPermissionKind.ACTIVITY_RECOGNITION -> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                SportPermissionUiStatus.ON
            } else if (isGranted(context, Manifest.permission.ACTIVITY_RECOGNITION)) {
                SportPermissionUiStatus.ON
            } else {
                SportPermissionUiStatus.OFF
            }
        }
        SportPermissionKind.CUSTOM -> SportPermissionUiStatus.OFF
    }

    fun isLocationServiceEnabled(context: Context): Boolean {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            manager.isLocationEnabled
        } else {
            runCatching {
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }.getOrDefault(false)
        }
    }

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openLocationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

private fun defaultPermissionIcon(kind: SportPermissionKind): ImageVector = when (kind) {
    SportPermissionKind.LOCATION -> Icons.Default.LocationOn
    SportPermissionKind.BACKGROUND_LOCATION -> Icons.Default.MyLocation
    SportPermissionKind.NOTIFICATION -> Icons.Default.Notifications
    SportPermissionKind.CAMERA -> Icons.Default.CameraAlt
    SportPermissionKind.ACTIVITY_RECOGNITION -> Icons.Default.DirectionsRun
    SportPermissionKind.CUSTOM -> Icons.Default.LocationOn
}

/**
 * Configurable permission management screen that automatically refreshes statuses on `ON_RESUME`
 * and adapts to both dark and light [LocalSportPalette].
 */
@Composable
fun SportPermissionSettingsScreen(
    groups: List<SportPermissionGroup>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_permissions_title),
    introText: String? = null,
    footnoteText: String? = null,
    statusLabels: Map<SportPermissionUiStatus, String> = com.robining.games.sportui.i18n.sportPermissionStatusLabels(),
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val palette = LocalSportPalette.current
    val bottomPadding = 40.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val cardColor = if (palette.isLight) palette.surface else palette.surfaceAlt

    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
        ) {
            GlassCircleButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = palette.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = title,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                color = palette.onSurface,
                fontSize = 34.sp,
                lineHeight = 42.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, top = 20.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!introText.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(cardColor)
                        .padding(16.dp),
                ) {
                    Text(
                        text = introText,
                        color = palette.onSurfaceSecondary,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                    )
                }
            }

            groups.filter { it.items.isNotEmpty() }.forEach { group ->
                if (group.title.isNotBlank()) {
                    Text(
                        text = group.title,
                        color = palette.onSurfaceSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(cardColor)
                        .padding(vertical = 4.dp),
                ) {
                    group.items.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = palette.divider,
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(start = 54.dp),
                            )
                        }
                        val status = remember(context, item, resumeTick) {
                            item.statusEvaluator?.invoke(context)
                                ?: SportPermissionHelper.evaluateStatus(context, item.kind)
                        }
                        val statusText = statusLabels[status]
                            ?: DEFAULT_PERMISSION_STATUS_LABELS[status].orEmpty()
                        val statusColor = when (status) {
                            SportPermissionUiStatus.ON -> palette.positive
                            SportPermissionUiStatus.NEEDS_SETTINGS -> palette.warning
                            SportPermissionUiStatus.CHECKING,
                            SportPermissionUiStatus.OFF,
                            -> palette.onSurfaceSecondary
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (item.onClick != null) {
                                        item.onClick.invoke(context)
                                    } else if (item.kind == SportPermissionKind.LOCATION &&
                                        status == SportPermissionUiStatus.NEEDS_SETTINGS
                                    ) {
                                        SportPermissionHelper.openLocationSettings(context)
                                    } else {
                                        SportPermissionHelper.openAppSettings(context)
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = null,
                                tint = palette.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 14.dp),
                            ) {
                                Text(
                                    text = item.title,
                                    color = palette.onSurface,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (item.description.isNotBlank()) {
                                    Text(
                                        text = item.description,
                                        color = palette.onSurfaceSecondary,
                                        fontSize = 12.sp,
                                        lineHeight = 18.sp,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                            Text(
                                text = statusText,
                                color = statusColor,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = palette.onSurfaceSecondary,
                                modifier = Modifier
                                    .size(20.dp)
                                    .padding(start = 4.dp),
                            )
                        }
                    }
                }
            }

            if (!footnoteText.isNullOrBlank()) {
                Text(
                    text = footnoteText,
                    color = palette.onSurfaceSecondary.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }
}

private val DEFAULT_PERMISSION_STATUS_LABELS: Map<SportPermissionUiStatus, String> = mapOf(
    SportPermissionUiStatus.CHECKING to "Checking",
    SportPermissionUiStatus.ON to "On",
    SportPermissionUiStatus.OFF to "Off",
    SportPermissionUiStatus.NEEDS_SETTINGS to "Settings",
)
