# 源码定位与测试入口

2026-12-12 工作树快照。记录 HEAD 便于定位，包含本地未提交文件，不能只用提交号复现。路径相对各自仓库。只统计 Android `src/main` 下的 `.kt` 与鸿蒙 `src/main/ets` 下的 `.ets`，排除构建输出和依赖缓存。引用数按显式 import 语句去重到文件，未计全限定名、别名转发后的间接调用与运行时发现，不能当作复用率。

| 仓库 | HEAD | 主源文件 | 直接引用 sportui 的文件 |
|---|---|---:|---:|
| `agame-common` | `74b9893` | 180 | 库本身，未计示例 |
| `hgame-common` | `a5a2d19` | 75 | 库本身，未计示例 |
| `MyTracks/MyTracksAndroid` | `0e918eb` | 153 | 15 |
| `MyTracks/MyTracksHarmony` | `504d750` | 172 | 23 |
| `Speedometer/SpeedometerAndroid` | `724db39` | 137 | 26 |
| `Speedometer/SpeedometerHarmony` | `07c5388` | 135 | 18 |
| `StepToday` | `23f2854` | 118 | 2 |
| `StepsTodayHarmonyV2` | `6a7d6f8` | 148 | 3 |

## MyTracks/MyTracksAndroid

主源根目录为 `app/src/main`。下面省略该前缀和 `.kt` 后缀。只列优先核对的入口，文件被列出不代表整份迁入公共库。

- **装配与权限**　`java/miaozhi/app/mytracks/MainActivity`、`java/miaozhi/app/mytracks/MyTracksApplication`、`java/miaozhi/app/mytracks/permissions/PermissionHealth`
- **定位、后台与记录**　`java/miaozhi/app/mytracks/data/recording/VoiceDistancePolicy`、`java/miaozhi/app/mytracks/data/repository/TrackRepository`、`java/miaozhi/app/mytracks/location/TrackingService`
- **存储与互通**　`java/miaozhi/app/mytracks/data/database/RoomTrackStorage`、`java/miaozhi/app/mytracks/data/database/TracksDatabase`、`java/miaozhi/app/mytracks/data/exchange/GpsPlusDb`、`java/miaozhi/app/mytracks/data/export/GeoExport`、`java/miaozhi/app/mytracks/data/export/GfdImport`、`java/miaozhi/app/mytracks/data/importing/GeoImport`、`java/miaozhi/app/mytracks/data/interchange/IosDatabaseProjection`
- **地图与工具**　`java/miaozhi/app/mytracks/data/elevation/ElevationService`、`java/miaozhi/app/mytracks/data/map/MapProviders`、`java/miaozhi/app/mytracks/data/weather/WeatherService`、`java/miaozhi/app/mytracks/ui/map/AltitudeQueryScreen`、`java/miaozhi/app/mytracks/ui/map/AppMapView`、`java/miaozhi/app/mytracks/ui/map/MapScreen`
- **通用页面与权益**　`java/miaozhi/app/mytracks/monetization/AltitudeQueryQuota`、`java/miaozhi/app/mytracks/monetization/MonetizationAds`、`java/miaozhi/app/mytracks/monetization/PremiumBilling`、`java/miaozhi/app/mytracks/monetization/PremiumGate`、`java/miaozhi/app/mytracks/ui/profile/CheckInScreen`、`java/miaozhi/app/mytracks/ui/tracks/TrackDetailScreen`、`java/miaozhi/app/mytracks/ui/tracks/TrackRetraceScreen`、`java/miaozhi/app/mytracks/ui/tracks/TracksScreen`
- **差异化功能**　`java/miaozhi/app/mytracks/data/footprint/FootprintEngine`、`java/miaozhi/app/mytracks/ui/markers/MarkersScreen`、`java/miaozhi/app/mytracks/ui/plan/TripPlannerScreen`、`java/miaozhi/app/mytracks/ui/profile/DataManagementScreen`

现有 `app/src/test` 测试文件（含注册入口，需检查实际执行情况）

`ExampleUnitTest.kt`、`CaloriesTest.kt`、`GuidanceMovingAwayTest.kt`、`VoiceDistancePolicyTest.kt`、`CoordinateFormatterTest.kt`、`EntityRoundTripTest.kt`、`ElevationRecorderTest.kt`、`BundleBranchOrderTest.kt`、`BundleContentMatchTest.kt`、`GfdPressurePaceTest.kt`、`GpsPlusAltitudeSentinelTest.kt`、`GpsPlusDistanceFormatTest.kt`、`GpsPlusExportDistanceTest.kt`、`GpsPlusIdRangeTest.kt`、`GpsPlusPaceTest.kt`、`GpsPlusPlanRoundTripTest.kt`、`GpsPlusSegmentRuleTest.kt`、`GpsPlusSentinelsTest.kt`、`GpsPlusTimeParsingTest.kt`、`LocalServerUploadPathTest.kt`、`MarkerPhotoIdTest.kt`、`NetAscentTest.kt`、`PhotoBundleNameTest.kt`、`PhotoNameCollisionTest.kt`、`PlanStopLineIdxTest.kt`、`PruneSafetyTest.kt`、`GeoExportTest.kt`、`GfdMultiTrackTest.kt`、`GfdPointPhotoTest.kt`、`GfdRoundTripTest.kt`、`NmeaTimezoneTest.kt`、`FootprintEngineTest.kt`、`GuidanceMathTest.kt`、`HeadingTest.kt`、`GoogleMapsSdkTest.kt`、`MapCoordinateConventionTest.kt`、`MapProviderRegistryTest.kt`、`MapProvidersTest.kt`、`RetraceGeometryTest.kt`、`TrackGeometryTest.kt`、`AltitudeUnitTest.kt`、`MarkerCategoryCoverageTest.kt`、`MarkerNamesTest.kt`、`SpeedUnitTest.kt`、`RoutingProviderRegistryTest.kt`、`ValhallaPolylineTest.kt`、`AutoMarkerPolicyTest.kt`、`CoordinateSearchTest.kt`、`SearchProviderTest.kt`、`SolarTimesTest.kt`、`StatisticsTest.kt`、`TrackMapRenderDataTest.kt`

## MyTracks/MyTracksHarmony

主源根目录为 `entry/src/main/ets`。下面省略该前缀和 `.ets` 后缀。只列优先核对的入口，文件被列出不代表整份迁入公共库。

- **装配与权限**　`entryability/EntryAbility`、`pages/Index`、`platform/PermissionService`、`services/PrivacyGate`
- **定位、后台与记录**　`data/repository/TrackRepository`、`domain/recording/TrackPointProcessor`、`domain/recording/VoiceDistancePolicy`、`services/BackgroundService`、`services/GeoLocationService`、`services/RecordingEngine`、`services/VoiceReportService`
- **存储与互通**　`data/db/MyTracksDatabase`、`data/db/MyTracksSchema`、`services/GeoImporter`、`services/GfdExporter`、`services/TrackExportSerializer`
- **地图与工具**　`components/MapKitBridge`、`features/map/MapPage`、`features/tools/AltitudeQueryPage`、`services/ElevationService`、`services/TrackThumbnailService`、`services/WeatherService`
- **通用页面与权益**　`common/utils/AdService`、`common/utils/PurchaseService`、`features/tools/CheckInPage`、`features/tracks/TrackDetailPage`、`features/tracks/TrackMapPage`、`features/tracks/TrackRetracePage`、`features/tracks/TracksPage`、`services/PremiumGate`
- **差异化功能**　`features/markers/MarkersPage`、`features/plan/PlanEditorPage`、`features/settings/DataManagementPage`、`features/tools/WorldFootprintsPage`

现有 `entry/src/test` 测试文件（含注册入口，需检查实际执行情况）

`BarometerAltitude.test.ets`、`List.test.ets`、`LocalUnit.test.ets`、`ParityCore.test.ets`、`TrajectoryPipeline.test.ets`

## Speedometer/SpeedometerAndroid

主源根目录为 `app/src/main`。下面省略该前缀和 `.kt` 后缀。只列优先核对的入口，文件被列出不代表整份迁入公共库。

- **装配与权限**　`java/miaozhi/app/speedometer/MainActivity`、`java/miaozhi/app/speedometer/SpeedometerApplication`、`java/miaozhi/app/speedometer/permission/PermissionManager`、`java/miaozhi/app/speedometer/privacy/AppPrivacyConsent`
- **定位、后台与记录**　`java/miaozhi/app/speedometer/service/RecordingStatistics`、`java/miaozhi/app/speedometer/service/RecordingWriteQueue`、`java/miaozhi/app/speedometer/service/SpeedLocationService`、`java/miaozhi/app/speedometer/service/TelemetryHub`、`java/miaozhi/app/speedometer/service/VoiceDistancePolicy`
- **存储与互通**　`java/miaozhi/app/speedometer/data/SpeedometerDatabase`、`java/miaozhi/app/speedometer/data/TrackExport`
- **地图与工具**　`java/miaozhi/app/speedometer/data/TrackThumbnailCache`、`java/miaozhi/app/speedometer/ui/screens/AltitudeQueryActivity`、`java/miaozhi/app/speedometer/ui/screens/MapScreen`
- **通用页面与权益**　`java/miaozhi/app/speedometer/monetization/FreeQuotaManager`、`java/miaozhi/app/speedometer/monetization/MonetizationAds`、`java/miaozhi/app/speedometer/monetization/PremiumBilling`、`java/miaozhi/app/speedometer/monetization/PremiumGate`、`java/miaozhi/app/speedometer/ui/screens/TrackDetailScreen`、`java/miaozhi/app/speedometer/ui/screens/TrackPhotoShareScreen`、`java/miaozhi/app/speedometer/ui/screens/TrackReplayScreen`、`java/miaozhi/app/speedometer/ui/screens/TracksScreen`
- **差异化功能**　`java/miaozhi/app/speedometer/settings/SpeedAlertPolicy`、`java/miaozhi/app/speedometer/ui/cockpit/CockpitLauncher`、`java/miaozhi/app/speedometer/ui/pip/PipActivity`、`java/miaozhi/app/speedometer/ui/screens/HudScreen`、`java/miaozhi/app/speedometer/ui/screens/SpeedometerScreen`

现有 `app/src/test` 测试文件（含注册入口，需检查实际执行情况）

`AppIconSelectionPolicyTest.kt`、`DirectionTextTest.kt`、`ExampleUnitTest.kt`、`HeadingResolverTest.kt`、`PremiumOriginalPriceTest.kt`、`SpeedAlertPolicyTest.kt`、`UpgradePromoTest.kt`、`WorkoutCoordinateTest.kt`、`TrackExportTest.kt`、`LocationFixAgeTest.kt`、`FreeQuotaPolicyTest.kt`、`AutoLandscapePolicyTest.kt`、`CompassDialGeometryTest.kt`、`GForceRecordTest.kt`、`GravitySampleTest.kt`、`LandscapeHeadingTest.kt`、`AppReviewManagerTest.kt`、`RecordingLocationGuardTest.kt`、`RecordingStatisticsTest.kt`、`RecordingWriteQueueTest.kt`、`VoiceDistancePolicyTest.kt`、`AltitudeValidationTest.kt`、`FollowCameraOptionsTest.kt`、`TrackTypeIconTest.kt`、`DashboardTelemetryTest.kt`、`AltitudeQueryRequestsTest.kt`、`MapCameraMotionTest.kt`、`TrackRouteBoundsTest.kt`

## Speedometer/SpeedometerHarmony

主源根目录为 `entry/src/main/ets`。下面省略该前缀和 `.ets` 后缀。只列优先核对的入口，文件被列出不代表整份迁入公共库。

- **装配与权限**　`entryability/EntryAbility`、`pages/Index`、`services/PermissionService`、`services/PrivacyGate`
- **定位、后台与记录**　`services/BackgroundService`、`services/GeoLocationService`、`services/TrackEngine`、`services/VoiceReportService`
- **存储与互通**　`services/ExportService`、`services/TrackDataStore`
- **地图与工具**　`components/MapKitBridge`、`pages/map/MapPage`、`pages/tools/QueryAltitudePage`、`services/ElevationService`、`services/MapSourceService`、`services/WeatherService`
- **通用页面与权益**　`common/constants/Keys`、`pages/checkin/CheckInPage`、`pages/tracks/TrackDetailPage`、`pages/tracks/TrackPhotoSharePage`、`pages/tracks/TrackReplayPage`、`pages/tracks/TracksPage`、`services/AdService`、`services/PurchaseService`
- **差异化功能**　`pages/hud/HUDPage`、`pages/speed/SpeedometerPage`、`services/CockpitLauncher`、`services/GForceRecordService`、`services/PipFloatService`、`services/SpeedAlertService`

现有 `entry/src/test` 测试文件（含注册入口，需检查实际执行情况）

`List.test.ets`、`LocalUnit.test.ets`

## StepToday

主源根目录为 `app/src/main`。下面省略该前缀和 `.kt` 后缀。只列优先核对的入口，文件被列出不代表整份迁入公共库。

- **装配与权限**　`java/miaozhi/app/steptoday/MainActivity`、`java/miaozhi/app/steptoday/ProviderSelection`、`java/miaozhi/app/steptoday/StepTodayApplication`、`java/miaozhi/app/steptoday/permissions/PermissionHealth`
- **定位、后台与记录**　`java/miaozhi/app/steptoday/stepcounter/runtime/StepCounterService`、`java/miaozhi/app/steptoday/workout/core/WorkoutLocationOwnership`、`java/miaozhi/app/steptoday/workout/voice/WorkoutVoiceAnnouncement`
- **存储与互通**　`java/miaozhi/app/steptoday/health/data/HealthDatabase`、`java/miaozhi/app/steptoday/health/data/HealthRepository`、`java/miaozhi/app/steptoday/stepcounter/data/StepCounterDatabase`、`java/miaozhi/app/steptoday/workout/data/WorkoutDatabase`、`java/miaozhi/app/steptoday/workout/data/WorkoutRepository`
- **地图与工具**　`java/miaozhi/app/steptoday/ui/pages/workout/AltitudeQueryActivity`、`java/miaozhi/app/steptoday/ui/pages/workout/WorkoutMapScreen`、`java/miaozhi/app/steptoday/weather/WeatherRepository`
- **通用页面与权益**　`java/miaozhi/app/steptoday/monetization/FreeQuotaManager`、`java/miaozhi/app/steptoday/monetization/MonetizationAds`、`java/miaozhi/app/steptoday/monetization/PremiumBilling`、`java/miaozhi/app/steptoday/monetization/PremiumGate`、`java/miaozhi/app/steptoday/ui/pages/home/ShareActivity`、`java/miaozhi/app/steptoday/ui/pages/workout/WorkoutDetailActivity`、`java/miaozhi/app/steptoday/ui/pages/workout/WorkoutHistoryActivity`
- **差异化功能**　`java/miaozhi/app/steptoday/heartrate/core/HeartRateEngine`、`java/miaozhi/app/steptoday/stepcounter/data/StepAccumulator`、`java/miaozhi/app/steptoday/ui/pages/breathe/BreathingScreen`、`java/miaozhi/app/steptoday/ui/pages/home/FitnessHomeScreen`、`java/miaozhi/app/steptoday/ui/pages/targets/FitnessTargetScreen`、`java/miaozhi/app/steptoday/widget/StepProgressWidget`

现有 `app/src/test` 测试文件（含注册入口，需检查实际执行情况）

`ExampleUnitTest.kt`、`HeartRateEngineTest.kt`、`AdapterDiscoveryTest.kt`、`PermissionHealthSnapshotTest.kt`、`PermissionRequestDecisionTest.kt`、`MeasurementFormatterTest.kt`、`FitnessMetricArcTest.kt`、`FitnessTrendChartSelectionTest.kt`、`HourlyActivityChartSelectionTest.kt`、`WeeklyStepChartScaleTest.kt`、`WorkoutLocationOwnershipTest.kt`、`WorkoutSplitPaceTrackerTest.kt`

## StepsTodayHarmonyV2

主源根目录为 `entry/src/main/ets`。下面省略该前缀和 `.ets` 后缀。只列优先核对的入口，文件被列出不代表整份迁入公共库。

- **装配与权限**　`app/AppRouter`、`app/AppServices`、`entryability/EntryAbility`、`pages/Index`、`platform/PermissionHealth`
- **定位、后台与记录**　`domain/workout/WorkoutLocationOwnership`、`domain/workout/WorkoutLocationProcessor`、`domain/workout/WorkoutTrackLedger`、`domain/workout/WorkoutVoiceAnnouncement`、`platform/workout/WorkoutTracker`
- **存储与互通**　`data/HealthRepository`、`data/WorkoutRepository`
- **地图与工具**　`features/workout/AltitudeQueryPage`、`features/workout/WorkoutMapPage`、`features/workout/WorkoutRouteMapPage`、`platform/WeatherRepository`、`platform/WeatherService`、`platform/workout/WorkoutThumbnailGenerator`
- **通用页面与权益**　`data/FreeQuotaStore`、`features/share/SharePage`、`features/workout/WorkoutDetailPage`、`features/workout/WorkoutHistoryPage`、`platform/PremiumGate`、`platform/PremiumState`、`platform/ads/AdsService`
- **差异化功能**　`domain/heartrate/HeartRateEngine`、`domain/stepcounter/StepAccumulator`、`entryformability/EntryFormAbility`、`features/breathing/BreathingPage`、`features/home/HomePage`、`features/targets/TargetScreen`、`platform/PedometerAdapter`

现有 `entry/src/test` 测试文件（含注册入口，需检查实际执行情况）

`AnalysisHistory.test.ets`、`HeartRateEngine.test.ets`、`HomeCore.test.ets`、`List.test.ets`、`LocalUnit.test.ets`、`LocalizedText.test.ets`、`LunarCalendar.test.ets`、`PermissionDecision.test.ets`、`PpgYuvSampler.test.ets`、`TargetProfile.test.ets`、`WorkoutCore.test.ets`
