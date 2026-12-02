package cn.karsonluos.agame.common

import android.view.Window
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.map.MapAppearance
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapRoutePoint
import com.robining.games.map.MapStyleSpec
import com.robining.games.osmmap.OsmMapStyles
import com.robining.games.osmmap.OsmTileSources
import com.robining.games.sportui.about.SportAboutActionItem
import com.robining.games.sportui.about.SportAboutConfig
import com.robining.games.sportui.about.SportAboutScreen
import com.robining.games.sportui.checkin.SportCheckInScreen
import com.robining.games.sportui.checkin.SportCheckInStat
import com.robining.games.sportui.dialog.SportGlassBottomSheet
import com.robining.games.sportui.dialog.SportGlassDialog
import com.robining.games.sportui.dialog.SportGlassPopupMenu
import com.robining.games.sportui.dialog.SportPermissionDialog
import com.robining.games.sportui.dialog.SportPermissionDisclosureItem
import com.robining.games.sportui.dialog.SportPopupAction
import com.robining.games.sportui.dialog.SportSheetAction
import com.robining.games.sportui.format.SportCoordinateFormat
import com.robining.games.sportui.format.SportUnitFormatter
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.map.SportAltitudeQueryConfig
import com.robining.games.sportui.map.SportAltitudeQueryScreen
import com.robining.games.sportui.map.SportGuideLocation
import com.robining.games.sportui.map.SportGuideMenuAction
import com.robining.games.sportui.map.SportGuideTarget
import com.robining.games.sportui.map.SportMapEngineOption
import com.robining.games.sportui.map.SportMapEnginePickerScreen
import com.robining.games.sportui.map.SportMapMetric
import com.robining.games.sportui.map.SportMapScreen
import com.robining.games.sportui.map.SportMapSearchSheet
import com.robining.games.sportui.map.SportMapSettingsConfig
import com.robining.games.sportui.map.SportMapSettingsScreen
import com.robining.games.sportui.map.SportMapSettingsState
import com.robining.games.sportui.map.SportMapUiState
import com.robining.games.sportui.map.SportMarkerCategoryFilter
import com.robining.games.sportui.map.SportMarkerGuideScreen
import com.robining.games.sportui.map.SportMarkerItem
import com.robining.games.sportui.map.SportMarkersScreen
import com.robining.games.sportui.map.SportOfflineMapScreen
import com.robining.games.sportui.map.SportSearchPlace
import com.robining.games.sportui.picker.SportAgePickerSheet
import com.robining.games.sportui.picker.SportDateWheelPickerSheet
import com.robining.games.sportui.picker.SportWheelColumn
import com.robining.games.sportui.picker.SportWheelPickerPopup
import com.robining.games.sportui.settings.SportPermissionGroup
import com.robining.games.sportui.settings.SportPermissionItem
import com.robining.games.sportui.settings.SportPermissionKind
import com.robining.games.sportui.settings.SportPermissionSettingsScreen
import com.robining.games.sportui.telemetry.SportAccelerationCard
import com.robining.games.sportui.telemetry.SportCompassRulerCard
import com.robining.games.sportui.telemetry.SportGForceCard
import com.robining.games.sportui.telemetry.SportGForceState
import com.robining.games.sportui.telemetry.SportInclinometerCard
import com.robining.games.sportui.telemetry.SportMusicCard
import com.robining.games.sportui.telemetry.SportMusicState
import com.robining.games.sportui.telemetry.SportTrendChartCard
import com.robining.games.sportui.theme.LocalSportPalette
import com.robining.games.sportui.theme.SportUiTheme
import com.robining.games.sportui.theme.sportHazeSource
import com.robining.games.sportui.tracks.SportExportFormatOption
import com.robining.games.sportui.tracks.SportRecordActionSheet
import com.robining.games.sportui.tracks.SportReplaySample
import com.robining.games.sportui.tracks.SportRetraceLocation
import com.robining.games.sportui.tracks.SportRetracePoint
import com.robining.games.sportui.tracks.SportTrackChartSection
import com.robining.games.sportui.tracks.SportTrackDetailScreen
import com.robining.games.sportui.tracks.SportTrackDetailState
import com.robining.games.sportui.tracks.SportTrackExportScreen
import com.robining.games.sportui.tracks.SportTrackMetricItem
import com.robining.games.sportui.tracks.SportTrackReplayConfig
import com.robining.games.sportui.tracks.SportTrackReplayScreen
import com.robining.games.sportui.tracks.SportTrackRetraceScreen
import com.robining.games.sportui.tracks.SportTrackSummary
import com.robining.games.sportui.tracks.SportTracksScreen
import com.robining.games.sportui.voice.SportVoiceDistanceScreen
import kotlinx.coroutines.delay

private enum class DemoDestination {
    HOME,
    TELEMETRY,
    MAP_MAIN,
    MAP_SETTINGS,
    MAP_ENGINE_PICKER,
    OFFLINE_MAP,
    ALTITUDE_QUERY,
    MARKERS_LIST,
    MARKER_GUIDE,
    TRACKS_LIST,
    TRACK_DETAIL,
    TRACK_REPLAY,
    TRACK_RETRACE,
    TRACK_EXPORT,
    VOICE_DISTANCE,
    PERMISSIONS,
    ABOUT,
    CHECK_IN,
}

@Composable
fun SportUiDemoApp(
    window: Window,
    integrationReport: String,
) {
    val context = LocalContext.current
    var darkTheme by remember { mutableStateOf(true) }
    var destination by remember { mutableStateOf(DemoDestination.HOME) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showRecordSheet by remember { mutableStateOf(false) }

    // Dialog & Picker demo states
    var showHeaderPopup by remember { mutableStateOf(false) }
    var showBottomSheetDemo by remember { mutableStateOf(false) }
    var showCenterDialogDemo by remember { mutableStateOf(false) }
    var showPermissionDialogDemo by remember { mutableStateOf(false) }
    var showDatePickerDemo by remember { mutableStateOf(false) }
    var showAgePickerDemo by remember { mutableStateOf(false) }
    var showWheelPopupDemo by remember { mutableStateOf(false) }
    var pickedDate by remember { mutableStateOf(Triple(1996, 8, 18)) }
    var pickedAge by remember { mutableIntStateOf(28) }

    // Shared interactive demo state
    var mapSettings by remember { mutableStateOf(SportMapSettingsState(mapSource = "openfreemap", mapStyle = "dark")) }
    var mapSettingsReturnTo by remember { mutableStateOf(DemoDestination.HOME) }
    var enginePickerReturnTo by remember { mutableStateOf(DemoDestination.HOME) }
    val selectedEngineId = mapSettings.mapSource
    var voiceOption by remember { mutableIntStateOf(1) }
    var voiceProgress by remember { mutableDoubleStateOf(0.42) }
    var isRecording by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var demoTracks by remember { mutableStateOf(sampleTracks()) }
    var demoMarkers by remember { mutableStateOf(sampleMarkers()) }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val effectiveMapDark = when (mapSettings.mapStyle) {
        "light" -> false
        "dark" -> true
        else -> darkTheme
    }
    val demoMapStyle = remember(selectedEngineId, mapSettings.osmStyle, effectiveMapDark) {
        if (selectedEngineId == "osm") {
            OsmMapStyles.styleSpec(context, OsmTileSources.KEY_OSM_STANDARD, darkTheme = effectiveMapDark)
        } else {
            MapStyleSpec.Standard(if (effectiveMapDark) MapAppearance.DARK else MapAppearance.LIGHT, darkTheme = effectiveMapDark)
        }
    }

    val homeListState = rememberLazyListState()

    SportUiTheme(darkTheme = darkTheme) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize().sportHazeSource()) {
                when (destination) {
                    DemoDestination.HOME -> DemoHomeScreen(
                        listState = homeListState,
                        darkTheme = darkTheme,
                        selectedEngineId = selectedEngineId,
                        pickedDate = pickedDate,
                        pickedAge = pickedAge,
                        integrationReport = integrationReport,
                        onToggleTheme = { darkTheme = it },
                        onNavigate = {
                            if (it == DemoDestination.MAP_SETTINGS) mapSettingsReturnTo = DemoDestination.HOME
                            if (it == DemoDestination.MAP_ENGINE_PICKER) enginePickerReturnTo = DemoDestination.HOME
                            destination = it
                        },
                        onOpenHeaderPopup = { showHeaderPopup = true },
                        onOpenSearchSheet = { showSearchSheet = true },
                        onOpenRecordSheet = { showRecordSheet = true },
                        onOpenBottomSheetDemo = { showBottomSheetDemo = true },
                        onOpenCenterDialogDemo = { showCenterDialogDemo = true },
                        onOpenPermissionDialogDemo = { showPermissionDialogDemo = true },
                        onOpenDatePickerDemo = { showDatePickerDemo = true },
                        onOpenAgePickerDemo = { showAgePickerDemo = true },
                        onOpenWheelPopupDemo = { showWheelPopupDemo = true },
                    )

            DemoDestination.TELEMETRY -> TelemetryGalleryDemoScreen(
                onBack = { destination = DemoDestination.HOME },
                onToast = ::toast,
            )

            DemoDestination.MAP_MAIN -> {
                BackHandler { destination = DemoDestination.HOME }
                val coordFmt = when (mapSettings.coordinateFormat) {
                    "ddm" -> SportCoordinateFormat.DDM
                    "decimal" -> SportCoordinateFormat.DECIMAL
                    "utm" -> SportCoordinateFormat.UTM
                    "mgrs" -> SportCoordinateFormat.MGRS
                    else -> SportCoordinateFormat.DMS
                }
                val speedUnitLabel = when (mapSettings.speedUnit) {
                    "mph" -> "mph"
                    "knot" -> "kn"
                    "mps" -> "m/s"
                    else -> "km/h"
                }
                SportMapScreen(
                    state = SportMapUiState(
                        currentCoordinate = MapCoordinate(39.908823, 116.397470, 52.0),
                        headingDegrees = 42f,
                        headingAvailable = true,
                        headingLabel = "42° NE",
                        isRecording = isRecording,
                        isPaused = isPaused,
                        metrics = listOf(
                            SportMapMetric("SPEED", "36.4", speedUnitLabel),
                            SportMapMetric("DIST", "12.8", mapSettings.distanceUnit),
                            SportMapMetric("ALT", "52", mapSettings.altitudeUnit),
                        ),
                        coordinateLabel = SportUnitFormatter.formatCoordinate(39.908823, 116.397470, coordFmt),
                        sunTimesLabel = "↑ 06:18   ↓ 18:42",
                    ),
                    style = demoMapStyle,
                    adapterId = selectedEngineId,
                    trafficEnabled = mapSettings.trafficEnabled,
                    onStartRecording = { isRecording = true; isPaused = false; toast("Started recording") },
                    onPauseRecording = { isPaused = true; toast("Paused") },
                    onResumeRecording = { isPaused = false; toast("Resumed") },
                    onStopRecording = { isRecording = false; isPaused = false; toast("Finished recording") },
                    onOpenTracks = { destination = DemoDestination.TRACKS_LIST },
                    onOpenSettings = {
                        mapSettingsReturnTo = DemoDestination.MAP_MAIN
                        destination = DemoDestination.MAP_SETTINGS
                    },
                    onLayerClick = {
                        enginePickerReturnTo = DemoDestination.MAP_MAIN
                        destination = DemoDestination.MAP_ENGINE_PICKER
                    },
                    overlayContent = {
                        GlassCircleButton(
                            onClick = { destination = DemoDestination.HOME },
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .navigationBarsPadding()
                                .padding(start = 16.dp, bottom = 24.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = LocalSportPalette.current.onSurface)
                        }
                    },
                )
            }

            DemoDestination.MAP_SETTINGS -> SportMapSettingsScreen(
                state = mapSettings,
                onStateChange = { updated ->
                    mapSettings = updated
                    when (updated.mapStyle) {
                        "light" -> darkTheme = false
                        "dark" -> darkTheme = true
                    }
                },
                config = SportMapSettingsConfig(lockedMapSources = setOf("google")),
                onOpenMapEnginePicker = {
                    enginePickerReturnTo = DemoDestination.MAP_SETTINGS
                    destination = DemoDestination.MAP_ENGINE_PICKER
                },
                onLockedChoiceClick = { _, key -> toast("$key 为 PRO 锁演示项") },
                onBack = { destination = mapSettingsReturnTo },
            )

            DemoDestination.MAP_ENGINE_PICKER -> SportMapEnginePickerScreen(
                options = com.robining.games.sportui.map.SportMapEngineDefaults.builtInOptions(
                    lockedIds = setOf("google"),
                ),
                selectedId = selectedEngineId,
                onSelect = { option ->
                    if (option.locked) {
                        toast("${option.title} 为 PRO 锁演示项")
                    } else {
                        mapSettings = mapSettings.copy(mapSource = option.id)
                        toast("已切换到 ${option.title}")
                    }
                },
                onBack = { destination = enginePickerReturnTo },
            )

            DemoDestination.OFFLINE_MAP -> SportOfflineMapScreen(
                style = OsmMapStyles.styleSpec(context, OsmTileSources.KEY_OSM_STANDARD, darkTheme = darkTheme),
                source = OsmTileSources.OSM_STANDARD,
                adapterId = "osm",
                initialCenter = MapCoordinate(39.908823, 116.397470),
                onSwitchSourceClick = { destination = DemoDestination.MAP_ENGINE_PICKER },
                onDownloadFinished = { toast("离线地图包下载完成") },
                onBack = { destination = DemoDestination.HOME },
            )

            DemoDestination.ALTITUDE_QUERY -> SportAltitudeQueryScreen(
                currentLocation = MapCoordinate(39.908823, 116.397470),
                adapterId = selectedEngineId,
                mapStyle = demoMapStyle,
                config = SportAltitudeQueryConfig(
                    coordinateFormat = SportCoordinateFormat.UTM,
                    showUpgradeMenuItem = true,
                ),
                onQueryAltitude = { coord ->
                    delay(450L)
                    48.5 + (coord.latitude - 39.9) * 120.0
                },
                onUpgradeClick = { toast("点击了高级版升级入口") },
                onBack = { destination = DemoDestination.HOME },
            )

            DemoDestination.MARKERS_LIST -> {
                BackHandler { destination = DemoDestination.HOME }
                SportMarkersScreen(
                    markers = demoMarkers,
                    categories = listOf(
                        SportMarkerCategoryFilter("peak", "山峰"),
                        SportMarkerCategoryFilter("camp", "营地"),
                        SportMarkerCategoryFilter("water", "补给点"),
                    ),
                    onMarkerClick = { marker ->
                        toast("打开标记点: ${marker.name}")
                        destination = DemoDestination.MARKER_GUIDE
                    },
                    onDeleteMarkers = { ids ->
                        demoMarkers = demoMarkers.filterNot { it.id in ids }
                        toast("已删除 ${ids.size} 个标记点")
                    },
                    onExport = { destination = DemoDestination.TRACK_EXPORT },
                )
            }

            DemoDestination.MARKER_GUIDE -> SportMarkerGuideScreen(
                target = SportGuideTarget(
                    id = "peak-1",
                    name = "香炉峰观景台",
                    coordinate = MapCoordinate(39.9912, 116.1886),
                    altitudeMeters = 557.0,
                ),
                currentLocation = SportGuideLocation(
                    coordinate = MapCoordinate(39.9850, 116.1920),
                    altitudeMeters = 285.0,
                    speedMetersPerSecond = 1.6,
                    headingDegrees = 335.0,
                ),
                adapterId = selectedEngineId,
                mapStyle = demoMapStyle,
                menuActions = listOf(
                    SportGuideMenuAction("copy", "复制坐标") { toast("坐标已复制") },
                    SportGuideMenuAction("nav", "外部导航 App") { toast("拉起外部导航") },
                ),
                onBack = { destination = DemoDestination.HOME },
            )

            DemoDestination.TRACKS_LIST -> SportTracksScreen(
                tracks = demoTracks,
                onTrackClick = { destination = DemoDestination.TRACK_DETAIL },
                onToggleFavorite = { id, fav ->
                    demoTracks = demoTracks.map { if (it.id == id) it.copy(isFavorite = fav) else it }
                },
                onDeleteTracks = { ids ->
                    demoTracks = demoTracks.filterNot { it.id in ids }
                    toast("已删除 ${ids.size} 条行程")
                },
                onBack = { destination = DemoDestination.HOME },
            )

            DemoDestination.TRACK_DETAIL -> SportTrackDetailScreen(
                state = sampleTrackDetailState(),
                adapterId = selectedEngineId,
                mapStyle = demoMapStyle,
                onShareClick = { toast("触发分享") },
                onMapClick = { destination = DemoDestination.TRACK_REPLAY },
                onExportClick = { destination = DemoDestination.TRACK_EXPORT },
                onDeleteClick = { toast("触发删除"); destination = DemoDestination.HOME },
                onBack = { destination = DemoDestination.HOME },
            )

            DemoDestination.TRACK_REPLAY -> SportTrackReplayScreen(
                trackId = 101L,
                title = "奥森公园晨跑 10K",
                samples = sampleReplaySamples(),
                adapterId = selectedEngineId,
                baseMapStyle = demoMapStyle,
                config = SportTrackReplayConfig(followCursorDuringPlayback = false),
                onAddMarkerAtSample = { sample ->
                    toast("在点 (${String.format("%.4f", sample.coordinate.latitude)}) 添加标记")
                },
                onShare = { toast("分享当前轨迹画面") },
                onClose = { destination = DemoDestination.HOME },
            )

            DemoDestination.TRACK_RETRACE -> SportTrackRetraceScreen(
                points = sampleReplaySamples().map {
                    SportRetracePoint(it.coordinate, it.timestampMillis, it.startsSegment)
                },
                currentLocation = SportRetraceLocation(
                    coordinate = MapCoordinate(40.0155, 116.3935),
                    speedMetersPerSecond = 2.8,
                ),
                adapterId = selectedEngineId,
                mapStyle = demoMapStyle,
                onClose = { destination = DemoDestination.HOME },
            )

            DemoDestination.TRACK_EXPORT -> SportTrackExportScreen(
                formats = listOf(
                    SportExportFormatOption("csv", "CSV", "csv", "通用表格数据"),
                    SportExportFormatOption("nmea", "NMEA", "nmea", "原始定位报文"),
                    SportExportFormatOption("gpx", "GPX", "gpx", "标准户外轨迹格式"),
                    SportExportFormatOption("gpx_garmin", "GPX (Garmin Basecamp)", "gpx", locked = true),
                    SportExportFormatOption("kml", "KML / Google Earth", "kml", locked = true),
                ),
                onSelectFormat = { toast("开始导出 ${it.title} (.${it.fileExtension})") },
                onLockedFormatClick = { toast("${it.title} 需要高级版") },
                onBack = { destination = DemoDestination.HOME },
            )

            DemoDestination.VOICE_DISTANCE -> SportVoiceDistanceScreen(
                options = listOf(0, 1, 2, 5, 10),
                selectedOption = voiceOption,
                unitLabel = "km",
                announcedDistance = voiceProgress,
                onSelectOption = { voiceOption = it },
                onReset = { voiceProgress = 0.0; toast("播报进度已重置") },
                onBack = { destination = DemoDestination.HOME },
            )

            DemoDestination.PERMISSIONS -> SportPermissionSettingsScreen(
                title = "权限设置",
                introText = "可按宿主 App 需求自由组合定位、后台定位、通知、相机与运动识别权限模块。",
                groups = listOf(
                    SportPermissionGroup(
                        title = "核心定位",
                        items = listOf(
                            SportPermissionItem(SportPermissionKind.LOCATION, "位置信息", "用于记录实时速度与运动轨迹"),
                            SportPermissionItem(SportPermissionKind.BACKGROUND_LOCATION, "后台定位", "锁屏后保持轨迹不中断"),
                        ),
                    ),
                    SportPermissionGroup(
                        title = "功能扩展",
                        items = listOf(
                            SportPermissionItem(SportPermissionKind.NOTIFICATION, "通知权限", "显示运动前台通知与语音提醒"),
                            SportPermissionItem(SportPermissionKind.CAMERA, "相机权限", "用于水印拍照打卡"),
                            SportPermissionItem(SportPermissionKind.ACTIVITY_RECOGNITION, "健身运动", "辅助步数与运动状态识别"),
                        ),
                    ),
                ),
                onBack = { destination = DemoDestination.HOME },
            )

            DemoDestination.ABOUT -> SportAboutScreen(
                config = SportAboutConfig(
                    title = "关于",
                    appName = "agame-common SportUI Demo",
                    versionLabel = "v2.1.0",
                    appIconRes = R.mipmap.ic_launcher,
                    items = listOf(
                        SportAboutActionItem.douyin(
                            context = context,
                            title = "关注妙至科技（抖音）",
                            douyinProfileUri = "snssdk1128://user/profile/747265663708784",
                            notInstalledMessage = "未安装抖音",
                        ),
                        SportAboutActionItem.contact(context, "联系我们", "https://miaozhi-ai.github.io"),
                        SportAboutActionItem.about(context, "关于妙至", "https://miaozhi-ai.github.io"),
                        SportAboutActionItem.recommend("更多应用推荐") { toast("打开更多推荐") },
                        SportAboutActionItem.privacy(context, "隐私政策", "https://miaozhi-ai.github.io/aboutus/privacy.html"),
                        SportAboutActionItem.terms(context, "服务条款", "https://miaozhi-ai.github.io/aboutus/terms.html"),
                    ),
                    icpLicenseText = "蜀ICP备示范号-1",
                    nonChinaFooterText = "CHENGDU MIAOZHI TECHNOLOGY CO., LTD.",
                    showIcpOnlyInMainlandChina = false,
                    onLogoClick = { toast("Logo 点击事件（可用于 dev 调试入口）") },
                ),
                onBack = { destination = DemoDestination.HOME },
            )

            DemoDestination.CHECK_IN -> SportCheckInScreen(
                window = window,
                title = "MORNING RIDE",
                dateTimeLabel = "2026-12-02  08:30",
                stats = listOf(
                    SportCheckInStat("DIST", "18.6", "km"),
                    SportCheckInStat("TIME", "48'12\""),
                    SportCheckInStat("AVG", "23.1", "km/h"),
                ),
                coordinateLabel = SportUnitFormatter.formatCoordinate(39.908823, 116.397470, SportCoordinateFormat.DMS),
                addressLabel = "北京市朝阳区奥林匹克森林公园",
                location = MapCoordinate(39.908823, 116.397470),
                mapAdapterId = selectedEngineId,
                mapStyle = demoMapStyle,
                onTitleChanged = { toast("标题已更新: $it") },
                onPermissionDenied = { toast("未授予相机权限") },
                onCameraError = { toast("相机异常: ${it.localizedMessage}") },
                onClose = { destination = DemoDestination.HOME },
                onShareBitmap = { bmp ->
                    toast("已截取打卡海报 ${bmp.width}×${bmp.height}")
                    bmp.recycle()
                },
            )
                }
            }

            SportGlassPopupMenu(
                expanded = showHeaderPopup,
                onDismissRequest = { showHeaderPopup = false },
                inWindowOverlay = true,
                items = listOf(
                    SportPopupAction("theme", if (darkTheme) "切换浅色主题" else "切换深色主题", Icons.Default.LightMode) {
                        darkTheme = !darkTheme
                    },
                    SportPopupAction("engine", "切换地图引擎", Icons.Default.Layers) {
                        destination = DemoDestination.MAP_ENGINE_PICKER
                    },
                    SportPopupAction("pro", "高级功能演示（带锁）", Icons.Default.Security, locked = true) {
                        toast("触发了 PRO 锁项")
                    },
                    SportPopupAction("reset", "重置演示状态", Icons.Default.Warning, destructive = true) {
                        toast("已重置")
                    },
                ),
            )

        if (showSearchSheet) {
            SportMapSearchSheet(
                onDismiss = { showSearchSheet = false },
                onSearch = { query ->
                    delay(300L)
                    listOf(
                        SportSearchPlace("奥林匹克森林公园", "北京市朝阳区科荟路33号", MapCoordinate(40.0150, 116.3925)),
                        SportSearchPlace("香山公园", "北京市海淀区买卖街40号", MapCoordinate(39.9912, 116.1886)),
                        SportSearchPlace("搜索示例: $query", "模拟返回地点", MapCoordinate(39.9088, 116.3975)),
                    )
                },
                onPick = { place ->
                    showSearchSheet = false
                    toast("已选中: ${place.title} (${String.format("%.4f, %.4f", place.coordinate.latitude, place.coordinate.longitude)})")
                },
            )
        }

        if (showRecordSheet) {
            SportRecordActionSheet(
                isPaused = isPaused,
                onDismiss = { showRecordSheet = false },
                onPauseRecording = { isPaused = true; toast("已暂停记录") },
                onResumeRecording = { isPaused = false; toast("已继续记录") },
                onStopRecording = { isRecording = false; isPaused = false; toast("已结束记录") },
            )
        }

        if (showBottomSheetDemo) {
            SportGlassBottomSheet(
                onDismissRequest = { showBottomSheetDemo = false },
                title = "底部玻璃弹窗",
                subtitle = "支持动态操作行 + 任意自定义内容槽",
                actions = listOf(
                    SportSheetAction("export", "导出 GPX 轨迹", "兼容户外手表与地图软件", Icons.Default.Share) {
                        toast("点击了导出 GPX")
                    },
                    SportSheetAction("retrace", "开启循迹返航", "沿原轨迹引导返回起点", Icons.Default.Navigation) {
                        destination = DemoDestination.TRACK_RETRACE
                    },
                    SportSheetAction("delete", "删除当前记录", icon = Icons.Default.Warning, destructive = true) {
                        toast("点击了删除")
                    },
                ),
            )
        }

        if (showCenterDialogDemo) {
            SportGlassDialog(
                onDismissRequest = { showCenterDialogDemo = false },
                title = "确认清除离线缓存？",
                message = "清除后已下载的离线瓦片将释放约 128 MB 空间，不会影响历史轨迹记录。",
                icon = Icons.Default.Warning,
                confirmLabel = "确认清除",
                dismissLabel = "取消",
                destructiveConfirm = true,
                onConfirm = { toast("已确认清除缓存") },
            )
        }

        if (showPermissionDialogDemo) {
            SportPermissionDialog(
                title = "开启运动记录所需权限",
                subtitle = "一次合并说明多个权限用途，方便宿主合规披露并集中引导授权。",
                permissions = listOf(
                    SportPermissionDisclosureItem(Icons.Default.LocationOn, "精确位置", "实时计算速度、里程与运动轨迹", "必需"),
                    SportPermissionDisclosureItem(Icons.Default.MyLocation, "后台定位", "熄屏或切后台时保持轨迹连贯不中断", "推荐"),
                    SportPermissionDisclosureItem(Icons.Default.Notifications, "通知权限", "展示常驻运动状态栏与里程语音提醒"),
                    SportPermissionDisclosureItem(Icons.Default.CameraAlt, "相机权限", "用于拍摄带 GPS 水印的打卡照片", "按需"),
                ),
                confirmLabel = "同意并继续",
                dismissLabel = "暂不开启",
                privacyLinkText = "查看《隐私政策》",
                onPrivacyClick = { toast("打开隐私政策") },
                onConfirm = { toast("开始请求系统权限") },
                onDismiss = { showPermissionDialogDemo = false },
            )
        }

        if (showDatePickerDemo) {
            SportDateWheelPickerSheet(
                initialYear = pickedDate.first,
                initialMonth = pickedDate.second,
                initialDay = pickedDate.third,
                title = "选择出生日期",
                cancelLabel = "取消",
                confirmLabel = "完成",
                onDismiss = { showDatePickerDemo = false },
                onConfirm = { y, m, d ->
                    pickedDate = Triple(y, m, d)
                    toast("已选择 $y-$m-$d")
                },
            )
        }

        if (showAgePickerDemo) {
            SportAgePickerSheet(
                initialAge = pickedAge,
                title = "选择年龄",
                cancelLabel = "取消",
                confirmLabel = "完成",
                onDismiss = { showAgePickerDemo = false },
                onConfirm = { age ->
                    pickedAge = age
                    toast("已选择 $age 岁")
                },
            )
        }

        if (showWheelPopupDemo) {
            val heights = (140..210).map { "$it cm" }
            val weights = (40..130).map { "$it kg" }
            SportWheelPickerPopup(
                title = "身高 / 体重（居中玻璃弹窗）",
                columns = listOf(
                    SportWheelColumn("height", heights, initialIndex = 35),
                    SportWheelColumn("weight", weights, initialIndex = 28),
                ),
                cancelLabel = "取消",
                confirmLabel = "确定",
                onDismiss = { showWheelPopupDemo = false },
                onConfirm = { idx ->
                    val h = heights.getOrElse(idx.getOrElse(0) { 0 }) { "" }
                    val w = weights.getOrElse(idx.getOrElse(1) { 0 }) { "" }
                    toast("已选择 $h · $w")
                },
            )
        }
        }
    }
}

@Composable
private fun DemoHomeScreen(
    listState: LazyListState,
    darkTheme: Boolean,
    selectedEngineId: String,
    pickedDate: Triple<Int, Int, Int>,
    pickedAge: Int,
    integrationReport: String,
    onToggleTheme: (Boolean) -> Unit,
    onNavigate: (DemoDestination) -> Unit,
    onOpenHeaderPopup: () -> Unit,
    onOpenSearchSheet: () -> Unit,
    onOpenRecordSheet: () -> Unit,
    onOpenBottomSheetDemo: () -> Unit,
    onOpenCenterDialogDemo: () -> Unit,
    onOpenPermissionDialogDemo: () -> Unit,
    onOpenDatePickerDemo: () -> Unit,
    onOpenAgePickerDemo: () -> Unit,
    onOpenWheelPopupDemo: () -> Unit,
) {
    val palette = LocalSportPalette.current
    var showSdkReport by remember { mutableStateOf(false) }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "SportUI 模块演示",
                        color = palette.onSurface,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "当前引擎: $selectedEngineId · 支持深浅色实时切换",
                        color = palette.onSurfaceSecondary,
                        fontSize = 12.sp,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = if (darkTheme) Icons.Default.DarkMode else Icons.Default.LightMode,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Switch(checked = darkTheme, onCheckedChange = onToggleTheme)
                    GlassCircleButton(onClick = onOpenHeaderPopup, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.MoreVert, "Popup Menu", tint = palette.onSurface, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        item {
            DemoGroupCard(
                title = "通用玻璃弹窗与选择器",
                items = listOf(
                    DemoRowItem(Icons.Default.ViewAgenda, "SportGlassBottomSheet", "底部玻璃弹窗（支持动态操作行与自定义槽）", onOpenBottomSheetDemo),
                    DemoRowItem(Icons.Default.MoreVert, "SportGlassPopupMenu", "右上角液态玻璃 Popup 菜单（点击右上角 ⋮ 也可预览）", onOpenHeaderPopup),
                    DemoRowItem(Icons.Default.Warning, "SportGlassDialog", "居中液态玻璃弹窗（支持图标/内容槽/警示按钮）", onOpenCenterDialogDemo),
                    DemoRowItem(Icons.Default.Security, "SportPermissionDialog", "权限披露弹窗（支持合并多个权限集中说明）", onOpenPermissionDialogDemo),
                    DemoRowItem(
                        Icons.Default.CalendarMonth,
                        "SportDateWheelPickerSheet",
                        "年月日滚轮选择器（当前: ${pickedDate.first}-${pickedDate.second}-${pickedDate.third}）",
                        onOpenDatePickerDemo,
                    ),
                    DemoRowItem(
                        Icons.Default.Cake,
                        "SportAgePickerSheet",
                        "年龄滚轮选择器（当前: $pickedAge 岁）",
                        onOpenAgePickerDemo,
                    ),
                    DemoRowItem(Icons.Default.Tune, "SportWheelPickerPopup", "居中多列滚轮玻璃弹窗（身高/体重示例）", onOpenWheelPopupDemo),
                ),
            )
        }

        item {
            DemoGroupCard(
                title = "仪表盘与遥测组件",
                items = listOf(
                    DemoRowItem(Icons.Default.Speed, "遥测组件画廊", "G-Force / 方向卡尺 / 俯仰角 / 加速度 / 音乐 / 趋势图") {
                        onNavigate(DemoDestination.TELEMETRY)
                    },
                ),
            )
        }

        item {
            DemoGroupCard(
                title = "地图与位置能力",
                items = listOf(
                    DemoRowItem(Icons.Default.Map, "SportMapScreen", "液态玻璃主地图 + 浮层 + 录制控制") {
                        onNavigate(DemoDestination.MAP_MAIN)
                    },
                    DemoRowItem(Icons.Default.Settings, "SportMapSettingsScreen", "可配置地图与单位设置页") {
                        onNavigate(DemoDestination.MAP_SETTINGS)
                    },
                    DemoRowItem(Icons.Default.Layers, "SportMapEnginePickerScreen", "多引擎卡片选择页（含 PRO 锁）") {
                        onNavigate(DemoDestination.MAP_ENGINE_PICKER)
                    },
                    DemoRowItem(Icons.Default.Download, "SportOfflineMapScreen", "离线地图框选下载（OSM MBTiles）") {
                        onNavigate(DemoDestination.OFFLINE_MAP)
                    },
                    DemoRowItem(Icons.Default.Terrain, "SportAltitudeQueryScreen", "海拔查询（选点 / 输入坐标 / UTM）") {
                        onNavigate(DemoDestination.ALTITUDE_QUERY)
                    },
                    DemoRowItem(Icons.Default.Search, "SportMapSearchSheet", "地点搜索与坐标解析底部弹窗") {
                        onOpenSearchSheet()
                    },
                    DemoRowItem(Icons.Default.Place, "SportMarkersScreen", "收藏点列表（筛选 / 分组 / 批量删除）") {
                        onNavigate(DemoDestination.MARKERS_LIST)
                    },
                    DemoRowItem(Icons.Default.Navigation, "SportMarkerGuideScreen", "目标方向引导（罗盘箭头 + 连续箭头线）") {
                        onNavigate(DemoDestination.MARKER_GUIDE)
                    },
                ),
            )
        }

        item {
            DemoGroupCard(
                title = "行程与轨迹能力",
                items = listOf(
                    DemoRowItem(Icons.Default.Route, "SportTracksScreen", "行程列表（搜索 / 胶囊筛选 / 标星 / 多选删除）") {
                        onNavigate(DemoDestination.TRACKS_LIST)
                    },
                    DemoRowItem(Icons.Default.Explore, "SportTrackDetailScreen", "行程详情（路线卡 + 2×3 指标 + 折线图）") {
                        onNavigate(DemoDestination.TRACK_DETAIL)
                    },
                    DemoRowItem(Icons.Default.PlayArrow, "SportTrackReplayScreen", "三模式回放工作台（自动回放 / 逐点 / 三轴图表）") {
                        onNavigate(DemoDestination.TRACK_REPLAY)
                    },
                    DemoRowItem(Icons.Default.Navigation, "SportTrackRetraceScreen", "循迹返航（回起点 / 去终点 + ETA）") {
                        onNavigate(DemoDestination.TRACK_RETRACE)
                    },
                    DemoRowItem(Icons.Default.Share, "SportTrackExportScreen", "多格式轨迹导出（CSV / NMEA / GPX / KML）") {
                        onNavigate(DemoDestination.TRACK_EXPORT)
                    },
                    DemoRowItem(Icons.Default.PlayArrow, "SportRecordActionSheet", "录制暂停/继续/结束弹窗") {
                        onOpenRecordSheet()
                    },
                ),
            )
        }

        item {
            DemoGroupCard(
                title = "语音、权限、关于与打卡",
                items = listOf(
                    DemoRowItem(Icons.Default.RecordVoiceOver, "SportVoiceDistanceScreen", "语音距离播报与进度重置") {
                        onNavigate(DemoDestination.VOICE_DISTANCE)
                    },
                    DemoRowItem(Icons.Default.Security, "SportPermissionSettingsScreen", "可配置权限管理中心") {
                        onNavigate(DemoDestination.PERMISSIONS)
                    },
                    DemoRowItem(Icons.Default.Info, "SportAboutScreen", "抖音版关于页 + 真实图标 + 备案号") {
                        onNavigate(DemoDestination.ABOUT)
                    },
                    DemoRowItem(Icons.Default.CameraAlt, "SportCheckInScreen", "内置 4 张默认背景图 + 拍照 / 地图打卡") {
                        onNavigate(DemoDestination.CHECK_IN)
                    },
                ),
            )
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.surface)
                    .clickable { showSdkReport = !showSdkReport }
                    .padding(16.dp),
            ) {
                Text(
                    text = if (showSdkReport) "SDK 集成自检报告（点击收起）" else "SDK 集成自检报告（点击展开）",
                    color = palette.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (showSdkReport) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = integrationReport.trimEnd(),
                        color = palette.onSurfaceSecondary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

private data class DemoRowItem(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val onClick: () -> Unit,
)

@Composable
private fun DemoGroupCard(
    title: String,
    items: List<DemoRowItem>,
) {
    val palette = LocalSportPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            color = palette.onSurfaceSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 6.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(palette.surface),
        ) {
            items.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        thickness = 0.5.dp,
                        color = palette.divider,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = item.onClick)
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(item.icon, null, tint = palette.accent, modifier = Modifier.size(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, color = palette.onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(item.subtitle, color = palette.onSurfaceSecondary, fontSize = 12.sp)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = palette.onSurfaceSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun TelemetryGalleryDemoScreen(
    onBack: () -> Unit,
    onToast: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val palette = LocalSportPalette.current
    var heading by remember { mutableFloatStateOf(42f) }
    var speed by remember { mutableFloatStateOf(68f) }
    var pitch by remember { mutableFloatStateOf(12f) }
    var roll by remember { mutableFloatStateOf(-6f) }
    var gX by remember { mutableFloatStateOf(0.35f) }
    var gY by remember { mutableFloatStateOf(0.45f) }
    var proLocked by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            GlassCircleButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = palette.onSurface)
            }
            Text("遥测组件画廊", color = palette.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("PRO锁", color = palette.onSurfaceSecondary, fontSize = 12.sp)
                Switch(checked = proLocked, onCheckedChange = { proLocked = it })
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SportCompassRulerCard(
                headingDegrees = heading,
                value = speed.toDouble(),
                unit = "km/h",
                range = 180,
            )

            SportGForceCard(
                state = SportGForceState(
                    displayX = gX,
                    displayY = gY,
                    curMagnitude = kotlin.math.hypot(gX.toDouble(), gY.toDouble()).toFloat(),
                    maxMagnitude = 1.18f,
                    trailPoints = listOf(0.1f to 0.1f, 0.2f to 0.28f, gX to gY),
                ),
                locked = proLocked,
                onResetMax = { onToast("已重置最大 G 值") },
                onLockedClick = { onToast("点击了 PRO 锁定 G-Force 卡片") },
            )

            SportInclinometerCard(
                pitchDeg = pitch,
                rollDeg = roll,
                locked = proLocked,
                onLockedClick = { onToast("点击了 PRO 锁定俯仰角卡片") },
            )

            SportAccelerationCard(
                currentAccelerationMps2 = 2.45f,
                peakAccelerationMps2 = 4.82f,
                peakDecelerationMps2 = 6.15f,
                zeroToSixtySeconds = 3.24,
                zeroToHundredSeconds = 6.85,
                quarterMileSeconds = 14.32,
            )

            SportTrendChartCard(
                samples = listOf(12f, 24f, 38f, 52f, 47f, 65f, 78f, speed, 60f, 72f),
                onExpand = { onToast("点击展开趋势图") },
            )

            SportMusicCard(
                state = SportMusicState(
                    title = "Midnight City",
                    artist = "M83",
                    isPlaying = playing,
                    positionMs = 95_000L,
                    durationMs = 243_000L,
                ),
                onPrevious = { onToast("上一曲") },
                onPlayToggle = { playing = !playing },
                onNext = { onToast("下一曲") },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surface)
                    .padding(14.dp),
            ) {
                Text("实时模拟滑块", color = palette.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("航向 ${heading.toInt()}° / 速度 ${speed.toInt()} km/h / 俯仰 ${pitch.toInt()}°", color = palette.onSurfaceSecondary, fontSize = 12.sp)
                Slider(value = heading, onValueChange = { heading = it }, valueRange = 0f..359f)
                Slider(value = speed, onValueChange = { speed = it }, valueRange = 0f..180f)
                Slider(value = pitch, onValueChange = { pitch = it; roll = -it / 2f; gX = it / 45f; gY = (speed / 180f) }, valueRange = -35f..35f)
            }
        }
    }
}

private fun sampleTracks(): List<SportTrackSummary> = listOf(
    SportTrackSummary(
        id = 101L,
        title = "奥森公园晨跑 10K",
        typeKey = "run",
        typeLabel = "跑步",
        dayKey = "2026-12-02",
        dayHeaderLabel = "2026年12月2日",
        distanceLabel = "10.2 km",
        durationLabel = "52'18\"",
        isFavorite = true,
    ),
    SportTrackSummary(
        id = 102L,
        title = "妙峰山骑行拉练",
        typeKey = "cycle",
        typeLabel = "骑行",
        dayKey = "2026-12-01",
        dayHeaderLabel = "2026年12月1日",
        distanceLabel = "42.6 km",
        durationLabel = "1h 54'10\"",
        isFavorite = false,
    ),
    SportTrackSummary(
        id = 103L,
        title = "京藏高速通勤",
        typeKey = "drive",
        typeLabel = "驾车",
        dayKey = "2026-12-01",
        dayHeaderLabel = "2026年12月1日",
        distanceLabel = "28.4 km",
        durationLabel = "34'05\"",
        isFavorite = false,
    ),
)

private fun sampleMarkers(): List<SportMarkerItem> = listOf(
    SportMarkerItem(
        id = 1L,
        name = "香炉峰观景台",
        coordinate = MapCoordinate(39.9912, 116.1886),
        altitudeMeters = 557.0,
        categoryId = "peak",
        categoryLabel = "山峰",
        groupLabel = "2026年12月",
        timeLabel = "09:15",
        isStarred = true,
        hasPhotos = true,
    ),
    SportMarkerItem(
        id = 2L,
        name = "奥森北园补给亭",
        coordinate = MapCoordinate(40.0221, 116.3910),
        altitudeMeters = 49.0,
        categoryId = "water",
        categoryLabel = "补给点",
        groupLabel = "2026年12月",
        timeLabel = "07:40",
        isStarred = false,
    ),
)

private fun sampleReplaySamples(): List<SportReplaySample> {
    val baseTime = 1_764_633_600_000L
    val coords = listOf(
        MapCoordinate(40.0110, 116.3920, 46.0),
        MapCoordinate(40.0125, 116.3926, 48.0),
        MapCoordinate(40.0140, 116.3932, 51.0),
        MapCoordinate(40.0155, 116.3935, 55.0),
        MapCoordinate(40.0170, 116.3928, 53.0),
        MapCoordinate(40.0185, 116.3915, 49.0),
        MapCoordinate(40.0198, 116.3902, 47.0),
    )
    return coords.mapIndexed { idx, coord ->
        val speedMps = 2.6 + (idx % 3) * 0.6
        SportReplaySample(
            coordinate = coord,
            timestampMillis = baseTime + idx * 30_000L,
            speedMetersPerSecond = speedMps,
            speedLabel = String.format("%.1f", speedMps * 3.6),
            distanceLabel = String.format("%.2f", idx * 0.22),
            altitudeLabel = String.format("%.0f", coord.altitudeMeters ?: 0.0),
            durationLabel = SportUnitFormatter.formatDuration(idx * 30L),
            altitudeMeters = coord.altitudeMeters,
            pressureKpa = 101.3 - idx * 0.04,
            distanceMeters = idx * 220.0,
            startsSegment = idx == 0,
            coordinateLabel = SportUnitFormatter.formatCoordinate(coord.latitude, coord.longitude, SportCoordinateFormat.DECIMAL),
            timestampLabel = "08:${String.format("%02d", idx)}:00",
        )
    }
}

private fun sampleTrackDetailState(): SportTrackDetailState {
    val replay = sampleReplaySamples()
    return SportTrackDetailState(
        id = 101L,
        headerTitle = "行程详情",
        name = "奥森公园晨跑 10K",
        relativeTimeLabel = "今天 08:00",
        routePoints = replay.map { MapRoutePoint(it.coordinate, it.timestampMillis, it.speedMetersPerSecond) },
        primaryGridTop = listOf(
            SportTrackMetricItem("距离", "10.2", "km"),
            SportTrackMetricItem("时长", "52'18\""),
            SportTrackMetricItem("均速", "11.7", "km/h"),
        ),
        primaryGridBottom = listOf(
            SportTrackMetricItem("极速", "15.8", "km/h"),
            SportTrackMetricItem("累计爬升", "126", "m"),
            SportTrackMetricItem("平均配速", "5:07", "/km"),
        ),
        startValue = "奥林匹克森林公园南门",
        endValue = "奥林匹克森林公园北门",
        totalTimeValue = "52'18\"",
        chartSections = listOf(
            SportTrackChartSection(
                samples = listOf(9.2f, 11.4f, 12.6f, 13.8f, 11.9f, 14.5f, 12.1f),
                lineColor = Color(0xFFFF3B30),
                rows = listOf(
                    SportTrackMetricItem("最高速度", "15.8", "km/h"),
                    SportTrackMetricItem("平均速度", "11.7", "km/h"),
                ),
            ),
            SportTrackChartSection(
                samples = listOf(46f, 48f, 51f, 55f, 53f, 49f, 47f),
                lineColor = Color(0xFF34C759),
                rows = listOf(
                    SportTrackMetricItem("最高海拔", "55", "m"),
                    SportTrackMetricItem("最低海拔", "46", "m"),
                ),
            ),
        ),
    )
}
