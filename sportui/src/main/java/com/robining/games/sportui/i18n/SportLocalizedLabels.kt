package com.robining.games.sportui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.robining.games.sportui.R
import com.robining.games.sportui.camera.SportWatermarkCameraLabels
import com.robining.games.sportui.checkin.SportCheckInLabels
import com.robining.games.sportui.map.SportAltitudeQueryLabels
import com.robining.games.sportui.map.SportMapSearchLabels
import com.robining.games.sportui.map.SportMarkerGuideLabels
import com.robining.games.sportui.map.SportMarkersLabels
import com.robining.games.sportui.map.SportOfflineMapLabels
import com.robining.games.sportui.settings.SportPermissionUiStatus
import com.robining.games.sportui.tracks.SportRecordActionLabels
import com.robining.games.sportui.tracks.SportTrackDetailLabels
import com.robining.games.sportui.tracks.SportTrackExportLabels
import com.robining.games.sportui.tracks.SportTrackReplayLabels
import com.robining.games.sportui.tracks.SportTrackRetraceLabels

@Composable
fun sportOfflineMapLabels(): SportOfflineMapLabels = SportOfflineMapLabels(
    title = stringResource(R.string.sportui_offline_title),
    defaultRegionPrefix = stringResource(R.string.sportui_offline_default_region),
    nameRow = stringResource(R.string.sportui_offline_name),
    minZoomRow = stringResource(R.string.sportui_offline_min_zoom),
    maxZoomRow = stringResource(R.string.sportui_offline_max_zoom),
    estimateRow = stringResource(R.string.sportui_offline_estimate),
    downloadButton = stringResource(R.string.sportui_offline_download),
    cancelButton = stringResource(R.string.sportui_cancel),
    unavailable = stringResource(R.string.sportui_offline_unavailable),
    switchSourceButton = stringResource(R.string.sportui_offline_switch_source),
    sourceUnsupportedMessage = stringResource(R.string.sportui_offline_source_unsupported),
    emptyAreaMessage = stringResource(R.string.sportui_offline_empty_area),
    tooLargeMessage = stringResource(R.string.sportui_offline_too_large),
    hint = stringResource(R.string.sportui_offline_hint),
    ok = stringResource(R.string.sportui_ok),
    done = stringResource(R.string.sportui_done),
)

@Composable
fun sportAltitudeQueryLabels(): SportAltitudeQueryLabels = SportAltitudeQueryLabels(
    title = stringResource(R.string.sportui_altitude_title),
    altitudeLabel = stringResource(R.string.sportui_altitude_label),
    backContentDescription = stringResource(R.string.sportui_back),
    moreContentDescription = stringResource(R.string.sportui_more),
    cancel = stringResource(R.string.sportui_cancel),
    sourceMapPick = stringResource(R.string.sportui_altitude_source_map),
    sourceInput = stringResource(R.string.sportui_altitude_source_input),
    sourceCurrent = stringResource(R.string.sportui_altitude_source_current),
    upgradeAction = stringResource(R.string.sportui_upgrade),
    pickHint = stringResource(R.string.sportui_altitude_pick_hint),
    initialHint = stringResource(R.string.sportui_altitude_initial_hint),
    loadingText = stringResource(R.string.sportui_altitude_loading),
    failedText = stringResource(R.string.sportui_altitude_failed),
    locatingText = stringResource(R.string.sportui_altitude_locating),
    aboveSeaLevel = stringResource(R.string.sportui_altitude_above_sea),
    belowSeaLevel = stringResource(R.string.sportui_altitude_below_sea),
    latitudeLabel = stringResource(R.string.sportui_altitude_lat_label),
    longitudeLabel = stringResource(R.string.sportui_altitude_lng_label),
    invalidCoordinates = stringResource(R.string.sportui_altitude_invalid_coord),
    queryAction = stringResource(R.string.sportui_altitude_query_action),
    quotaExceededMessage = stringResource(R.string.sportui_altitude_quota_exceeded),
)

@Composable
fun sportMapSearchLabels(): SportMapSearchLabels = SportMapSearchLabels(
    title = stringResource(R.string.sportui_search_title),
    cancel = stringResource(R.string.sportui_cancel),
    placeholder = stringResource(R.string.sportui_search_placeholder),
    clearContentDescription = stringResource(R.string.sportui_clear),
    coordinateResultTitle = stringResource(R.string.sportui_search_coord_title),
    coordinatePickName = stringResource(R.string.sportui_search_coord_name),
    emptyHint = stringResource(R.string.sportui_search_empty_hint),
    noResultsHint = stringResource(R.string.sportui_search_no_results),
    unavailableHint = stringResource(R.string.sportui_search_unavailable),
)

@Composable
fun sportMarkersLabels(): SportMarkersLabels {
    val deleteConfirmFmt = stringResource(R.string.sportui_markers_delete_confirm, 1)
    val selectedFmt = stringResource(R.string.sportui_selected_count, 1)
    return SportMarkersLabels(
        title = stringResource(R.string.sportui_markers_title),
        searchPlaceholder = stringResource(R.string.sportui_markers_search_hint),
        clearContentDescription = stringResource(R.string.sportui_clear),
        allFilter = stringResource(R.string.sportui_all),
        starredFilter = stringResource(R.string.sportui_starred),
        emptyText = stringResource(R.string.sportui_markers_empty),
        cancel = stringResource(R.string.sportui_cancel),
        delete = stringResource(R.string.sportui_delete),
        deleteConfirmTitle = stringResource(R.string.sportui_markers_delete_title),
        deleteConfirmMessage = { count -> deleteConfirmFmt.replace("1", count.toString()) },
        selectedCountLabel = { count -> selectedFmt.replace("1", count.toString()) },
    )
}

@Composable
fun sportMarkerGuideLabels(): SportMarkerGuideLabels = SportMarkerGuideLabels(
    closeContentDescription = stringResource(R.string.sportui_close),
    shareContentDescription = stringResource(R.string.sportui_share),
    arrivalCaption = stringResource(R.string.sportui_guide_arrival),
    directTimeCaption = stringResource(R.string.sportui_guide_direct_time),
    altitudeDiffCaption = stringResource(R.string.sportui_guide_alt_diff),
    followFree = stringResource(R.string.sportui_guide_follow_free),
    followPosition = stringResource(R.string.sportui_guide_follow_pos),
    followHeading = stringResource(R.string.sportui_guide_follow_heading),
)

@Composable
fun sportTrackReplayLabels(): SportTrackReplayLabels = SportTrackReplayLabels(
    standardLayer = stringResource(R.string.sportui_replay_standard),
    satelliteLayer = stringResource(R.string.sportui_replay_satellite),
    hybridLayer = stringResource(R.string.sportui_replay_hybrid),
    noPoints = stringResource(R.string.sportui_track_no_points),
    playMode = stringResource(R.string.sportui_replay_mode_play),
    browseMode = stringResource(R.string.sportui_replay_mode_browse),
    chartMode = stringResource(R.string.sportui_replay_mode_chart),
    speedChartTitle = stringResource(R.string.sportui_replay_speed),
    altitudeChartTitle = stringResource(R.string.sportui_replay_altitude),
    pressureChartTitle = stringResource(R.string.sportui_replay_pressure),
    addMarker = stringResource(R.string.sportui_replay_add_marker),
    sharePreviewTitle = stringResource(R.string.sportui_replay_share_preview),
    exitPreview = stringResource(R.string.sportui_replay_exit_preview),
    legendLow = stringResource(R.string.sportui_replay_legend_low),
    legendHigh = stringResource(R.string.sportui_replay_legend_high),
)

@Composable
fun sportTrackRetraceLabels(): SportTrackRetraceLabels = SportTrackRetraceLabels(
    closeContentDescription = stringResource(R.string.sportui_close),
    toStart = stringResource(R.string.sportui_retrace_to_start),
    toEnd = stringResource(R.string.sportui_retrace_to_end),
    arrived = stringResource(R.string.sportui_retrace_arrived),
    waitingForLocation = stringResource(R.string.sportui_retrace_waiting),
    distanceLeft = stringResource(R.string.sportui_retrace_distance_left),
    eta = stringResource(R.string.sportui_retrace_eta),
    timeLeft = stringResource(R.string.sportui_retrace_time_left),
    speed = stringResource(R.string.sportui_replay_speed),
)

@Composable
fun sportTrackExportLabels(): SportTrackExportLabels = SportTrackExportLabels(
    title = stringResource(R.string.sportui_track_export),
    backContentDescription = stringResource(R.string.sportui_back),
    emptyFormatsHint = stringResource(R.string.sportui_export_empty),
)

@Composable
fun sportTrackDetailLabels(): SportTrackDetailLabels = SportTrackDetailLabels(
    mapReplay = stringResource(R.string.sportui_track_map_replay),
    export = stringResource(R.string.sportui_track_export),
    delete = stringResource(R.string.sportui_delete),
    noRoutePoints = stringResource(R.string.sportui_track_no_points),
)

@Composable
fun sportRecordActionLabels(): SportRecordActionLabels = SportRecordActionLabels(
    paused = stringResource(R.string.sportui_recording_paused),
    pause = stringResource(R.string.sportui_pause),
    resume = stringResource(R.string.sportui_resume),
    stop = stringResource(R.string.sportui_finish),
    cancel = stringResource(R.string.sportui_cancel),
)

@Composable
fun sportCheckInLabels(): SportCheckInLabels = SportCheckInLabels(
    takePhoto = stringResource(R.string.sportui_checkin_take_photo),
    selfie = stringResource(R.string.sportui_checkin_selfie),
    chooseFromGallery = stringResource(R.string.sportui_checkin_gallery),
    editTitle = stringResource(R.string.sportui_checkin_edit_title),
    save = stringResource(R.string.sportui_save),
    cancel = stringResource(R.string.sportui_cancel),
)

@Composable
fun sportPermissionStatusLabels(): Map<SportPermissionUiStatus, String> = mapOf(
    SportPermissionUiStatus.CHECKING to stringResource(R.string.sportui_checking),
    SportPermissionUiStatus.ON to stringResource(R.string.sportui_on),
    SportPermissionUiStatus.OFF to stringResource(R.string.sportui_off),
    SportPermissionUiStatus.NEEDS_SETTINGS to stringResource(R.string.sportui_settings),
)

@Composable
fun sportWatermarkCameraLabels(): SportWatermarkCameraLabels = SportWatermarkCameraLabels(
    styleNone = stringResource(R.string.sportui_wm_style_none),
    styleTimeLocation = stringResource(R.string.sportui_wm_style_time),
    styleAttendance = stringResource(R.string.sportui_wm_style_attend),
    styleProject = stringResource(R.string.sportui_wm_style_project),
    styleFeature = stringResource(R.string.sportui_wm_style_feature),
    attendanceTitle = stringResource(R.string.sportui_wm_attend_title),
    projectTitle = stringResource(R.string.sportui_wm_project_title),
    rowTime = stringResource(R.string.sportui_wm_row_time),
    rowPlace = stringResource(R.string.sportui_wm_row_place),
    rowAltitude = stringResource(R.string.sportui_wm_row_altitude),
    rowSpeed = stringResource(R.string.sportui_wm_row_speed),
    rowCoord = stringResource(R.string.sportui_wm_row_coord),
    selectScene = stringResource(R.string.sportui_wm_select_scene),
    cameraUnavailable = stringResource(R.string.sportui_wm_camera_unavailable),
    cameraPermissionMessage = stringResource(R.string.sportui_wm_camera_permission),
    openSettings = stringResource(R.string.sportui_settings),
    savedToast = stringResource(R.string.sportui_wm_saved),
    saveFailedToast = stringResource(R.string.sportui_wm_save_failed),
    locatingText = stringResource(R.string.sportui_wm_locating),
    closeContentDescription = stringResource(R.string.sportui_close),
    flipCameraContentDescription = stringResource(R.string.sportui_wm_flip_camera),
)
