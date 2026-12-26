# `agame-common` 使用说明文档

> 当前版本：`v2.29.10` · 坐标分组：`com.github.karsonluos.agame-common`

`agame-common` 是一套按能力域拆分的 Android / Kotlin 公共 SDK 集合，采用 **「契约模块（`i*`）+ 厂商实现模块 + 纯 JVM 算法模块」** 的解耦架构：

- 业务代码面向契约编程，除 `:miaozhi` 外均不含具体业务资产，可按需独立集成；
- 实现模块通过 `api` 自动传递对应契约模块，宿主无需重复声明契约依赖；
- 所有契约与算法模块均启用 Kotlin `explicitApi()`，并通过 `ServiceLoader` SPI + 显式注册提供统一入口。

---

## 1. 环境与仓库配置

### 1.1 工具链要求

| 项目 | 要求 |
|---|---|
| Kotlin | `2.4.10`（宿主不可低于库编译版本，否则 Kotlin metadata 不兼容） |
| JDK | `17`（库编译目标 JVM 17） |
| Android `minSdk` | 基础模块 `23+`；涉及 `admob-next-gen` / `googlelocation` / `googlemap` / `gpgsranking` 时需 **`24+`** |
| AGP | `9.x`（使用 `resValue(...)` 时需开启 `buildFeatures { resValues = true }`） |

### 1.2 配置 Maven 仓库

在宿主工程的 `settings.gradle.kts` 中配置仓库（本地联调时将 `mavenLocal()` 置于最前）：

```kotlin
import org.gradle.authentication.http.BasicAuthentication

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenLocal() // 本地发布联调优先命中
        google()
        mavenCentral()
        maven(url = "https://jitpack.io")
        // 仅当集成 :mapboxmap / :openfreemap / :osmmap 时需要配置 Mapbox 私有仓库
        maven(url = "https://api.mapbox.com/downloads/v2/releases/maven") {
            authentication { create<BasicAuthentication>("basic") }
            credentials {
                username = "mapbox"
                password = providers.gradleProperty("MAPBOX_DOWNLOADS_TOKEN")
                    .orElse(providers.environmentVariable("MAPBOX_DOWNLOADS_TOKEN")).orNull
            }
        }
    }
}
```

---

## 2. 模块总览与坐标一览

所有模块统一使用 `com.github.karsonluos.agame-common:<artifactId>:<version>`（如 `v2.29.10`）：

| 能力域 | Gradle 模块 | Maven `artifactId` | `minSdk` | 自动传递契约 (`api`) | SPI `adapterId` | 说明 |
|---|---|---|---|---|---|---|
| 基础框架 | `:frame` | `frame` | 23 | — | — | 通用隐私管理、UMP GDPR、应用内评价调度器（`PlayInAppReviewCoordinator`）、通用设置页壳 |
| 妙智品牌 | `:miaozhi` | `miaozhi` | 23 | `:frame` | — | 妙智 8 款游戏目录、Logo、品牌链接与 `<queries>`（仅妙智游戏引入） |
| 广告 | `:iads` | `iads` | 23 | — | — | 广告统一契约（`IAds` / `AdsProvider` / `AdProcessObserver`） |
| 广告 UI | `:adsui` | `adsui` | 23 | Compose UI、Foundation | — | `BannerAdPageHost`、`InlineBanner`、`bannerHeightDp`、`rememberAdsEnabled` |
| 广告实现 | `:admob_next_gen` | `admob-next-gen` | **24** | `:iads` | — | Google GMA Next-Gen SDK 实现（推荐新项目使用） |
| 广告实现 | `:ads_admob` | `ads-admob` | 23 | `:iads` | — | 传统 Google Mobile Ads (AdMob) SDK 实现 |
| 广告实现 | `:ads_gromore` | `ads-gromore` | **24** | `:iads` | — | 穿山甲融合 SDK（GroMore `7.9.2.3`，支持聚合与两段式合规初始化；需配字节 Maven 仓） |
| 广告实现 | `:ads_ylh` | `ads-ylh` | 23 | `:iads` | — | 优量汇（腾讯营销联盟 / GDT `4.701.1571`，支持两段式合规初始化，内置 `GDTFileProvider`） |
| 支付 | `:ipay` | `ipay` | 23 | AppCompat、Lifecycle、Coroutines Android | — | PaywallSession、PaywallPrice、支付统一契约（`IPay` / `IPayManager` / `PayOffer` / `PayToken` / `NonConsumableEntitlementManager`） |
| 支付实现 | `:gpay` | `gpay` | 23 | `:ipay` | — | Google Play Billing 实现（自动注册到 `IPayManager`） |
| 支付实现 | `:mipay` | `mipay` | 23 | `:ipay` | — | 小米澎湃 OS 独立 IAP 实现（`com.xiaomi.ecosys:iap:1.6.0`，自动注册到 `IPayManager`；需宿主在隐私同意后显式调用 `MiPay.onUserAgreed()`） |
| 支付实现 | `:honorpay` | `honorpay` | 23 | `:ipay` | — | 荣耀独立 IAP 实现（`com.hihonor.mcs:iap-sdk:8.1.6.300`，支持消耗/非消耗/订阅，自动注册到 `IPayManager`） |
| 支付实现 | `:cnpay` | `cnpay` | 23 | `:ipay` | — | 中国大陆直付（支付宝/微信）统一契约与后端订单状态机客户端（自动注册到 `IPayManager`，对接 `pay-server`） |
| 支付渠道 | `:cnpay_alipay` | `cnpay_alipay` | 23 | `:cnpay` | — | 支付宝 App 支付渠道适配器（`com.alipay.sdk:alipaysdk-android:15.8.43`，自动注册到 `CnPayChannelRegistry`） |
| 支付渠道 | `:cnpay_wechat` | `cnpay_wechat` | 23 | `:cnpay` | — | 微信 App 支付渠道适配器（`com.tencent.mm.opensdk:wechat-sdk-android:6.8.44`，含 `BaseWXPayEntryActivity`） |
| 轨迹算法 | `:trajectory` | `trajectory` | JVM | — | — | 纯 Kotlin/JVM 轨迹滤波（`TrajectoryProcessor`）、固定滞后实时 RTS 纠偏窗（`FixedLagTrajectoryWindow`）、步数-GNSS 互补测距（`StepDistanceFuser`）、全链路融合管线（`FusedSpeedTrackPipeline`）、网络轨迹过滤与步态辅助重连（`NetworkTrackFilter`，30/40m 分级隔离）、混合测速控制器（`HybridLiveSpeedController`）、组合测速核（`SpeedFusionEngine` / `CoreSpeedProcessor` / `PositionSpeedEstimator` / `LocationTierRouter` / `VerticalGaitDetector`）、`LiveSpeedProcessor`、后处理、几何平滑、坐标投影与格式化（`UtmProjection` / `MgrsProjection` / `CoordinateFormatter`）、日出日落（`SolarTimes`）、渐变配色与多格式导出（`TrackExporter`：CSV/NMEA/GPX/KML/KMZ） |
| 定位 | `:ilocation` | `ilocation` | 23 | `:trajectory` | — | 定位统一契约（`LocationModule` / `LocationProvider` / `FusedSpeedTracker` / `ImuMotionSource` / `PedometerSource`） |
| 定位实现 | `:googlelocation` | `googlelocation` | **24** | `:ilocation` | `google-fused-android-fallback` | 原生 GPS 主源 + GMS Fused 补字段/静默升主源（避开国产 ROM `LocationManager.fused`） |
| 定位实现 | `:mapboxlocation` | `mapboxlocation` | **24** | `:ilocation` | `mapbox-android-fused-hybrid` | 可选：Mapbox Android 原生定位主源（失败回退 `LocationManager`）+ GMS Fused 补字段/静默升主源 |
| 定位实现 | `:amaplocation` | `amaplocation` | 23 | `:ilocation` | `amap-location` | 高德定位实现（输出自动转 WGS-84；需宿主显式上报隐私同意） |
| 地图 | `:imap` | `imap` | 23 | — | — | Compose 多引擎地图契约 + 通用栅格离线地图层（`OfflineMapManager` / `OfflineMapDownloader` / `MapTileServer` / `OfflineMapRuntime`） |
| 地图实现 | `:mapboxmap` | `mapboxmap` | 23 | `:imap` | `mapbox` | Mapbox GL NDK27 实现（支持内置样式与 `CustomUri` 外部/离线瓦片源） |
| 地图实现 | `:openfreemap` | `openfreemap` | 23 | `:imap` | `openfreemap` | OpenFreeMap 免 Key 开源矢量底图（浅色 `liberty` / 深色 `fiord`，底层委托 `:mapboxmap` 渲染） |
| 地图实现 | `:osmmap` | `osmmap` | 23 | `:imap` | `osm` | OpenStreetMap 栅格底图（内置离线优先本地代理，支持 OpenStreetMap / OpenSeaMap 及宿主注入 Thunderforest Key） |
| 地图实现 | `:googlemap` | `googlemap` | **24** | `:imap` | `google` | Google Maps SDK 矢量实现（中国区自动做 GCJ-02 边界投影） |
| 地图实现 | `:amapmap` | `amapmap` | 23 | `:imap` | `amap` | 高德 3D 地图实现（自动 GCJ-02 投影；需宿主显式上报隐私同意） |
| 运动业务 | `:sportcore` | `sportcore` | JVM | — | — | 无 UI 的 SportProfile、SportNavigation、SportMenu、RecordingMarker、RecordingAccess、权限动作决策、免费额度、定位归属、海拔请求协调、距离播报与应用内评价门控策略（`InAppReviewPolicy`） |
| 付费 UI | `:paywallui` | `paywallui` | 23 | `:ipay`、`:sportui` | — | 可选的 Compose 绑定，负责价格、购买、恢复与操作反馈 |
| 运动 UI | `:sportui` | `sportui` | 23 | `:imap` | — | 可组合深浅色运动 UI 库（SportTabBar、权限用途说明、聚合面板、分组菜单、液态玻璃、G-Force、方向卡尺、俯仰角、加速度、音乐、趋势图、地图/设置/引擎选择/离线地图/海拔查询含初始点、地点搜索/收藏点/方向引导、行程记录/列表/详情/三模式回放/循迹返航/多格式导出、语音播报、权限、关于、拍照打卡与多语言资源） |
| 排行榜 | `:iranking` | `iranking` | 23 | — | — | 排行榜统一契约（`RankingModule` / `LeaderboardAdapter`） |
| 排行榜实现 | `:gpgsranking` | `gpgsranking` | **24** | `:iranking` | `google-play-games` | Google Play Games Services v2 排行榜实现 |
| 诊断日志 | `:diaglog` | `diaglog` | 23 | Coroutines Android、Compose UI、Foundation、Material3 | — | 用户手动触发的诊断日志采集、自动脱敏、本地滚动缓存、ZIP 打包与邮件/系统分享导出（`DiagLog`、`DiagLogPanel`、`DiagLogDialog`） |
| 权益模式 | `:entitlement` | `entitlement` | 23 | Coroutines Android、Compose UI、Foundation、Material3 | — | 动态切换标准模式（跟随购买）与非标准模式（独立免会员 / 免广告开关）的控制器与 Compose 面板（`AccessModeController`、`AccessModeManager`、`AccessModePanel`、`AccessModeDialog`） |

---

## 3. 各能力域快速上手

### 头像和背景裁剪

`:sportui` 的 `com.robining.games.sportui.settings.SportPhotoCropDialog` 接受系统相册或相机返回的可读 URI。用 `Modifier.onSizeChanged` 测量背景图容器，把宽除以高作为 `aspectRatio`。头像固定为正方形，取景框为圆形。

```kotlin
SportPhotoCropDialog(
    source = uri, avatar = avatar, aspectRatio = headerRatio, directory = photoDirectory,
    title = title, cancel = cancelText, done = doneText, failure = errorText,
    onDismiss = { selectedUri = null },
    onCropped = { file -> updateProfile(file) }
)
```

选择图片和管理临时拍照文件由宿主负责。确认后组件在指定目录写入新 JPEG，头像最长边 512 像素，背景 1600 像素。主线程回调 `onCropped` 成功后由宿主管理文件，再调用 `onDismiss`。取消时只调用 `onDismiss`。

### v2.29.8 接入

轨迹断点连线使用主线宽度的 80%，最小 2.5 dp。Mapbox 支持用矢量 drawable 作为资源标记。定位方向、定位点与选中点的默认层级分别为 10、11、11。

`SportTrackRetraceScreen` 用实时速度显示当前值，静止显示零，无法测速时显示占位符。速度低于 0.3 m/s 或缺失时，仅预计到达时间与剩余时间使用历史均速估算。

本地联调先运行 `./gradlew publishToMavenLocal`，应用启用 `mavenLocal()`。选择需要的模块，所有模块使用同一版本。远端发布前须在本地生成这些产物。

```kotlin
val common = "com.github.karsonluos.agame-common"
val version = "v2.29.8"
dependencies {
    implementation("$common:adsui:$version")
    implementation("$common:admob-next-gen:$version")
    implementation("$common:gpay:$version")
    implementation("$common:frame:$version")
    implementation("$common:sportui:$version")
    implementation("$common:sportcore:$version")
    implementation("$common:trajectory:$version")
    implementation("$common:paywallui:$version") // 可选
}
```

在四个应用与库位于同一父目录的工作区，运行 `python3 scripts/sync-hosts.py` 检查版本目录及应用实际声明的依赖。加 `--write` 同步 `gradle.properties` 中的 `LIB_VERSION` 到四个 `kframe`。脚本不会添加缺失的模块。修改后仍需构建各应用。

- `:trajectory` 的 `RouteGeometry.playbackTimelineSeconds` 支持按索引读取毫秒时间戳和分段标记，`MAX_PLAYBACK_PAUSE_SECONDS` 默认为 10 秒。用 `scalePlaybackTimeline` 调整总时长，再用 `playbackIndexAt` 定位。`cumulativeDistances` 由宿主传入相邻两点的距离函数。`:sportui` 通过 `implementation` 引用 `:trajectory` 进行回放和 UTM/MGRS 投影，直接调用轨迹 API 时需单独声明依赖。
- `com.robining.games.sportcore.SportUnits.paceSeconds(meters, seconds, unitMeters)` 默认按每公里计算，非法输入返回 0，宿主决定取整方式。`SportSpeedScale` 提供 `KPH`、`MPH`、`KNOTS`、`MPS`。速度阈值使用 `fromKph` 或 `exactRatio`，表盘按原精度使用 `displayValue` 或 `displayRatio`，符号可取 `symbol`。
- `SportReviewEvents<T>` 将 `completed`、`positive`、`returning` 事件交给宿主调度。实际展示前再次检查页面、广告与购买状态。`com.robining.games.sportui.paywall.SportPremiumGate` 接收权益检查和打断评价的回调。用 `SportPremiumGateHost` 承载弹窗，`dismiss(true)` 仅用于用户主动关闭。可选 `com.robining.games.paywallui.BoundPaywallDialog` 见 [购买接入](PAY_OFFERS.md)。
- `com.robining.games.frame.launcher` 提供 `AppIconSelectionPolicy`、`LauncherAliases` 和 `Application.onLauncherBackground(delayMillis, cleanup)`。宿主声明别名，启用新图标成功后再停用旧图标。后台清理仅注册一次，配置变化不触发清理。
- `com.robining.games.sportui.navigation.SportBasicTopBar` 处理状态栏、标题和图标对齐，传入 `button` 插槽提供宿主的按钮样式。
- `com.robining.games.adsui.BannerAdPageHost(bannerId, enabled) { bottom -> … }` 的底部预留已经包含导航栏。行内横幅用 `InlineBanner`。广告位、隐私同意、展示时机及会员条件由应用提供。`com.robining.games.ads.nextgen.AdActivityTracker` 只监听窗口切换，见 [广告接入](ADS_NEXT_GEN.md)。
- `com.robining.games.ipay.PaywallSession` 每个付费页创建一个，在页面协程内调用 `load()`、`buy(activity, notify)`、`restore(notify)`。`state` 是 `StateFlow<PaywallState>`。运动应用可将价格、权益和回调传给 `com.robining.games.sportui.paywall.SportPaywallDialog`。见 [购买回调](PAY_OFFERS.md)。
- `com.robining.games.frame.voice.CoreTtsSpeaker(context)` 可用 `prepare()` 预热或在 `speak(text, id, flush)` 时初始化。宿主选择语言、备用语言、音频属性和启动期队列策略，在生命周期结束时调用 `release()`。
- `com.robining.games.frame.weather.OpenWeatherClient(apiKey).current(lat, lon, language)` 按开尔文读取并返回摄氏温度。默认检查温度和图标，`strict = false` 允许不完整的数据，温度缺失时返回 NaN。`todayRange` 使用目的地时区。`OpenMeteoClient.fetch(lat, lon)` 返回可缓存的响应，交给 `OpenMeteoClient.parse(body)` 校验。同步网络调用须由宿主在 IO 线程发起，密钥、定位授权、缓存和 HTTP 429 重试由应用管理。
- `com.robining.games.map.RouteThumbnailCache` 缓存展示图，见 [地图接入](MAP_KEYS.md)。录制期间的服务和唤醒锁策略见各宿主的 `AppForegroundService` 子类。

真实输入回归使用相邻 Speedometer 目录的 `验证产物/speed-datasets` 和 `SpeedometerHarmony/.local-recordings`。独立构建缺少这些输入时回放可跳过。验收必须显式指定数据目录并强制运行，输入缺失会失败。检查 `SpeedDatasetBenchmarkTest` 的 XML，要求未跳过且包含 78 条 `REPLAY_METRICS`。

```sh
SPEED_DATASETS_DIR="$PWD/../Speedometer/验证产物/speed-datasets" ./gradlew :trajectory:test :ilocation:testDebugUnitTest --rerun-tasks
```

### 设置页标题与行内数字编辑

引入 `com.github.karsonluos.agame-common:sportui:v2.29.2`，在 `SportUiTheme` 内使用。`SportSettingsHeader` 接收标题和返回动作，宿主控制安全区和外间距。默认返回图标自动镜像，传入 `backIcon` 时使用向左的 Painter。标题、按钮和输入框取 `LocalSportPalette`。`settingsCard` 和 `settingsField` 是 `SportUiPalette` 的扩展属性，位于 `com.robining.games.sportui.settings`。

```kotlin
@androidx.compose.runtime.Composable
fun NumberPreference(
    title: String,
    label: String,
    current: Int,
    onBack: () -> Unit,
    save: (Int) -> Unit,
) {
    androidx.compose.foundation.layout.Column {
        com.robining.games.sportui.settings.SportSettingsHeader(title, onBack)
        com.robining.games.sportui.settings.SportNumberSetting(label, current, onCommit = { input ->
            input.toIntOrNull()?.takeIf { it >= 0 && it != current }?.let(save)
        })
    }
}
```

`SportNumberSetting` 仅保留未提交的数字草稿。结束编辑、失焦或组件离开组合时，当前草稿只提交一次，包括空串。宿主校验范围并将生效值传回 `current`。请保持编辑行稳定挂载，动态列表应使用稳定的键。保存不应触发导航。地图覆盖物仍用地图材质。

### 权限中心的相机行

在 `SportPermissionSettingsScreen` 的分组里添加 `settings.SportPermissionItem`。宿主自行声明 `android.permission.CAMERA` 并使用本地化标题和用途。页面显示只查询状态。点击后与打卡和水印相机复用申请历史。未授权时申请，已授权或无法继续申请时打开应用设置。系统回调和回前台都会刷新。指定 `onClick` 时以宿主处理为准，空标题或空用途只打开设置。

```kotlin
import com.robining.games.sportui.settings.SportPermissionItem
import com.robining.games.sportui.settings.SportPermissionKind

val cameraRow = SportPermissionItem(
    kind = SportPermissionKind.CAMERA,
    title = "相机",
    description = "用于标记点照片、水印相机与头像拍摄",
)
```

### 记录上限弹窗

宿主在新建前按产品配置检查实录数量，命中上限时显示独立窗口。使用当前页面或全屏地图的实际明暗。系统不支持窗口模糊时，组件自动提高背景不透明度。文案由宿主按语言和 `sportProfile.freeTrackLimit` 格式化。组件不读数据库，也不发起购买。

```kotlin
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.robining.games.sportui.dialog.SportRecordingLimitDialog
import com.robining.games.sportui.glass.GlassScene

@Composable
fun LimitPrompt(
    scene: GlassScene, light: Boolean, limit: Long,
    close: () -> Unit, showUpgradeIfEligible: () -> Unit,
) {
    SportRecordingLimitDialog(
        title = "轨迹已达上限",
        message = "免费版最多可保存 $limit 条轨迹。",
        upgradeLabel = "升级高级版", cancelLabel = "取消",
        scene = scene, light = light,
        accent = Color(0xFF1E60E2), onAccent = Color.White,
        onDismiss = close,
        onUpgrade = {
            close()
            showUpgradeIfEligible()
        },
    )
}
```

### 状态栏和系统导航栏分开取色

`SportSystemBars(lightBackground)` 继续用于上下背景相同的页面。照片、品牌色头图覆盖状态栏且下方是浅色内容时，使用两参数重载。参数表示背景亮度，true 对应深色系统文字和图标。应用的 TabBar 仍用其所在背景取色。

```kotlin
import androidx.compose.runtime.Composable
import com.robining.games.sportui.glass.SportSystemBars

@Composable
fun ProfileBars(pageLight: Boolean, darkCoverVisible: Boolean) {
    SportSystemBars(
        lightStatusBackground = pageLight && !darkCoverVisible,
        lightNavigationBackground = pageLight,
    )
}
```

在同一位置调用一次即可。覆盖页关闭后恢复下面页面最新的两个值。全屏地图仍用地图图层的有效明暗传给单参数接口。

### 独立玻璃弹窗

`:sportui` 的 `SportGlassDialogWindow` 使用独立的 Compose Dialog。示例为浅色弹窗。宿主按页面或地图的有效明暗传入两种包含透明度的底色、边框与导航栏明暗。Android 12 及以上系统允许跨窗口模糊时使用 `blurred`。低版本、系统关闭模糊或半径为零时使用 `fallback`。

```kotlin
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.robining.games.sportui.dialog.SportDialogGlass
import com.robining.games.sportui.dialog.SportDialogPlacement
import com.robining.games.sportui.dialog.SportGlassDialogWindow

@Composable
fun Notice(message: String, close: () -> Unit) {
    val glass = SportDialogGlass(
        blurred = Color(0x99FFFFFF), fallback = Color(0xF2FFFFFF),
        border = Color.White, lightBackground = true,
    )
    SportGlassDialogWindow(SportDialogPlacement.Center, glass, close) {
        Text(message, color = Color.Black)
    }
}
```

| `SportDialogPlacement` | 行为 |
|---|---|
| `Center` | 平台默认宽度、居中，内容留白 24 dp |
| `Bottom` | 底部对齐、避让导航栏和输入法，内容无需重复添加安全区 |
| `Dropdown(topOffset = 52.dp)` | 从状态栏下方向下偏移，默认宽 240 dp |
| `Popup(topPx = y)` | 相对屏幕顶端的物理像素，空值或负数居中，默认宽 248 dp |

`Popup` 的位置由宿主根据目标和可用空间计算。下拉与锚定菜单默认距末端 16 dp。关闭时由宿主移除组件。已有页面内 Haze 菜单可以继续使用 `SportGlassPopupMenu`。

### 定时记录（无 UI）

`:sportcore` 的 `RecordingInterval<T>` 只管理候选位置和写入间隔。每次录制独占一个实例。由宿主在同一个串行上下文处理定位和定时回调，传入同一单调时钟的毫秒值。

```kotlin
import com.robining.games.sportcore.RecordingInterval

val interval = RecordingInterval<String>()
interval.recorded("A", 1_000L) // 宿主已写入首点
interval.observe("B")          // 新位置已通过质量检查
val point = interval.due(5, 6_000L)
if (point != null) {
    // 用当前 UTC 时间写入 point，成功接纳后立即更新进度
    interval.recorded(point, 6_000L)
}
interval.observe(null) // 暂停复用，保留上次写入时间
interval.reset()       // 结束或需要新起点时清除状态
```

`due` 只读，间隔为零时返回空。宿主负责权限、定位质量与持久化。复用位置时不要将定时器事件当作新的传感器测量。

### 单选底部面板

在页面根 `Box` 中按需挂载 `SportChoiceSheet`，让面板与主内容同级。产品给出有序的唯一值列表和本地化标签。`selected` 可空，标签可重复。支持 `surface`、`foreground`、`secondary`、`accent`、`divider` 五种颜色覆盖，默认使用 `LocalSportPalette`。复用普通页面玻璃和安全区，长列表可滚动。

```kotlin
import androidx.compose.runtime.*
import com.robining.games.sportui.dialog.SportChoiceSheet

@Composable
fun IntervalPicker(value: Int, close: () -> Unit, save: (Int) -> Unit) {
    SportChoiceSheet(
        title = "间隔", cancelLabel = "取消",
        options = listOf(0, 15, 60), selected = value,
        label = { if (it == 0) "关闭" else "$it 秒" },
        onDismiss = close,
    ) { seconds ->
        close()
        save(seconds)
    }
}
```

`onSelect` 接收原始值。取消、遮罩和返回只触发 `onDismiss`。一次挂载只有一个终态，两条路径都应移除组件。保存、试用、付费墙和语言切换由宿主处理。重新打开时再挂载，避免复用上次已结束的会话。

### 地图与覆盖层共用外观

仅无 UI 逻辑时，在 `:sportcore` 调用 `com.robining.games.sportcore.resolveMapSurface`，结果为 `MapSurface`。已用 `:sportui` 的页面可直接得到 `:imap` 的 `MapAppearance`。旧 `resolveMapGlassLight` 仍返回布尔值。

```kotlin
import com.robining.games.map.MapAppearance
import com.robining.games.sportui.glass.resolveMapAppearance

val appearance = resolveMapAppearance(
    themeLight = false, styleLight = null,
    satellite = true, hybrid = false, tilesLight = true,
)
val lightControlsBackground = appearance == MapAppearance.LIGHT // 浅色瓦片覆盖卫星图
```

将 `appearance` 传给地图，使用同一结果设置全屏地图上的玻璃、状态栏和底栏。`tilesLight` 只在有明确明暗的瓦片覆盖时传值，宿主仍负责加载瓦片。优先级为瓦片、混合、卫星、指定样式、跟随主题。切回原生地图时移除瓦片覆盖，保留用户选择的图层。小地图预览不接管整页栏色。

### 运动配置与海拔请求（v2.24.0）

可单独使用 `sportcore`。`sportui` 通过 implementation 引入该模块，在宿主源码中直接使用类型时显式声明依赖。`sportcore` 使用 JVM 17，无 Compose、Android SDK、定位或商业 SDK 依赖。

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.29.2")
// 需要 Compose 页面时才添加
implementation("com.github.karsonluos.agame-common:sportui:v2.29.2")
```

```kotlin
import com.robining.games.sportcore.*

val profile = SportProfile(listOf("map", "history"), "map", 2L, AltitudeAccess.PREMIUM)
val navigation = SportNavigation(profile, listOf("history", "map"), mapRoute = "map")
val indices = navigation.tabOrder // [1, 0]
val firstNativeTab = navigation.launchTab(requested = null, restored = null) // 1
val canStart = profile.canRecord(premium = false, saved = 1L)
val queries = AltitudeQueryController()
val requestId = queries.begin()
val accepted = queries.complete(requestId, 0.0) { meters -> println(meters) }
```

每页一个控制器，所有命令和完成回调在同一串行调度器执行。重新选点调用 begin，离开调用 invalidate。complete 仅接受最新请求一次，失败或非有限结果传 null，0 与负数保留。`SportAltitudeQueryScreen` 已内置控制器。只有成功回调 `onAltitudeResolved` 执行扣次、标记写入等副作用，数据获取回调保持只读。

`AltitudeAccess.HOST` 只适用于已在入口完成判定的宿主。`PREMIUM` 要求会员，`BALANCE_OR_PREMIUM` 也允许有可用余额的非会员。会员与计数由宿主传入，`withinFreeLimit` 不读写账本。`workoutUiLocationSource` 返回 NONE、PREVIEW 或 TRACKING_SERVICE，不自行申请权限或启动采样。[三款应用生成与验证](miaozhi/sport-profiles/README.md)。

### 录制开始和结束

```kotlin
import com.robining.games.sportcore.RecordingAccess
import com.robining.games.sportcore.recordingAccess
import com.robining.games.sportcore.canOpenRecordedTrack

fun ready(location: Boolean, service: Boolean, optional: Boolean, reviewed: Boolean): Boolean =
    recordingAccess(location, service, optional, reviewed) == RecordingAccess.READY

fun openAfterSave(id: Long, hasValidPoint: Boolean, detailVisible: Boolean): Boolean =
    canOpenRecordedTrack(id, hasValidPoint, detailVisible)
```

`recordingAccess` 按优先级返回 `LOCATION_REQUIRED`、`SERVICE_REQUIRED`、`REVIEW_OPTIONAL` 或 `READY`。宿主按平台合并当前可选项授权状态，不使用可选项时传 `optionalGranted = true`。用户已看过可选用途后可传 `optionalReviewed = true`。仍需在用户主动开始时复查额度和必选项。该函数不申请权限、不写偏好、不启动服务。结束时等待写入完成再判断，`canOpenRecordedTrack` 要求正 ID、宿主提供的有效点标志和详情未显示。两者均可只依赖 `sportcore`。

`RecordingMarker()` 适合以当前进程最近一次有效定位为跳转依据的宿主。由定位服务持有，只有收到真实定位时才调用 `observe(latitude, longitude)`。在用户停止时读取 `hasFix`，写入成功后将快照传给 `canOpenRecordedTrack` 的 `hasValidPoint`。不要在收到坐标前传入默认零值。它不缓存坐标，不能代替新鲜度、授权或真实轨迹点校验。

### 配置化菜单与录制动作

```kotlin
import androidx.compose.runtime.Composable
import com.robining.games.sportcore.SportMenu
import com.robining.games.sportui.dialog.SportConfiguredPopup
import com.robining.games.sportui.dialog.SportPopupAction

@Composable
fun Actions(open: Boolean, close: () -> Unit, light: Boolean,
            menu: SportMenu, items: List<SportPopupAction>) {
    SportConfiguredPopup(expanded = open, onDismissRequest = close,
        menu = menu, items = items, light = light)
}
```

无 UI 时用 `SportMenu(listOf(listOf("a"), listOf("b"))).resolve(listOf("b"))`，只返回 `SportMenuSlot("b", false)`。省略可用列表表示全部，空集合表示无可用项。配置及动作绑定 ID 各自唯一。菜单不持有资源、权限或导航。`SportConfiguredPopup` 接收宿主本地化的 `items`，可按 ID 提供 `drawables`。空结果关闭菜单。全屏地图传 `scene = GlassScene.FULLSCREEN_MAP` 与实际地图亮暗，普通页使用默认 PAGE。弹窗挂在锚点的 Box 内，避开被采样背景。

录制控件用 `com.robining.games.sportui.tracks.sportRecordingActions(isPaused, labels, onPauseRecording, onResumeRecording, onStopRecording)` 构建动作，`labels` 为 `SportRecordActionLabels`。宿主负责录制服务与结束确认。产品配置参见[菜单登记表](miaozhi/sport-profiles/README.md)。

### 锚定录制弹窗

```kotlin
import androidx.compose.runtime.Composable
import com.robining.games.sportui.dialog.SportRecordingPopup
import com.robining.games.sportui.tracks.SportRecordActionLabels

@Composable
fun CapsuleMenu(open: Boolean, paused: Boolean, labels: SportRecordActionLabels,
                close: () -> Unit, pause: () -> Unit, resume: () -> Unit,
                finish: () -> Unit, light: Boolean) {
    SportRecordingPopup(open, paused, labels, close, pause, resume, finish, light)
}
```

放在录制按钮外层的 Box 中。默认使用独立 Popup、页面玻璃和普通结束色。暂停时读取 `labels.paused`，`labels.cancel` 为空时隐藏取消行，取消只关闭菜单。危险色传 `finishDestructive = true`。全屏地图传 `scene = GlassScene.FULLSCREEN_MAP` 与地图亮暗。需同窗口模糊时，在背景采样层外传 `inWindowOverlay = true`、`anchorBounds`（窗口像素矩形）和 `hazeState`。`SportMapScreen` 已按此方式接入。旧的 `SportRecordActionPopover` 保留。

`SportMessageDialog` 的 `title` 为空或仅有空白时不占标题高度，可用于只有消息与确认按钮的信息提示。新建记录已达上限时使用 `SportRecordingLimitDialog`。

### 权限申请、信息框与菜单

`sportcore.decidePermissionRequestAction(alreadySatisfied, requestablePermissionCount, settingsOnly)` 只决定下一步。已满足返回 `COMPLETE`，需要设置或没有可申请项时返回 `OPEN_SETTINGS`，其他情况返回 `REQUEST_SYSTEM`。`needsPermissionSettings(requestedBefore, canShowRationale)` 要求有申请记录，首次申请时不能只按系统的 rationale 值判断。

`sportui.settings.rememberSportPermissionRequest` 用于**单个**运行时权限。宿主按平台版本决定是否需要申请，在自己的 Manifest 声明权限并提供本地化文案。示例在有 Activity 的 Compose 页面中调用。

```kotlin
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.robining.games.sportui.dialog.SportMessageDialog
import com.robining.games.sportui.settings.rememberSportPermissionRequest

@Composable
fun CameraEntry(onReady: () -> Unit) {
    val access = rememberSportPermissionRequest(
        permission = android.Manifest.permission.CAMERA,
        onResult = { if (it) onReady() },
    ) { settings, confirm, cancel ->
        SportMessageDialog(
            title = "拍照", message = "使用相机拍摄照片。",
            confirmLabel = if (settings) "去设置" else "继续",
            cancelLabel = "取消", onConfirm = confirm, onDismiss = cancel,
        )
    }
    Button(onClick = access.request, enabled = !access.active) { Text("拍照") }
}
```

同一实例同时只接受一次请求。已授权直接回调。取消用途说明只关闭提示，不触发系统申请或结果回调。系统申请回调后在私有偏好 `sportui_permission_requests` 按权限名记录申请历史。权限结果始终重新读取。只在用户确认后打开应用设置，打开页面不算授权。申请期间保持组件挂载，避免在列表中切换到不同权限时复用同一实例。

- `dialog.SportMessageDialog` 省略 `cancelLabel` 即为单按钮信息框，确认只调用 `onConfirm`，宿主负责关闭。
- `SportGlassPopupMenu` 内容插槽可用 `SportMenuRows`，每个 `SportMenuEntry` 传稳定 id、标题、drawable 和动作，可设置 `dividerBefore`、`enabled`。启用项先收起再执行。
- `SportPermissionSheet` 使用 `SportPermissionColors` 与 `SportPermissionItem`。按钮按 `required` 和 `busy` 控制。用户点击已完整展示用途的权限行时，直接触发该项系统申请或打开对应的系统设置。不要再次弹出相同用途。独立功能入口保留权限名和用途说明，操作目标写在按钮上。`SportPermissionSwitch` 可嵌入自定义面板。宿主负责前后台定位顺序、通知总开关、重读授权和实际启动条件。禁止将多项定位拆成多个独立单权限入口。

#### 逐项授权清单

同一用途的一组开关可以用 `SportPermissionChecklist`。适合运动识别与通知，或前台与后台定位。宿主提供本地化文本、持久化的已申请键和业务回调。对话框挂载期间保持行类型和申请对象稳定，关闭后卸载。每行都要说明用途，点击已说明用途的开关才会申请。授权后开关为只读并保留强调色。只能通过设置处理时，用行内 `settingsLabel` 按钮替代开关，点击后进入系统设置。显示后若状态改变，本次点击只刷新。从后台回来和收到系统回调时仅刷新。用户点完成后，所有必选项通过二次检查才调用 `onDone`。

```kotlin
import androidx.compose.runtime.Composable
import com.robining.games.sportui.settings.*

@Composable
fun TrackingChecklist(
    channelId: String,
    requestedBefore: (String) -> Boolean,
    onRequested: (Set<String>) -> Unit,
    close: () -> Unit,
    onReady: () -> Unit,
) {
    SportPermissionChecklist(
        title = "计步权限", message = "以下权限用于持续计步", hint = "点开关申请对应权限",
        rows = listOf(
            SportPermissionCheck(SportPermissionKind.ACTIVITY_RECOGNITION, "运动", "读取步数变化"),
            SportPermissionCheck(SportPermissionKind.NOTIFICATION, "通知", "显示计步服务运行状态"),
        ),
        notificationChannelId = channelId,
        settingsLabel = "前往设置", cancelLabel = "暂不", doneLabel = "完成",
        requestedBefore = requestedBefore, onRequested = onRequested,
        onDismiss = close, onDone = { close(); onReady() },
    )
}
```

支持 `ACTIVITY_RECOGNITION`、`NOTIFICATION`、`CAMERA`、`LOCATION` 和 `BACKGROUND_LOCATION`，每种最多一行。`required = false` 可用于可选项，请在文案中说明。前台定位接受大概位置，后台定位必须同时提供前台行，设置 `prerequisiteHint` 可提示前置条件。需要精确位置时使用下方分组 API。未传通知渠道时清单只校验运行时权限，传入服务实际渠道 ID 时还校验应用通知开关和渠道。尚未创建的渠道不按用户关闭处理。`onRequested` 仅接收系统返回的权限键，拒绝也应记录，说明框被取消和设置跳转均不写历史。

独立页面可以用 `SportPermissionHelper.notificationState(context, channelId)` 的 `ready` 和 `status`。`openNotificationSettings(context, channelId)` 优先处理应用级开关，仅渠道被禁用时直达渠道，失败依次尝试应用通知设置和应用详情。需要 Activity Result 时用 `notificationSettingsIntents` 获取同样顺序的候选项。`sportcore` 可独立调用 `permissionRowAction` 和 `notificationDestination`，不读取 Android 状态、不申请权限。`REFRESH` 不触发授权、跳转或后续业务。

#### 聚合权限面板的玻璃外观

保留原有 `SportPermissionSheet` 调用。需要场景玻璃时使用带 `glass` 参数的重载，传入底层内容的 `HazeState`。将面板与背景采样区并列，避免递归采样。未提供采样状态时使用同一色调的半透明降级表面。以下示例使用示意颜色和文案，宿主传入符合实际用途的本地化资源和真实授权状态。

```kotlin
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.robining.games.sportui.dialog.SportPermissionGlass
import com.robining.games.sportui.dialog.SportPermissionItem
import com.robining.games.sportui.dialog.SportPermissionSheet
import com.robining.games.sportui.glass.GlassScene
import dev.chrisbanes.haze.HazeState

@Composable
fun RecordPermissions(
    items: List<SportPermissionItem>, busy: Boolean, scene: GlassScene, light: Boolean,
    haze: HazeState?, cancel: () -> Unit, checkAndStart: () -> Unit,
) {
    val glass = SportPermissionGlass(scene, light, haze)
    SportPermissionSheet(
        title = "录制权限", prefix = "可在", pathText = "系统设置", suffix = "中调整。",
        requiredLabel = "必选", optionalLabel = "可选", cancelLabel = "取消", confirmLabel = "开始",
        items = items, busy = busy, glass = glass,
        colors = glass.colors(if (light) Color(0xFF0069A8) else Color(0xFF00D8FF),
            if (light) Color.White else Color.Black),
        onCancel = cancel, onContinue = checkAndStart,
    )
}
```

`GlassRole.DIALOG` 和 `dialogGlassAppearance(scene, light)` 适用于遮罩上的文本弹层。全屏地图传 `GlassScene.FULLSCREEN_MAP` 与有效图层亮暗，普通页用 `PAGE` 和当前页面亮暗。`busy` 期间禁用开关和继续，保留取消与系统返回。关闭时宿主应清除待继续的动作。恢复前台只刷新开关，实际开始时再次检查额度、必选权限和定位服务。

#### 同一用途的一组权限

`rememberSportPermissionGroupRequest` 处理用途说明、取消、系统请求、应用详情设置和返回复查。传入稳定的权限列表，宿主保留已有申请历史。下面以允许大致位置的地图为例，示例文案在发布前替换为本地化资源。

```kotlin
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.robining.games.sportui.dialog.SportMessageDialog
import com.robining.games.sportui.settings.rememberSportPermissionGroupRequest

@Composable
fun LocateButton(
    asked: (String) -> Boolean,
    saveAsked: (Set<String>) -> Unit,
    onLocatedAccess: (Boolean) -> Unit,
) {
    val access = rememberSportPermissionGroupRequest(
        permissions = listOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION),
        acceptAny = true,
        requestedBefore = asked,
        onRequested = saveAsked,
        onResult = onLocatedAccess,
    ) { settings, confirm, cancel ->
        SportMessageDialog(
            title = "地图定位", message = "使用大致位置将地图移到你所在区域。",
            confirmLabel = if (settings) "去设置" else "继续",
            cancelLabel = "取消", onConfirm = confirm, onDismiss = cancel,
        )
    }
    Button(onClick = access.request, enabled = !access.active) { Text("定位") }
}
```

- `acceptAny` 默认 false，要求全部满足。只需大致位置且无需向用户提供精度选择时，可单独传粗略定位。空列表视为当前系统无需申请。后台定位必须在前台授权后另行说明和申请，禁止混在同一组。
- `onRequested` 只接收非空系统回调中的权限名。取消说明仅回调可选的 `onCancel`。若确认前目标在设置和系统弹窗之间改变，返回 false，等待用户重新触发。业务继续前仍需检查定位服务、通知总开关等条件。
- 自有启动器调用 `planSportPermissions(context, permissions, acceptAny, requestedBefore)`，按 `satisfied`、`opensSettings`、`runtimePermissions` 分流。确认时重新读取。`sportRuntimePermissionBatch` 会为精确定位补齐粗略定位且保留其他项。自有启动器保存本次 `upgradingPrecision`，在权限回调里调用 `recordSportPermissionResult(context, grants, upgradingPrecision)` 并更新原有历史。Compose 公共启动器自动记录。仅在 `sportui_permission_requests` 保存精度升级是否被拒绝，不存位置。系统返回后再次判断实际授权。

### 系统栏与弹层

`com.robining.games.sportui.glass.SportSystemBars(lightBackground)` 在 Compose 页面内调用，浅色背景传 true。每个窗口独立记录初始状态栏和导航栏明暗，按组合挂载顺序处理。底层页面重组只更新自己的颜色。退出最后一层后恢复窗口原值。透明背景、布局与系统栏显示隐藏由宿主负责，避免主题层或弹层再手动恢复旧颜色。

### 公共底栏与稳定路由

`SportNavigation` 只依赖核心。`launchTab` 按有效请求、恢复值、配置首屏依次选择。传给 `isMap` 和 `shouldSwitch` 的都是原生编号。宿主先解析当前可见页面的明暗，再同步设置系统栏、外层玻璃和底栏前景。下例在外层已有主题玻璃的情况下使用。

```kotlin
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportcore.SportNavigation
import com.robining.games.sportui.navigation.*

@Composable
fun RootTabs(nav: SportNavigation, nativeItems: List<SportTabItem>, selected: Int,
             accent: Color, foreground: Color, onChange: (Int) -> Unit) {
    SportTabBar(
        items = nav.tabOrder.map { nativeItems[it] },
        selectedTab = selected,
        style = SportTabBarStyle(accent, foreground, foreground.copy(alpha = .1f),
            iconSize = 24.dp, labelSize = 11.sp, gap = 2.dp),
        onSelect = { if (nav.shouldSwitch(selected, it)) onChange(it) },
        modifier = Modifier.fillMaxWidth().height(56.dp),
    )
}
```

`nativeItems` 按登记顺序传入 `SportTabItem(nativeIndex, label, icon)`，文字使用已解析的本地化字符串，图标使用 drawable 资源 ID。`compactSelection`、`selectionBorder`、`minLabelSize`、`ripple` 分别控制紧凑选中态、描边、最小字号和点击涟漪。三款宿主由 schema 5 生成尺寸，详见[产品配置](miaozhi/sport-profiles/README.md)。

### 记录距离与播报

```kotlin
import com.robining.games.sportcore.*

val policy = DistanceReportPolicy(DistanceReportMode.CURRENT_DISTANCE)
val tracker = DistanceReportTracker(policy)
tracker.beginRecording(restored = 35)
val quiet = tracker.evaluate(40_000.0, interval = 10, unitsPerMeter = 0.001) // null
val spoken = tracker.evaluate(45_000.0, 10, 0.001) // 45
tracker.resetProgress() // 仅重置播报进度
val progress = tracker.progressMeters // 0.0

// 持久化周期序号的宿主可直接评估，不修改传入的游标
val milestones = DistanceReportPolicy(DistanceReportMode.MILESTONE_INDEX)
val ordinal = milestones.next(1_800.0, interval = 500, previous = 0.0, baselineMeters = 250.0) // 3
```

`CURRENT_DISTANCE` 返回满足间隔的当前整数距离，`INTERVAL_BOUNDARY` 返回最新跨过的间隔倍数。两者游标都是显示距离。`MILESTONE_INDEX` 的游标是周期序号。`interval` 使用实际跨度，`unitsPerMeter` 是每米对应的显示单位数。每条记录独占一个 tracker，串行传入已采纳轨迹的累计米数。暂停传 `paused = true`。关闭时传 0 仍更新米数。`resetInterval()` 清游标，`resetProgress()` 从最近一次采纳的位置重新计量。修改设置可递增 `revision`，还原断点时只恢复同一记录、单位与档位的游标。由宿主控制权限、会员门禁、发声和持久化。需等待 TTS 接受后才提交游标的宿主直接用 `policy.next`。

#### 海拔查询页面与无 UI 接入

`AltitudeQueryController.parseCoordinate` 校验十进制度数的格式，`validPoint` 判断经纬度范围。`AltitudeSource` 定义视角和额度提示。`AUTOMATIC` 首次定位缩放 13.5，额度不足只显示状态。`MAP` 保持视角，`INPUT`、`CURRENT`、`MARKER` 聚焦 15.5，手动查询可弹升级提示。

只需网络能力时可单独依赖 `implementation("com.github.karsonluos.agame-common:frame:v2.29.2")`。由宿主核对用户授权、网络权限、第三方坐标传输告知和权益，传入 WGS84 经纬度。请求先访问 OpenTopoData SRTM30m，再尝试 Open-Meteo，最多三轮。无效输入或失败返回 null，取消向调用方传播。

```kotlin
import com.robining.games.frame.network.queryElevationMeters

suspend fun lookup(lat: Double, lon: Double): Double? = queryElevationMeters(lat, lon)
```

Compose 宿主给 `SportAltitudeQueryScreen` 传 `onQueryAltitude = { queryElevationMeters(it.latitude, it.longitude) }`。未提供 `markerForPoint` 时显示默认图钉。提供 `onUpgradeClick` 且省略 `onQuotaExceeded` 时由公共页处理额度弹窗。通过 `canQuery` 提供实时权益，只在 `onAltitudeResolved` 扣除非会员余额或回写绑定点。手动选点会使上一请求失效。

#### 场景化玻璃

`:sportui` 的 `GlassScene.PAGE` 适用于普通页面，`FULLSCREEN_MAP` 适用于全屏地图上方的浮层。`GlassRole` 支持 CONTROL、PANEL、NAVIGATION、BANNER。非全屏页面仅嵌入地图缩略图时仍按普通页面处理。主题色由宿主覆盖，不写入无 UI 的 `sportcore`。

```kotlin
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import com.robining.games.sportui.glass.*
import dev.chrisbanes.haze.HazeState

fun navigationGlass(map: Boolean, light: Boolean, haze: HazeState?): Modifier {
    val scene = if (map) GlassScene.FULLSCREEN_MAP else GlassScene.PAGE
    return Modifier.sceneGlass(CircleShape, haze, scene, light, GlassRole.NAVIGATION)
}
```

地图传入 `resolveMapGlassLight(themeLight, styleLight, satellite, tilesLight)` 的结果。地图样式跟随系统时 `styleLight` 传 null，不使用专用瓦片时 `tilesLight` 传 null。固定瓦片优先于保留的卫星层状态。`glassAppearance(scene, light)` 给出表面色与前景色。`sceneGlass` 的 `appearance` 可以覆盖表面色和透明度，文本与图标由调用方用 `contentColor` 着色。

页面根部用 `val light = overlayLight(themeLight, mapLight.takeIf { fullScreenMap })`，把同一个 `light` 传给 `SportSystemBars(light)`、导航胶囊、图标和文字。传入 true 表示背景浅，系统前景使用深色。退出页面会恢复进入前的状态栏和系统导航栏。普通页面包括内嵌地图预览，不应继承隐藏地图的底图模式。一个窗口同一时刻只让前台页面设置系统栏。

需要固定描边的产品用 `frostedGlassSurface`。指定实际着色、降级色、边框画刷，可选高光和旧设备模糊。Haze 采样层放在浮层下方，避免文字和图标参与模糊。`hazeState = null` 可直接测试无采样的表现。示例与验收项见[六端映射](miaozhi/sport-profiles/README.md)。

### 3.1 基础框架（`:frame` / `:miaozhi`）

```kotlin
// 通用项目（仅需隐私/UMP 等基础能力，不含妙智游戏资产）
implementation("com.github.karsonluos.agame-common:frame:v2.29.2")

// 妙智自有游戏项目（自动传递 :frame，并在启动时自动注入妙智品牌链接、推荐列表与 <queries>）
implementation("com.github.karsonluos.agame-common:miaozhi:v2.29.2")
```

**通用项目自定义品牌链接与推荐列表（可选）**：

```kotlin
import com.robining.games.frame.common.GameCenter
import com.robining.games.frame.common.RecommendedApp

GameCenter.configure(
    privacyPolicyUrl = "https://example.com/privacy",
    termsOfServiceUrl = "https://example.com/terms",
    contactUsUrl = "https://example.com/contact",
    recommendedApps = listOf(
        RecommendedApp(
            nameResId = R.string.other_app_name,
            introduceResId = R.string.other_app_desc,
            iconResId = R.mipmap.other_app_icon,
            packageName = "com.example.otherapp",
        ),
    ),
)
```

**UMP GDPR 与隐私同意闸门**：

```kotlin
import com.robining.games.frame.managers.PrivacyManager
import com.robining.games.frame.managers.UmpGdprManager

// Application.onCreate() 中注册同意后回调
PrivacyManager.doAfterAgree {
    IAds.ready()
}

// 首页 Activity 中触发 UMP 表单
UmpGdprManager.request(activity) { canRequestAds ->
    if (canRequestAds) PrivacyManager.onAgree()
}
```

> **Manifest 注意事项**：
> - `:frame` 声明了 `androidx.core.content.FileProvider`（`authorities="${applicationId}.XProvider"`）。如果宿主也有自定义 `FileProvider`，请按标准方式用 `tools:replace="android:authorities"` 合并 `${applicationId}.fileprovider;${applicationId}.XProvider`。
> - `:frame` 不再向宿主合并存储权限或 `ACCESS_WIFI_STATE`，如业务需要请在宿主清单自行声明。

---

### 3.2 广告变现（`:iads` + `:admob_next_gen` / `:ads_admob` / `:ads_gromore` / `:ads_ylh`）

详细参数与生命周期说明见 [ADS_NEXT_GEN.md](./ADS_NEXT_GEN.md)。

```kotlin
// 推荐：GMA Next-Gen（minSdk >= 24，自动传递 :iads）
implementation("com.github.karsonluos.agame-common:admob-next-gen:v2.29.2")

// 或传统 AdMob（minSdk >= 23，自动传递 :iads）
// implementation("com.github.karsonluos.agame-common:ads-admob:v2.29.2")
```

**Manifest 配置**：

```xml
<meta-data
    android:name="com.google.android.gms.ads.APPLICATION_ID"
    android:value="${ADMOB_APP_ID}" />
```

**初始化与展示**：

```kotlin
import com.robining.games.ads.IAds
import com.robining.games.ads.nextgen.NextGenAdManager // 传统 AdMob 使用 com.robining.games.ads.Ads

// 1. Application.onCreate() 中预初始化（不依赖 :frame，不会在同意前拉取广告）
IAds.setProvider(NextGenAdManager)
IAds.preInit(
    application,
    IAds.Config(
        appId = BuildConfig.ADMOB_APP_ID,
        bannerId = BuildConfig.ADVERT_ID_BANNER,
        interstitialId = BuildConfig.ADVERT_ID_INTERSTITIAL,
        nativeId = BuildConfig.ADVERT_ID_NATIVE.takeIf { it.isNotBlank() },
        openId = BuildConfig.ADVERT_ID_OPEN,
        rewardId = BuildConfig.ADVERT_ID_REWARD,
        minIntervalInterstitialAd = 60_000,
        isValidOpenAdActivity = { activity -> activity is MainActivity },
        isPrivacyAgreed = { PrivacyManager.isAgree() },
        testDeviceIds = if (BuildConfig.DEBUG) listOf("YOUR_TEST_DEVICE_ID") else emptyList(),
    ),
)

// 2. 用户同意隐私/UMP 后启动广告 SDK
IAds.ready()

// 3. 展示插屏 / 激励 / 内嵌横幅
IAds.showInterstitialAd(object : IAds.InterstitialAdCallback {
    override fun onWatchCompleted() { /* 继续业务流程 */ }
})

IAds.showRewardAd(object : IAds.RewardAdCallback {
    override fun onWatchCompleted(gotReward: Boolean) {
        if (gotReward) { /* 发放奖励 */ }
    }
})

// 需在容器完成布局（width > 0）后调用，避免自适应横幅宽度算偏
IAds.showBannerAdIn(bannerContainer, BuildConfig.ADVERT_ID_BANNER)
```

**中国区广告实现（`:ads_gromore` / `:ads_ylh`）**：

详细版本矩阵与注意事项见 [ADS_CN_DOCS.md](./ADS_CN_DOCS.md)。

```kotlin
// 穿山甲融合 SDK（minSdk >= 24，需在 settings.gradle.kts 添加 https://artifact.bytedance.com/repository/pangle）
implementation("com.github.karsonluos.agame-common:ads-gromore:v2.29.10")

// 或优量汇 / GDT（minSdk >= 23，Maven Central 直出，内置 GDTFileProvider）
// implementation("com.github.karsonluos.agame-common:ads-ylh:v2.29.10")
```

```kotlin
import com.robining.games.ads.IAds
import com.robining.games.ads.gromore.GroMoreAdManager // 或 com.robining.games.ads.ylh.YlhAdManager

// 1. Application.onCreate() 预初始化（不会在隐私同意前调用 start() 或采集个人信息）
IAds.setProvider(GroMoreAdManager)
IAds.preInit(
    application,
    IAds.Config(
        appId = BuildConfig.GROMORE_APP_ID,
        bannerId = BuildConfig.AD_BANNER_ID,
        interstitialId = BuildConfig.AD_INTERSTITIAL_ID,
        nativeId = BuildConfig.AD_NATIVE_ID,
        openId = BuildConfig.AD_OPEN_ID,
        rewardId = BuildConfig.AD_REWARD_ID,
        isPrivacyAgreed = { PrivacyManager.isAgree() },
    ),
)

// 2. 用户明确同意隐私政策后再启动 SDK 并拉取广告
IAds.ready()
```

> **中国区广告接入注意事项**：
> - **渠道隔离**：请通过 Gradle `productFlavor` 隔离海外（`:admob_next_gen` / `:ads_admob`）与国内（`:ads_gromore` / `:ads_ylh`），切勿将中国区广告 SDK 打包进 Google Play 渠道。
> - **Manifest 合并**：优量汇 AAR 内置 `android:allowBackup="false"`，若宿主 `<application>` 为 `android:allowBackup="true"`，请在宿主 `AndroidManifest.xml` 中增加 `tools:replace="android:allowBackup"`。
> - **架构与最低版本**：`:ads_gromore`（7.9.2.3）要求 `minSdk >= 24`，且 74xx+ 官方默认仅提供 `arm64-v8a`；另注意穿山甲官方 AAR 会自动合并 `QUERY_ALL_PACKAGES`、`REQUEST_INSTALL_PACKAGES`、`WRITE/READ_EXTERNAL_STORAGE` 等权限，国内商店审核若无需相关能力，请在宿主 `AndroidManifest.xml` 按需使用 `tools:node="remove"` 移除。
> - **高级隐私开关**：需要透传 `useMediation`、`customController`、`allowPersonalizedAds` 或优量汇 `agreeReadDeviceId`/`agreeReadAndroidId` 时，可直接调用 `GroMoreAdManager.preInit(application, GroMoreAdManager.Config(...))` 或 `YlhAdManager.preInit(application, YlhAdManager.Config(...))`。
> - **与 `:iads` 的 4 点行为差异（业务代码与 `:adsui` 均无需改动）**：
>   1. `IAds.RequestOptions` 与 `testDeviceIds` 在国内两家实现中会被静默忽略，测试需使用各自后台的测试广告位/测试设备（穿山甲可传 `GroMoreAdManager.Config(debug = true)`）。
>   2. **原生广告需建模板位**：`:ads_gromore`（GroMore 统一 `loadFeedAd` / `TTFeedAd` 模板渲染，Medium 260dp / Small 120dp）与 `:ads_ylh`（`NativeExpressAD`，`FULL_WIDTH × AUTO_HEIGHT`）均走平台模板渲染，后台勿建自渲染代码位。
>   3. **开屏承载容器**：`showOpenAd()` 会自动在当前前台 Activity 的 `android.R.id.content` 上叠加全屏 `FrameLayout` 并在关闭时移除，确保 `isValidOpenAdActivity` 放行目标页面。
>   4. **预加载时机（前台 Activity 要求）**：穿山甲 GroMore `createAdNative(activity)` 与优量汇 `UnifiedBannerView` / `UnifiedInterstitialAD` / `NativeExpressAD` 均要求 `Activity` 上下文；若 `ready()` 在 `Application.onCreate()` 阶段时尚无前台 Activity，两者都会在 `AdProcessObserver` 监听到前台恢复后自动补拉。

---

### 3.3 应用内购买（`:ipay` + `:gpay` / `:mipay` / `:honorpay` / `:cnpay`）

报价与优惠模型详见 [PAY_OFFERS.md](./PAY_OFFERS.md)。

```kotlin
// 自动传递 :ipay，无需额外依赖 :frame
implementation("com.github.karsonluos.agame-common:gpay:v2.29.2")
// IPay.startPay 需要 FragmentActivity
implementation("androidx.fragment:fragment-ktx:1.8.9")
```

**初始化、查价、购买与恢复**：

```kotlin
import com.robining.games.gpay.GPayException
import com.robining.games.ipay.IPay
import com.robining.games.ipay.IPayManager

// 1. 监听已拥有商品集合（只读 LiveData<Set<String>>）
IPayManager.ownProductIdsLiveData.observeForever { ownedIds ->
    val isPremium = "premium" in ownedIds
}

// 2. Application.onCreate() 中初始化（默认开启 androidx.startup 时 GPay 自动注册）
//    若宿主禁用了 androidx.startup，请调用 GPay.init(application, configuration) 并 IPayManager.register(GPay)
IPayManager.init(configuration)

// 3. 查询商品与可选优惠（所有商品详情统一提供 detail.offers）
val detail = IPayManager.queryDetail(premiumProduct).getOrThrow() ?: return
val offer = detail.offers.firstOrNull { it.discount != null } ?: detail.offers.firstOrNull() ?: return

// 4. 发起购买（强类型 PayOffer / PayToken，不暴露 BillingClient 内部类型）
IPayManager.startPay(fragmentActivity, premiumProduct, offer)
    .onFailure { error ->
        if (error is GPayException) {
            val code = error.responseCode // Google BillingResponseCode 整数码
        }
    }

// 5. 恢复购买
IPayManager.restoreAllPurchases()
```

**多厂商接入与兼容注意事项（`:gpay` / `:mipay` / `:honorpay`）**：

三个实现模块均完整实现 `:ipay` 契约并自动注册到 `IPayManager`，宿主现有的 `IPayManager`、`PaywallSession`、`NonConsumableEntitlementManager` 和 `:paywallui` 业务代码无需改动，但各厂商存在以下前置差异：

1. **按渠道 `productFlavor` 隔离引入**：`:gpay`、`:mipay`、`:honorpay` 都会在 `androidx.startup` 阶段调用 `IPayManager.register(...)`。正式打包建议每个渠道 flavor 仅引入对应一家实现：
   ```kotlin
   googleImplementation("com.github.karsonluos.agame-common:gpay:v2.29.10")
   xiaomiImplementation("com.github.karsonluos.agame-common:mipay:v2.29.10")
   honorImplementation("com.github.karsonluos.agame-common:honorpay:v2.29.10")
   ```
   若同一 APK 中同时引入多个实现模块，请在 `Application.onCreate()` 中显式调用 `IPayManager.register(...)` 指定当前生效的支付实现。
2. **小米（`:mipay`，`com.xiaomi.ecosys:iap:1.6.0`）注意事项**：
   - **不支持订阅**：小米官方独立 IAP 仅支持消耗型（`IN_APP_CONSUME`）与非消耗型（`IN_APP`）；传入 `IProductType.SUBSCRIPTION` 时 `queryDetail` / `queryDetails` 会安全返回 `null`，不会抛异常。
   - **隐私合规前置**：模块内部禁止静默同意隐私；宿主必须在用户真实同意隐私政策后显式调用 `MiPay.onUserAgreed(context)`，否则小米 SDK 会返回 `-10005`。
   - **Manifest 占位符与 Maven 凭证**：宿主 `build.gradle.kts` 需配置带 `mi_` 前缀的 `manifestPlaceholders["MI_IAP_APP_ID"]` 与 `manifestPlaceholders["MI_IAP_APP_KEY"]`（并在 `settings.gradle.kts` 配置小米官方 Maven 仓 `https://repos.xiaomi.com/maven`；本仓库通过 Gradle 属性或环境变量 `MI_MAVEN_PASSWORD`（可选 `MI_MAVEN_USERNAME`，默认 `mi-gamesdk`）读取鉴权凭证，请勿硬编码入库）。
   - **前台 Activity 要求**：小米 SDK 的查价与恢复接口均需 `Activity`。模块已通过 `ActivityLifecycleCallbacks` 自动跟踪当前前台 `Activity`，只需确保在首个 `Activity` 创建后再调用 `queryDetail` / `restoreAllPurchases`（必要时可显式调用 `MiPay.bindActivity(activity)`）。
3. **荣耀（`:honorpay`，`com.hihonor.mcs:iap-sdk:8.1.6.300`）注意事项**：
   - 适用于荣耀**独立应用内支付 IAP SDK**（若为荣耀游戏中心联运游戏，官方要求接入联运 SDK `GCJointSdk.launchPayFlow`）。
   - 完整支持消耗型、非消耗型与订阅型三种商品（并在 `settings.gradle.kts` 配置荣耀官方 Maven 仓 `https://developer.honor.com/repo`，按官方建议置于仓库列表末尾）；恢复订阅时会核验 `subscription.subscriptionState == 1`。
   - 需在调用支付前通过 `HonorPay.configure(appId, cpId, needSandboxTest = false)` 注入凭证，或在宿主 `AndroidManifest.xml` 配置 `com.hihonor.iap.sdk.appid` / `com.hihonor.iap.sdk.cpid`。
4. **国内直付（`:cnpay` + `:cnpay_alipay` / `:cnpay_wechat`）注意事项**：
   - 配合自建 `pay-server` 使用，客户端不信任收银台同步回调，一律以服务端查单 / 异步回调状态为准，并支持前后台切换与网络恢复自动补单。
   - 宿主按需引入 `:cnpay_alipay` 和/或 `:cnpay_wechat`（自动传递 `:cnpay`），在启动时调用 `CnPay.configureHttp(baseUrl = ..., appId = ..., accessTokenProvider = ..., wechatAppId = ...)`。
   - **微信回调 Activity（Android 13+ 规范）**：宿主必须在 `<applicationId>.wxapi.WXPayEntryActivity` 继承 `BaseWXPayEntryActivity`，并在 `AndroidManifest.xml` 中声明 `android:exported="true"`、`android:launchMode="singleTop"`，**不要配置 `<intent-filter>`**（避免 Android 13+ 无法从微信跳回）；默认开启 `checkSignature = true` 校验微信客户端签名。


---

### 3.4 定位与 IMU 传感器（`:ilocation` + `:googlelocation` / `:amaplocation`）

Key 配置与隐私细则详见 [MAP_KEYS.md](./MAP_KEYS.md)。

```kotlin
// Google 混合定位（推荐海外/通用，minSdk >= 24，自动传递 :ilocation，不绑带 :trajectory）
implementation("com.github.karsonluos.agame-common:googlelocation:v2.29.2")

// 可选：Mapbox Android 原生 + Fused 混合定位（minSdk >= 24，自动传递 :ilocation，需配置 Mapbox 私有仓库）
implementation("com.github.karsonluos.agame-common:mapboxlocation:v2.29.2")

// 高德定位（国内场景可选，自动传递 :ilocation，不绑带 :trajectory）
implementation("com.github.karsonluos.agame-common:amaplocation:v2.29.2")
```

**核心用法**：

```kotlin
import com.robining.games.location.LocationModule
import com.robining.games.location.api.LocationErrorCode
import com.robining.games.location.api.LocationPriority
import com.robining.games.location.api.LocationProvider
import com.robining.games.location.api.LocationRequestOptions
import com.robining.games.location.api.LocationSample
import com.robining.games.location.sensor.ImuMotionSource
import com.robining.games.location.sensor.MotionTracer

// 1. 选择定位适配器（支持在运行时按需切换对比）
LocationModule.select("google-fused-android-fallback") // 或 "mapbox-android-fused-hybrid" / "amap-location"

// 若使用高德定位，必须在获得用户明确同意后先上报隐私状态，否则 start() 返回 PRIVACY_NOT_AGREED
// LocationModule.updatePrivacyConsent(context, privacyShown = true, privacyAgreed = true)

// 可选：调试期开启定位落盘追踪日志（生产默认关闭，避免明文经纬度落盘）
LocationModule.configure(enableTraceLog = BuildConfig.DEBUG, enableLastLocationCache = true)

// 2. 持续定位（统一输出 WGS-84）
val provider = LocationModule.createProvider(context)
provider.start(
    listener = object : LocationProvider.Listener {
        override fun onLocation(sample: LocationSample) {
            // sample.latitude / longitude / speedMetersPerSecond / bearingDegrees / isMock ...
        }

        override fun onBearing(degrees: Double) { /* 仅 enableBearingUpdates = true 时回调 */ }

        override fun onError(code: LocationErrorCode, message: String, cause: Throwable?) {
            when (code) {
                LocationErrorCode.PERMISSION_DENIED -> { /* 申请定位权限 */ }
                LocationErrorCode.PRIVACY_NOT_AGREED -> { /* 弹隐私同意 */ }
                LocationErrorCode.LOCATION_DISABLED -> { /* 提示开启系统定位 */ }
                else -> { /* 通用降级处理 */ }
            }
        }
    },
    options = LocationRequestOptions(
        priority = LocationPriority.HIGH_ACCURACY,
        intervalMillis = 1_000L,
        minUpdateIntervalMillis = 500L,
        enableBearingUpdates = false, // 仅需指南针朝向时打开，节省传感器功耗
        enableBarometerAltitude = false, // 开启后自动启用气压计校准海拔/无气压计 EMA+速率钳制并填充 pressureKpa
        preferCourseBearingMinSpeedMps = null, // 传 1.0f 可在移速 >= 1 m/s 时自动切 GPS 航迹向
    ),
)

// 3. 单次定位挂起函数
val once: LocationSample? = LocationModule.currentLocation(context, timeoutMillis = 10_000L)

// 4. IMU 运动传感器源（可与 :trajectory 的 LiveSpeedProcessor 配合做瞬时速度融合）
val imu = ImuMotionSource(
    context = context,
    listener = object : ImuMotionSource.Listener {
        override fun onMotion(elapsedRealtimeNanos: Long, accelerationAlongMotion: Double?, horizontalMagnitude: Double?) { ... }
        override fun onStep(elapsedRealtimeNanos: Long) { ... }
        override fun onStepBatch(count: Int, startNanos: Long, endNanos: Long) { ... }
    },
    tracer = MotionTracer { tag, msg -> if (BuildConfig.DEBUG) Log.d(tag, msg()) },
)
imu.start()
```

---

### 3.5 纯 Kotlin/JVM 轨迹算法引擎（`:trajectory`）

零 Android 依赖、可直接跑 JVM 单元测试，与 `:ilocation` 相互独立（需要轨迹滤波/测速时显式引入）：

```kotlin
implementation("com.github.karsonluos.agame-common:trajectory:v2.29.2")
```

**核心能力与调用链路**：

```kotlin
import com.robining.games.location.api.LocationSample
import com.robining.games.trajectory.diagnostics.TrajectoryTracer
import com.robining.games.trajectory.filter.TrajectoryPolicy
import com.robining.games.trajectory.filter.TrajectoryPostProcessor
import com.robining.games.trajectory.filter.TrajectoryProcessor
import com.robining.games.trajectory.model.TrajectorySample
import com.robining.games.trajectory.speed.LiveSpeedProcessor

// 宿主侧按需将 LocationSample 映射为 TrajectorySample（定位层不耦合轨迹模型）
fun LocationSample.toTrajectorySample(): TrajectorySample = TrajectorySample(
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = altitudeMeters,
    accuracyMeters = accuracyMeters,
    timestampMillis = recordedAtMillis,
    elapsedRealtimeNanos = elapsedRealtimeNanos,
    speedMetersPerSecond = speedMetersPerSecond,
    speedAccuracyMetersPerSecond = speedAccuracyMetersPerSecond,
    courseAccuracyDegrees = courseAccuracyDegrees,
    isPreciseSource = isPreciseSource,
    isFusedSource = providerName?.contains("fused", ignoreCase = true) == true,
)

val tracer = TrajectoryTracer { tag, msg -> /* 可对接宿主调试日志 */ }
// 户外运动用 TrajectoryPolicy.OUTDOOR_DEFAULT；高速行车测速用 TrajectoryPolicy.VEHICLE
val processor = TrajectoryProcessor(policy = TrajectoryPolicy.OUTDOOR_DEFAULT, tracer = tracer)
val speedProcessor = LiveSpeedProcessor(tracer = tracer)

// 1. 在线实时轨迹过滤 + 速度融合
val processed = processor.add(
    sample = locationSample.toTrajectorySample(),
    movementSpeedPriorMetersPerSecond = 1.4, // 步行/骑行/驾车先验速度
    independentlyMoving = speedProcessor.hasMotionEvidence,
)
speedProcessor.onLocation(
    observation = processed.speedObservation,
    nowNanos = sample.elapsedRealtimeNanos,
    recentDisplacementMeters = processor.recentDisplacementMeters(nowNanos = sample.elapsedRealtimeNanos),
)
val displaySpeedMps: Double? = speedProcessor.speedForDisplay(sample.elapsedRealtimeNanos)
if (processed.shouldRecordTrackPoint) {
    // 持久化 processed.trackPoints（已按原始时间顺序确认）
}

// 2. 轨迹结束后的离线 RTS 双向卡尔曼平滑 + Douglas-Peucker 抽稀 + 指标重算
val smoothed = TrajectoryPostProcessor.smoothAndSimplify(rawTrajectoryPoints)
val metrics = TrajectoryPostProcessor.recalculateMetrics(smoothed)
```

此外，`:trajectory` 还提供：
- `GeoMath`：Haversine 距离/航向、WGS-84 ↔ GCJ-02 坐标互转；
- `RouteGeometry`：分段、断档 gap 检测、孤立尖刺剔除、单调 Catmull-Rom 曲线平滑、跨日界线相机框选、方向箭头切线计算与缩放自适应抽样；
- `RouteColorScale`：速度/海拔渐变色公式、自适应分段合并与回放置灰。

---

### 3.6 多引擎 Compose 地图与离线瓦片（`:imap` + `:mapboxmap` / `:openfreemap` / `:osmmap` / `:googlemap` / `:amapmap`）

Key 与隐私配置详见 [MAP_KEYS.md](./MAP_KEYS.md)。

```kotlin
// 按需引入一个或多个地图引擎（均通过 api 传递 :imap），支持运行时无缝切换
implementation("com.github.karsonluos.agame-common:mapboxmap:v2.29.2")
implementation("com.github.karsonluos.agame-common:openfreemap:v2.29.2")
implementation("com.github.karsonluos.agame-common:osmmap:v2.29.2")
implementation("com.github.karsonluos.agame-common:googlemap:v2.29.2") // minSdk >= 24
implementation("com.github.karsonluos.agame-common:amapmap:v2.29.2")
```

**初始化与多引擎 Compose 渲染**：

```kotlin
import com.robining.games.map.*
import com.robining.games.map.offline.*
import com.robining.games.osmmap.OsmMapStyles
import com.robining.games.osmmap.OsmTileSources

// Application.onCreate()：可按需初始化全部已集成引擎（高德需先 updatePrivacyConsent）
MapRuntime.initialize(application, adapterId = "mapbox")
MapRuntime.initialize(application, adapterId = "openfreemap")
MapRuntime.initialize(application, adapterId = "osm")
MapRuntime.initialize(application, adapterId = "google")

// 若使用 OSM + 离线下载，可配置自定义 User-Agent 与 Thunderforest Key（不硬编码在公共库中）
OfflineMapRuntime.install(application, userAgent = "MyApp-Android/1.0")
OsmTileSources.registerThunderforest(apiKey = BuildConfig.THUNDERFOREST_API_KEY)

// Composable 中按 activeEngineId（"mapbox" / "openfreemap" / "osm" / "google" / "amap"）动态切换，所有坐标全程 WGS-84
val controller = rememberAppMapController(
    initialCamera = MapCamera(center = MapCoordinate(31.2304, 121.4737), zoom = 15.0),
    adapterId = activeEngineId,
)

// 1. 轨迹路线（支持多段、速度/海拔渐变、虚线断档、采样/连续箭头、回放置灰）
val trackRoute = MapRoute(
    id = "active-track",
    segments = listOf(routePoints),
    color = Color(0xFF2F7CF6),
    style = MapRouteStyle.SPEED_GRADIENT,
    widthDp = 5f,
    outlineColor = Color.White,
    outlineWidthDp = 7f,
    gaps = routeGaps,
    arrowStyle = MapRouteArrowStyle.SAMPLED, // 导航引导线可传 MapRouteArrowStyle.CONTINUOUS
    playbackProgress = playbackProgress,     // 更新此字段不重建几何，走快速渲染通道
)

// 2. 多边形（支持带洞、BELOW_LABELS 地名下插槽；Mapbox 对同样式多边形自动 MultiPolygon 合批）
val fogPolygon = MapPolygon(
    id = "world-fog",
    points = worldBoundary,
    holes = exploredCells,
    fillColor = Color(0x80555555),
    placement = MapPolygonPlacement.BELOW_LABELS,
)

// 3. 渲染地图
AppMap(
    modifier = Modifier.fillMaxSize(),
    adapterId = activeEngineId,
    controller = controller,
    // 内置样式用 MapStyleSpec.Standard(...)；外部矢量/本地离线代理瓦片用 MapStyleSpec.CustomUri(...)
    style = MapStyleSpec.Standard(MapAppearance.DARK),
    routes = listOf(trackRoute),
    markers = markers,
    polygons = listOf(fogPolygon),
    interactive = true,
    trafficEnabled = showTraffic,
    // 动态避让底部面板，确保 Mapbox Logo/ⓘ 或高德 Logo 不被遮挡（Google Maps 自动安全忽略）
    attributionPlacement = MapAttributionPlacement(
        alignment = MapAttributionAlignment.BOTTOM_END,
        marginBottomPx = bottomPanelHeightPx,
        marginHorizontalPx = horizontalPaddingPx,
    ),
    onMapClick = { coord -> /* WGS-84 */ true },
    onMapLongClick = { coord -> /* WGS-84 */ },
    onMarkerClick = { markerId -> /* ... */ },
    onMarkerDragEnd = { markerId, coord -> /* WGS-84 */ },
)
```

**高频命令式操作（绕过 Compose 重组）**：

```kotlin
// 拖动图钉或每帧更新回放游标
controller.moveMarker(id = "playback-cursor", coordinate = cursorCoord, rotationDegrees = bearing)

// 局部相机跟随（zoom 为 null 时保留用户双指缩放级别，不覆盖原生 zoom）
controller.updateCamera(MapCameraUpdate(center = cursorCoord, pitch = 45.0, bearing = bearing))

// 框选轨迹并避开顶部/底部浮层
controller.fitBounds(points, insets = MapEdgeInsets(top = 120.0, bottom = 300.0), animate = true)

// 利用视口像素尺寸反投影屏幕四角（如离线地图区域框选）
if (controller.viewportWidthPx > 0 && controller.viewportHeightPx > 0) {
    val topLeft = controller.unproject(Offset(insetPx, insetPx))
    val bottomRight = controller.unproject(
        Offset(controller.viewportWidthPx - insetPx, controller.viewportHeightPx - insetPx),
    )
}

// 截取实时视口或离屏路线缩略图
controller.captureSnapshot { bitmap -> /* ... */ }
MapSnapshotRenderer.renderRoute(context, routeCoords, width = 600, height = 400, adapterId = activeEngineId) { bitmap -> /* ... */ }

// 清理底层地图 SDK 瓦片/样式缓存（如设置页清缓存）
MapRuntime.clearCache(context, adapterId = "mapbox") { success -> /* ... */ }

// 离线地图下载与 OSM 子图层切换（:imap + :osmmap）
val pkg = OfflineMapRuntime.manager.createPackage(
    name = "City Area",
    sourceKey = OsmTileSources.KEY_OSM_CYCLE,
    bounds = MapBounds(south = 39.90, west = 116.38, north = 39.92, east = 116.41),
    minZoom = 12,
    maxZoom = 15,
)
OfflineMapRuntime.downloader.start(pkg)
val osmStyle = OsmMapStyles.styleSpec(context, sourceKey = OsmTileSources.KEY_OSM_CYCLE, darkTheme = isDark)
```

---

### 3.7 排行榜（`:iranking` + `:gpgsranking`）

详细配置见 [RANKING.md](./RANKING.md)。

```kotlin
// minSdk >= 24，自动传递 :iranking
implementation("com.github.karsonluos.agame-common:gpgsranking:v2.29.2")
```

```kotlin
import com.robining.games.ranking.RankingModule

RankingModule.select("google-play-games")
RankingModule.submitScore(activity, "leaderboard_id", score = 12_500L)
RankingModule.showLeaderboard(activity, "leaderboard_id")
RankingModule.showAllLeaderboards(activity)
```

---

### 3.8 诊断日志采集与邮件导出（`:diaglog`）

专为**不干扰宿主稳定性**设计：默认关闭零磁盘 I/O，调用线程（含主线程）零正则/零格式化/零堆栈展开，所有格式化、自动脱敏与落盘均在低优先级后台守护线程异步执行；内置单行截断、队列丢旧防阻塞、滚动上限（默认 5 × 2 MB）、剩余存储保护红线（默认低于 50 MB 自动暂停写盘）、防重入保护、崩溃回调限时 `tryLock` 防死锁及全入口异常隔离，确保任何情况下不引发主线程卡顿、OOM 或崩溃。用户手动开启后支持 24 小时自动关闭，一键打包 ZIP 优先唤起邮件客户端（无邮件客户端或受限时自动回退系统分享）。模块独立运行，不依赖 `:frame`，内置 `DiagLogFileProvider`（`${applicationId}.diaglog.fileprovider`）。

```kotlin
implementation("com.github.karsonluos.agame-common:diaglog:v2.29.10")
```

```kotlin
import com.robining.games.diaglog.DiagLog
import com.robining.games.diaglog.DiagLogConfig
import com.robining.games.diaglog.DiagLogDialog
import com.robining.games.diaglog.DiagLogPanel

// 1. 在 Application.onCreate 初始化（默认不落盘；即使未提前 init，挂载 DiagLogPanel 时也会自动初始化）
DiagLog.init(
    context = this,
    config = DiagLogConfig(
        recipientEmails = listOf("support@example.com"),
        subjectPrefix = "[诊断日志]",
        defaultDurationMillis = 24L * 60 * 60 * 1000, // 24 小时自动关闭
        mirrorToLogcat = false, // 调试构建可设为 BuildConfig.DEBUG
        extraMetadataProvider = { mapOf("mode" to AccessModeManager.state.value.config.mode.name) },
    ),
)

// 2. 在业务关键路径埋点（未开启时仅写入轻量内存环形缓冲，不触发磁盘 I/O）
DiagLog.i("Pay", "checkout started, product=$productId")
DiagLog.e("Map", "tile load failed", exception)

// 3. 在设置页/关于页直接挂载面板或弹窗（也可通过 DiagLog.exportAndSendEmail(context) 代码触发）
DiagLogPanel()
// 或弹窗形式：
// DiagLogDialog(onDismissRequest = { showDiagLog = false })
```

---

### 3.9 会员与广告动态模式（`:entitlement`）

用于在「标准模式（跟随购买）」与「非标准模式（免会员 / 免广告独立开关）」之间动态切换，立即持久化到 `SharedPreferences` 并通过 `StateFlow` 实时生效。模块不依赖 `:frame`，对 `:iads` 与 `:ipay` 仅做 `compileOnly` 可选桥接（不污染 POM，独立引入时零强制传递依赖；同工程引入时自动双向联动，宿主无需手写广告与 IAP 胶水代码）：

- **自动联动 `:iads` + `:adsui`**：免广告生效时自动通过 `IAds.setAdsEnabled(false)` 拦截所有 Banner / 原生信息流 / 插屏 / 开屏，`BannerAdPageHost` 与 `InlineBanner` 实时隐藏并把底部安全间距归零；**默认保留激励视频（`showRewardAd`）照常播放**（也可通过 `grantRewardWhenAdFree = true` 切换为免广告直接发奖励）。
- **自动联动 `:ipay`（按商品 ID 精准识别，不误伤非会员商品）**：传入 `vipProductIds` / `adFreeProductIds` 后，自动订阅 `IPayManager.ownedProductIds`（含商店实时持有与本地离线缓存）并下发 `IPayManager.setVipOverride(...)`；只有命中 `vipProductIds` 的 `NonConsumableEntitlementManager` 会随「免会员」动态切换 `isEntitled`，真实购买 `isPurchased` 绝不被污染；非会员商品（如皮肤、道具）完全隔离。
- **支持外部显式上报**：若会员来自自建服务端或非 `:ipay` 计费，不传商品 ID 列表，直接调用 `AccessModeManager.updatePurchased(vip, adFree)` 或 `bindPurchasedFlow(...)` 即可。

生效真值规则：
- **标准模式（`AccessMode.STANDARD`）**：`hasVip = purchasedVip`，`isAdFree = purchasedAdFree`（严格跟随购买，忽略非标准开关）。
- **非标准模式（`AccessMode.CUSTOM`）**：`hasVip = vipFree`，`isAdFree = adFree`（两项独立开关，完全覆盖真实购买状态，方便在已购真机上也能随时测试未购/有广告场景）。

```kotlin
implementation("com.github.karsonluos.agame-common:entitlement:v2.29.10")
```

```kotlin
import com.robining.games.entitlement.AccessModeDialog
import com.robining.games.entitlement.AccessModeManager
import com.robining.games.entitlement.AccessModePanel

// 1. 在 Application.onCreate 初始化（方式 A：按商品 ID 自动关联 :ipay 与 :iads）
AccessModeManager.init(
    context = this,
    vipProductIds = setOf("vip_monthly", "vip_yearly", "vip_lifetime"),
    // 默认等同 vipProductIds；若存在独立去广告商品则单独列出
    adFreeProductIds = setOf("vip_monthly", "vip_yearly", "vip_lifetime", "remove_ads"),
)

// （方式 B：若使用自建服务端会员，外部拿到状态后显式上报，可与方式 A 独立使用或并存）
// AccessModeManager.updatePurchased(vip = user.isVip, adFree = user.isAdFree)

// 2. 广告入口无需额外判断（BannerAdPageHost 默认 enabled = true，自动响应全局免广告总闸）
BannerAdPageHost(bannerId = BANNER_ID) { bottom -> /* ... */ }

// 3. 会员判断：使用 :ipay 时照旧读 entitlementManager.isEntitled，或直接读 AccessModeManager.state
val state by AccessModeManager.state.collectAsState()
val hasVip = state.hasVip

// 4. 在设置页或调试菜单直接嵌入组件
AccessModePanel()
// 或弹窗形式：
// AccessModeDialog(onDismissRequest = { showModeDialog = false })
```

---

## 4. 本地构建、验证与发布

### 4.1 改动后完整校验命令

```bash
./gradlew \
  :imap:compileReleaseSources :imap:processReleaseManifest \
  :mapboxmap:compileReleaseSources :mapboxmap:processReleaseManifest \
  :openfreemap:compileReleaseSources :openfreemap:processReleaseManifest \
  :osmmap:compileReleaseSources :osmmap:processReleaseManifest \
  :googlemap:compileReleaseSources :googlemap:processReleaseManifest \
  :amapmap:compileReleaseSources :amapmap:processReleaseManifest \
  :sportui:compileReleaseSources :sportui:processReleaseManifest \
  :ilocation:compileReleaseSources :ilocation:processReleaseManifest \
  :googlelocation:compileReleaseSources :googlelocation:processReleaseManifest \
  :mapboxlocation:compileReleaseSources :mapboxlocation:processReleaseManifest \
  :trajectory:test \
  :iads:testDebugUnitTest :ipay:testDebugUnitTest :imap:testDebugUnitTest \
  :openfreemap:testDebugUnitTest :osmmap:testDebugUnitTest :sportui:testDebugUnitTest \
  :ilocation:testDebugUnitTest :iranking:testDebugUnitTest :miaozhi:testDebugUnitTest \
  :app:compileReleaseSources :app:checkReleaseDuplicateClasses \
  :app:processReleaseMainManifest :app:mergeReleaseJavaResource
```

### 4.2 发布到本地 Maven (`mavenLocal`)

1. 在根目录 `gradle.properties` 中更新 `LIB_VERSION`（例如 `v2.24.0`）；
2. 执行发布：

```bash
./gradlew publishToMavenLocal
```

产物将写入 `~/.m2/repository/com/github/karsonluos/agame-common/<artifactId>/<LIB_VERSION>/`。

### 4.3 发布到 JitPack

提交变更并推送对应版本号的 Git Tag（如 `git tag v2.24.0 && git push origin master --tags`），随后在 JitPack 触发对应 Tag 构建。

---

## 5. 常见问题（FAQ）

1. **宿主编译报 Kotlin metadata 版本不兼容**
   - `agame-common` 使用 Kotlin `2.4.10` 编译，宿主工程的 Kotlin 插件版本需 `>= 2.4.10`。
2. **`MapRuntime.initialize` 抛 `IllegalStateException` 或高德定位回调 `PRIVACY_NOT_AGREED`**
   - 自 `v2.0.0` 起高德模块不再静默写死隐私同意，必须在用户同意后先调用 `MapRuntime.updatePrivacyConsent(...)` / `LocationModule.updatePrivacyConsent(...)`。
3. **Mapbox 依赖拉取 401 或地图白屏**
   - `MAPBOX_DOWNLOADS_TOKEN`（私有 `sk.` token）仅用于 Gradle 下载 SDK；`mapbox_access_token`（公开 `pk.` token）通过宿主 `resValue("string", "mapbox_access_token", ...)` 注入，两者不能混用。
4. **Release 开启 R8 后 `ServiceLoader` 找不到适配器**
   - 各契约与实现模块已在 `consumer-rules.pro` 内置 SPI keep 规则，正常集成无需宿主手写混淆规则。
5. **从 `v1.x` 升级遇到接口变更**
   - 请对照 [MIGRATION.md](./MIGRATION.md) 的 Before/After 示例与升级自查清单逐项迁移。
