# 升级指南（Migration Guide）

本文档记录 `agame-common` 各版本的破坏性变更、行为变更及老版本宿主的升级步骤。

---

## 从 `v2.29.9` 升级到 `v2.29.10`

行为与能力增强（向后兼容，新增可选默认参数与只读状态字段，无破坏性 API / 权限 / 构建配置变更），影响模块 `:trajectory`、`:ilocation`：

1. **`:trajectory` 新增 `NetworkTrackFilter` 与 `FusedSpeedTrackPipeline` 网络定位辅助记录（默认关闭）**：
   - 新增纯 JVM `NetworkTrackFilter` 与 `NetworkTrackUpdate`，与鸿蒙 `hgame-common v1.26.13` 算法对齐：
     - `(0, 30m]` 完整支持开录前 `<=15m` 新鲜单帧预览、低频静置保活、连续位移测速计程与步态辅助绘图（正常点步态容差 `slack = min(10, acc * 0.4)` 吸收起步建窗滞后与两点误差叠加）；
     - `(30m, 40m]` 弱网络点仅允许在已有步态锚点且满足严格 `slack <= 5m` 校验时推进几何点（`speedMps = 0`、`advanceMeters = 0`、`walkingPathAdvanced = true`），绝不覆写普通网络通道 `samples/last/anchor`，且不独立确认起点、不独立测速计程；
     - `>40m` 网络点仅更新地图蓝点，不进入轨迹。
   - `FusedSpeedTrackPipeline` 新增可选构造参数 `enableNetworkTracking: Boolean = false`、`allowNetworkStartPreview: () -> Boolean = { false }`；收到网络定位前自动刷新待入账步态里程缓冲，网络定位超时为 `30s`（仅超时保留 75s 步行重连锚点）。
   - `FusedTrackFix` 新增默认字段 `isNetworkSource`、`networkPathAdvanced`、`weakNetworkSignal`；`FusedFixResult` / `FusedMotionResult` / `FusedInvalidationResult` 新增默认字段 `isNetworkSpeedEstimate`（供宿主跳过更新全局最高速与超速告警）。
2. **`:ilocation` `FusedSpeedTracker` 与 `FusedSpeedTrackerCallbacks` 透传网络定位开关与估速标记**：
   - `FusedSpeedTracker` 新增可选默认参数 `enableNetworkTracking: Boolean = false`、`allowNetworkStartPreview: () -> Boolean = { false }`；
   - `FusedSpeedTrackerCallbacks` 新增默认实现重载 `onSpeedUpdate(speedMetersPerSecond: Double, isNetworkEstimate: Boolean)`（未覆写的旧宿主仍自动转发至单参 `onSpeedUpdate(Double)`）。

3. **新增国内支付实现模块 `:mipay`（小米）、`:honorpay`（荣耀）及 `:cnpay` / `:cnpay_alipay` / `:cnpay_wechat`（支付宝/微信直付）**：
   - 均实现 `:ipay` 统一契约 `IPay` 并通过 `androidx.startup` 自动注册至 `IPayManager`（宿主按渠道 `productFlavor` 按需隔离引入单一支付实现模块，禁止在单个渠道 APK 中同时混入多个支付实现模块）。
   - `:mipay` 依赖小米官方 Maven `com.xiaomi.ecosys:iap:1.6.0`（支持消耗型与非消耗型），需宿主在 `manifestPlaceholders` 配置 `MI_IAP_APP_ID` / `MI_IAP_APP_KEY`（均带 `mi_` 前缀），并在用户真实同意隐私政策后显式调用 `MiPay.onUserAgreed(context)`。
   - `:honorpay` 依赖荣耀官方 Maven `com.hihonor.mcs:iap-sdk:8.1.6.300`（支持消耗型、非消耗型与订阅，恢复时校验 `subscription.subscriptionState == 1`），可通过 `HonorPay.configure(appId, cpId)` 或 Manifest `meta-data`（`com.hihonor.iap.sdk.appid` / `com.hihonor.iap.sdk.cpid`）注入凭证。
   - `:cnpay` + `:cnpay_alipay`（`15.8.43`）+ `:cnpay_wechat`（`6.8.44`）面向自有支付服务端 `pay-server` 提供支付宝/微信 App 直付；引入 `:cnpay_wechat` 的宿主需创建 `<applicationId>.wxapi.WXPayEntryActivity : BaseWXPayEntryActivity()` 并在 Manifest 声明 `android:exported="true"` 且不配 `<intent-filter>`。

4. **新增中国区广告实现模块 `:ads_gromore`（穿山甲融合 SDK）与 `:ads_ylh`（优量汇 / GDT）**：
   - 均独立实现 `:iads` 契约 `AdsProvider`，严格采用两段式隐私合规初始化（`preInit` 仅预配置 / `initWithoutStart`，`ready` 在 `isPrivacyAgreed()` 返回 `true` 后才调用 `start()`）。
   - `:ads_gromore` 依赖 `com.pangle.cn:mediation-sdk:7.9.2.3` + `okhttp`（`minSdk = 24`），信息流统一使用 GroMore `loadFeedAd`（`TTFeedAd`），需宿主仓库配置 `https://artifact.bytedance.com/repository/pangle`。
   - `:ads_ylh` 依赖 Maven Central `com.qq.e.union:union:4.701.1571`（`minSdk = 23`），内置 `GDTFileProvider` 与 `ylh_gdt_file_path.xml`；若宿主清单启用了 `android:allowBackup="true"`，需添加 `tools:replace="android:allowBackup"`。

5. **新增独立诊断日志采集模块 `:diaglog`**：
   - 提供用户手动触发的诊断日志开关、24 小时自动关闭、自动脱敏（Token/密钥/手机号等）、本地有界滚动文件缓存、本进程 `logcat` + 设备信息 + 崩溃栈打包 ZIP 与邮件发送（自动回退系统分享），并内置开箱即用的 `DiagLogPanel` / `DiagLogDialog`。
   - 内置 `DiagLogFileProvider`（authority 为 `${applicationId}.diaglog.fileprovider`），不声明额外存储权限，不依赖 `:frame`。

6. **新增独立会员与广告模式组件 `:entitlement`，并内置 `:iads` / `:adsui` / `:ipay` 零耦合自动联动**：
   - `:iads` 新增全局广告总闸 `IAds.adsEnabled` / `IAds.setAdsEnabled(enabled, rewardPolicy)`（默认激励视频保持 `PASS_THROUGH` 正常播放），`:adsui` 的 `BannerAdPageHost`（`enabled` 默认 `true`）与 `InlineBanner` 自动响应总闸即时隐藏/恢复。
   - `:ipay` 的 `IPayManager` 新增 `ownedProductIds`、`setVipProductIds`、`setVipOverride` 与 `isEffectiveEntitled`；`NonConsumableEntitlementManager` 拆出真实购买 `isPurchased` 与生效权益 `isEntitled`（仅对属于 `vipProductIds` 或显式 `isVipProduct = true` 的商品响应免会员覆写，绝不污染本地真实购买缓存，也不误伤非会员商品）。
   - `:entitlement` 提供 `AccessModePolicy` / `AccessModeController` / `AccessModeManager` 与 Compose `AccessModePanel` / `AccessModeDialog`，通过 `compileOnly` 可选桥接自动联动 `:iads` 与 `:ipay`（POM 零额外传递依赖），既支持传入 `vipProductIds` / `adFreeProductIds` 自动对接 `:ipay`，也保留外部 `updatePurchased` / `bindPurchasedFlow` 显式上报。

**升级前（Before）**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.9"
```

```kotlin
FusedSpeedTracker(
    context = appContext,
    callbacks = callbacks,
    maxSpeedMetersPerSecond = MAX_SPEED_MPS,
    enableVerticalGait = true,
)
```

**升级后（After）**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.10"
```

```kotlin
// 需要室内/网络定位辅助记录的宿主显式开启；未开启的宿主行为完全不变
FusedSpeedTracker(
    context = appContext,
    callbacks = callbacks,
    maxSpeedMetersPerSecond = MAX_SPEED_MPS,
    enableVerticalGait = true,
    enableNetworkTracking = true,
    allowNetworkStartPreview = { !isRecording },
)
```

**宿主自查清单**

- [ ] 本地运行 `./gradlew publishToMavenLocal` 并同步更新宿主 `kframe = "v2.29.10"`。
- [ ] 开启 `enableNetworkTracking = true` 的宿主：在 `onSpeedUpdate(speed, isNetworkEstimate)` 中对网络估速跳过全局最高速与超速报警；依据 `fix.networkPathAdvanced` 落轨迹点且不重复计程；对 `fix.weakNetworkSignal == true`（`>30m` 弱网络点）禁止独立写入 `START` 起点并将信号显示封顶为弱信号。
- [ ] 未开启 `enableNetworkTracking` 的宿主无需改动，保持原行为。

## 从 `v2.29.7` 升级到 `v2.29.8`

行为变更涉及 `:imap`、`:mapboxmap`、`:sportui`。断点连线的透明度通道从 0x99 调至 0xD9，线宽从主线的 65% 调至 80%，最小宽度从 2 dp 调至 2.5 dp。Mapbox 调整虚线间距并支持矢量资源标记。定位方向和定位点的层级从 1、2 提高到 10、11，选中点默认层级从 2 提高到 11，显式传入的层级仍有效。

**升级前**

```toml
kframe = "v2.29.7"
```

**升级后**

```toml
kframe = "v2.29.8"
```

- [ ] 统一更新所有模块，检查断点虚线和矢量标记。
- [ ] 核对自定义标记与定位点重叠时的遮挡顺序。

## 从 `v2.29.6` 升级到 `v2.29.7`

`:sportui` 循迹页将实测速度和预计耗时分开。静止显示零，缺少测速时显示占位符。历史均速只用于估算耗时。调用方式不变。

**升级前**

```toml
kframe = "v2.29.6"
```

**升级后**

```toml
kframe = "v2.29.7"
```

- [ ] 运行 `./gradlew publishToMavenLocal` 并更新宿主依赖。
- [ ] 核对中途切换目标、静止和无速度时的当前速度与预计时间。

## 从 `v2.29.5` 升级到 `v2.29.6`

`:sportui` 新增可选 `SportPhotoCropDialog`，引入 AndroidX ExifInterface 1.4.2 处理相片方向。已有接口保持兼容，权限不变。

**升级前**

```toml
kframe = "v2.29.5"
```

**升级后**

```toml
kframe = "v2.29.6"
```

- [ ] 本地运行 `./gradlew publishToMavenLocal` 并统一宿主各模块版本。
- [ ] 需要裁剪时按 [使用说明](USAGE.md#头像和背景裁剪) 接入，确认后再更新资料。
- [ ] 核对相机方向、头像圆形预览、头图比例、边缘拖动和取消后保留原图。

## 从 `v2.29.4` 升级到 `v2.29.5`

行为修复（兼容新增可选默认参数 `accuracyMeters: Double = -1.0`，无破坏性 API / 权限 / 构建配置变更），影响模块 `:trajectory`：

1. **`:trajectory` `CoreSpeedProcessor` & `SpeedFusionEngine`（出地库/平稳行车防卡零与防掉零）**：
   - `CoreSpeedProcessor.onLocation(...)` 新增可选参数 `accuracyMeters: Double = -1.0`（由 `SpeedFusionEngine.onLocation` 透传）；
   - 当定位精度已高（`acc <= 6.5m`）、坐标位移与多普勒测速严格 1:1 吻合（`0.80~1.35x` 且 `>= 2.2m`）且非持续静置（`!quiet`）时，即使 Fused `sAcc` 偏保守（`1.5~2.9 m/s`）也允许进入 `weakStart` 次帧确认解锁，修复出地下车库/隧道后平稳行驶卡零长达 20 秒的问题；室内窗边/桌放多径（`acc > 6.5m` 或 `quiet` 或位移不匹配）保持严格拦截；
   - 已在运动中（`!stationary`）且坐标位移与测速 1:1 吻合（`measured >= 1.5 m/s`）的平稳行车不再被 `longQuiet` 强行归零。
2. **`:trajectory` `CoreSpeedProcessor`（拦截运动中的孤立芯片假 `0.0` 速毛刺）**：
   - 当处于运动态（`speed >= 1.8 m/s`）却收到单帧 `measured < 0.2 m/s` 且本秒坐标仍前进 `>= max(1.8m, 0.45 * speed * dt)` 时，暂缓单帧假零速更新（需次帧确认），修复骑行/行驶时芯片周期性吐 `0.0` 导致的表盘速度骤降；真实刹停（次帧位移骤降或连续零速）仍立即归零。

**Before**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.4"
```

**After**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.5"
```

**宿主自查**

- [ ] 升级版本号 `v2.29.4 -> v2.29.5`，无需修改业务调用代码。
- [ ] 验证出地库起步跟速流畅、平稳跟车不掉零、骑行不出现周期性砸坑，同时室内桌放与洗车静止保持 `0.0 km/h`。

## 从 `v2.29.3` 升级到 `v2.29.4`

诊断日志容量优化（无破坏性 API / 权限 / 构建配置变更；默认仍关闭，仅 Debug 显式开启 `enableTraceLog = true` 时生效），影响模块 `:ilocation`：

1. **`:ilocation` `LocationTraceLog`**：将 `location-trace.log` 单文件轮转上限由 `512 KB` 提升至 `20 MB`，历史备份份数由 `1` 份（`.1`）扩展至 `4` 份（`.1`～`.4`，合计最高 `100 MB`），避免长时间户外实测（超过 20 分钟）滚动覆盖前半程定位诊断日志。

**Before**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.3"
```

**After**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.4"
```

**宿主自查**

- [ ] 升级版本号 `v2.29.3 -> v2.29.4`，无需修改业务调用代码。
- [ ] Release 构建保持 `enableTraceLog = false`（不写入磁盘日志）。

## 从 `v2.29.2` 升级到 `v2.29.3`

行为优化（无破坏性 API / 权限 / 构建配置变更），影响模块 `:trajectory`：

1. **`:trajectory` `CoreSpeedProcessor`**：新增低速（`< 2.5 m/s`，约 `9 km/h`）GPS 断流快速归零逻辑（`LOW_SPEED_LOST_STOP_MS = 3000ms`），当既无新 GNSS 更新又无垂直步态刷新持续 `>= 3.0s` 时立即归零并进入静止态（在 `onMotion` 与 `speedForDisplay` 双处兜底）。修复用户站在电梯口/门厅等 GPS 断流场景手持看手机（IMU 非静置）时，残留低速死扛 `HOLD_MS = 8s` 才归零的拖尾问题；中高速（`>= 2.5 m/s`）短隧道维持 `8s` 保持，室内持续步行垂直步态会持续刷新 `estimateMs` 不受影响。

**Before**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.2"
```

**After**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.3"
```

**宿主自查**

- [ ] 升级版本号 `v2.29.2 -> v2.29.3`，无需修改业务调用代码。
- [ ] 在电梯口/建筑门厅停步手持看手机场景验证断流后约 3 秒内速度归零，同时确认室内正常步行与车行短隧道显速正常。

## 从 `v2.29.1` 升级到 `v2.29.2`

行为修复（无破坏性 API / 权限 / 构建配置变更），影响模块 `:trajectory`：

1. **`:trajectory` `FusedSpeedTrackPipeline`**：当设备/芯片未上报 `speedAccuracyMetersPerSecond`（缺失或为 `0`，解析为 `< 0`）且处于室外高精度定位（`!isNetwork && acc <= 10m`）并出现真实空间位移（`preStepDist >= 0.60m`）时，默认速度标准差由 `1.0 m/s` 调整为 `0.45 m/s`，修复此类设备从静止开始户外步行（`< 2.0 m/s`）时因踩中室内噪声门槛（`sd >= 0.85`）被永久锁死在 `0 km/h`、`0 m` 的问题；冷启动首帧（`preStepDist == null`）与室内弱精度（`acc > 10m`）仍保持 `1.0 m/s` 保守拦截，不影响室内防漂移表现。

**Before**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.1"
```

**After**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.2"
```

**宿主自查**

- [ ] 升级版本号 `v2.29.1 -> v2.29.2`，无需修改业务调用代码。
- [ ] 在不报 `speedAccuracy`（或 `speedAccuracy == 0`）的设备上验证户外步行正常显速与计程，冷启动室内静止仍为 `0 km/h`、`0 m`。

## 从 `v2.29.0` 升级到 `v2.29.1`

行为变更（无破坏性 API / 权限 / 构建配置变更），影响模块 `:trajectory`、`:ilocation`：

1. **`:trajectory` `FusedSpeedTrackPipeline`**：室外高精度 GNSS（`acc <= 10m`、非网络定位、`rawSpeed >= 0.20 m/s` 且 `sAcc <= 0.65`）持续到达时，不再因步行步态 `isEstimatingWalk` 或 `needsNewAnchor` 清空距离锚点而吞掉正常室外 GPS 轨迹点与里程，仅在 GPS 断流/弱信号/室内时由步态接管计程。
2. **`:trajectory` `FusedSpeedTrackPipeline` & `CoreSpeedProcessor`**：吸收静止锚点守卫与低速零位移假多普勒过滤——长静止（`>= 10s`）后低速解除（`< 1.5 m/s`）须相对静止锚点真实位移 `>= 3.5~6m` 才恢复里程落点，拦截休息期短暂假多普勒漂移偷加里程。
3. **`:trajectory` `StepDistanceFuser`**：跨分段边界（`onSegmentBoundary`）保留后台计步静默期已累计的 GNSS 里程与室外强 GNSS 覆盖时长；息屏攒批步数突发在室外强 GNSS 覆盖 `>= 70%` 且已有 GNSS 推进时不再重复累加步幅余量。

**Before**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.0"
```

**After**

```toml
# gradle/libs.versions.toml
kframe = "v2.29.1"
```

**宿主自查**

- [ ] 升级版本号 `v2.29.0 -> v2.29.1`，无需修改业务调用代码。
- [ ] 步行录制模式下核对室外慢走轨迹点密度（不应再拉直线）与休息静止期里程为 `0.0 m`。
- [ ] 使用 `StepDistanceFuser` 的宿主核对息屏切回前台时总里程不因计步攒批虚增。

## 从 `v2.28.0` 升级到 `v2.29.0`

兼容新增与依赖变更。`:sportui` 内部依赖 `:trajectory`，共用回放索引及坐标投影。`:sportcore` 增加单位换算与评价事件，`:frame` 增加桌面图标切换，`:sportui` 增加基础标题栏和会员弹窗控制。可选 `:paywallui` 通过 `api` 传递 `:ipay` 和 `:sportui`。各模块原有 API、权限和最低系统版本不变。

**Before**

```kotlin
dependencies {
    implementation("com.github.karsonluos.agame-common:gpay:v2.28.0")
    implementation("com.github.karsonluos.agame-common:sportui:v2.28.0")
}
```

**After**

```kotlin
dependencies {
    val common = "com.github.karsonluos.agame-common"
    val version = "v2.29.0"
    implementation("$common:gpay:$version")
    implementation("$common:sportui:$version")
    implementation("$common:paywallui:$version") // 使用 BoundPaywallDialog 时添加
    implementation("$common:sportcore:$version") // 直接调用换算或评价 API 时添加
    implementation("$common:trajectory:$version") // 直接调用 RouteGeometry 时添加
}
```

**宿主自查**

- [ ] 对齐所有模块版本。接入 `BoundPaywallDialog` 后删除页面重复的价格加载和操作提示，保留权益同步及商品选择。切换账号、恢复为空和失败均要验证。
- [ ] 使用 `SportPremiumGateHost` 时，只有未解锁且主动关闭才请求一次插屏。自动关闭传 `false`。展示前复查广告和评价互斥。
- [ ] 保留分段判定、总时长限制和测距函数，核对暂停段与拖动回放。检查速度阈值使用的精度和表盘舍入方式。
- [ ] 切换桌面图标时先验证新别名启用成功，再清理旧别名。验证旋转屏幕和快速返回前台的行为。

## 从 `v2.27.0` 升级到 `v2.28.0`

兼容新增和构建配置变更。新增可选的 `:adsui`，`:ipay` 公开传递 Coroutines Android。新增 `:admob_next_gen` 全屏广告窗口监听、`:frame` 语音及天气、`:imap` 缩略图缓存、`:sportui` 付费页容器。已有接口、权限、minSdk 和定位算法不变。

**Before**

```kotlin
dependencies {
    implementation("com.github.karsonluos.agame-common:admob-next-gen:v2.27.0")
    implementation("com.github.karsonluos.agame-common:gpay:v2.27.0")
}
```

**After**

```kotlin
dependencies {
    implementation("com.github.karsonluos.agame-common:admob-next-gen:v2.28.0")
    implementation("com.github.karsonluos.agame-common:gpay:v2.28.0")
    implementation("com.github.karsonluos.agame-common:adsui:v2.28.0")
}
```

升级自查

- [ ] 对齐其余模块版本。采用新横幅的 Compose 宿主删除原底部双重留白。每个应用只注册一次广告窗口监听，保留广告同意、冷却和评价避让策略。
- [ ] 展示价格与下单使用同一报价。仅在收到已确认权益后解锁。验证未上架、取消、等待付款、确认失败、恢复空结果与页面销毁。
- [ ] 对照原有缩略图目录、版本和文件名，缓存缺失时重建。释放 TTS。保留天气服务类型、密钥、请求线程和限流策略。
- [ ] 按 [USAGE](USAGE.md) 复跑实际数据，核对未跳过、里程、速度和启停延迟。

## 从 `v2.26.0` 升级到 `v2.27.0`

`:sportcore`、`:frame` 与 `:trajectory` 兼容新增（无破坏性接口变更、无权限/Manifest/minSdk 变更）：
- `:sportcore` 新增 `InAppReviewPolicy`（`InAppReviewTrigger`、`InAppReviewContext`），`:frame` 新增 `PlayInAppReviewCoordinator`：将长周期频控/冷却/版本锁/年上限 100% 交由 Google Play In-App Review SDK 内部托管，应用侧仅守隐私/安全（`<= 6 km/h` 且非录制中）/防叠窗（广告/付费墙 30s 短冷却，不再永久锁死整次会话）/好时机（完赛 `>=300m || >=60s` 与正向操作首启即允许；回访第 2 次启动起；停用纯切 Tab 触发）/单会话最多尝试 1 次防 IPC 空转。
- `:trajectory` 对齐 `hgame-common:trajectory`，补充纯 JVM 坐标投影与天文工具：`UtmProjection`、`MgrsProjection`、`CoordinateFormatter`、`SolarTimes`（含 `SolarTwilightStandard`）。
- `:trajectory` 行为加固（对齐 `hgame-common v1.24.3`）：
  - `CoreSpeedProcessor` 新增 `isSpeculativeLaunch()`、`isQuiet(nowMs)`，在室内高不确定度多径（`sAcc >= 0.85`）、零位移假多普勒与弱信号水平 IMU 盲推抢跑场景下严格防误动；低速步行段（`< 2.6 m/s`）收窄水平 IMU 开环漂移包络并关闭摆臂延迟前推，消除 3 km/h 步行摆臂虚飙 9 km/h 与低速掉零，同时在非静置单步位移 `>= 1.2m` 时保护低速步行不被芯片低报 `< 0.2 m/s` 多普勒误杀。
  - `FusedSpeedTrackPipeline` 静止态不再用漂移更新 IMU 航向，静止期累计漂移超 `max(minStep * 1.5, 10m)` 静默刷新锚点防止误增首页里程；短时断流/进出室内恢复距离 `<= 35m` 保持连续实线不断段（仅静默重锚不虚增里程），`> 35m` 或手动暂停恢复保留 `startsSegment = true`；室外低速步行连续 `>= 3` 帧稳步直线推进（`0.65~4.5m/s`、`acc <= 12.5m`、`sAcc <= 0.75`、非静置）时允许位移速度辅助解锁，避免芯片低报多普勒导致长时间锁零。
- `:mapboxmap`：`MapboxMapCanvas` 的 `AndroidView.update` 仅在 `interactive` 变化时刷新手势配置，避免 60Hz 罗盘重组干扰用户自由模式拖拽地图。

**Before**

```kotlin
// 宿主自行维护 240+ 行 AppReviewManager（60天冷却/版本锁/年3次/sessionBusy）与本地 UTM/MGRS/SolarTimes 数学计算
```

**After**

```kotlin
// 宿主委托 :frame PlayInAppReviewCoordinator + :sportcore InAppReviewPolicy，坐标/日出日落委托 :trajectory
private val coordinator = PlayInAppReviewCoordinator()
val utm = UtmProjection.format(lat, lon)
val sunrise = SolarTimes.format(lat, lon, calendar, rising = true)
```

**升级自查清单**：
- 将 `libs.versions.toml` 中的 `agame-common` 版本升至 `v2.27.0`；
- 移除宿主重复的评分冷却/版本锁状态和本地 UTM/MGRS/日出日落实现，改由薄门面委托公共库。

---

## 从 `v2.25.0` 升级到 `v2.26.0`

`:trajectory` 与 `:ilocation` 兼容新增与依赖增强（无破坏性接口变更、无权限/Manifest/minSdk 变更）：
- `:trajectory` 新增纯 Kotlin/JVM 组合测速与融合定位管线（与 HarmonyOS `hgame-common v1.24.0` 1:1 算法对齐）：
  - `CoreSpeedProcessor`：GNSS 多普勒 + IMU 延迟补偿、横向离心抑制、高动态急刹/加速放行与停机假高速毛刺拦截；
  - `PositionSpeedEstimator`：无多普勒 2–3s 原始坐标质心静态聚类红灯归零与直线性低速蠕行保护；
  - `LocationTierRouter`：精准/常规/弱档/粗定位独立多普勒测速分层路由；
  - `VerticalGaitDetector`：四元数姿态无关垂直步态估速、高频震动频谱门控与室外高置信 GNSS 压制原地高抬腿；
  - `SpeedFusionEngine`、`FusedSpeedTrackPipeline`（全链路测速/卡尔曼/运动学放行/分级计程/`>25m` 空间断段/冷启动双帧确认纯 JVM 管线）与 `HybridLiveSpeedController`（面向多精度省电+计步互补类应用的混合测速控制器）。
- `:ilocation` 新增 `api project(":trajectory")` 传递依赖，扩展 `ImuMotionSource.Listener` 可选默认方法 `onRotationVector` / `onLinearAcceleration`（并新增 `resetDirection()` 与过期航向清理），并新增一站式 Android 适配包装器 `FusedSpeedTracker`，宿主无需再自维护卡尔曼、传感器投影与测速算法。

**Before**

```kotlin
// 宿主自行组装 TrajectoryProcessor + LiveSpeedProcessor + ImuMotionSource + GeomagneticField + 距离锚点
private val trajectoryProcessor = TrajectoryProcessor(policy)
private val liveSpeedProcessor = LiveSpeedProcessor(maxSpeedMetersPerSecond = 150.0)
```

**After**

```kotlin
// 码表类全链路一站式接入（:ilocation）
private val fusedTracker = FusedSpeedTracker(
    context = appContext,
    callbacks = trackerCallbacks,
    maxSpeedMetersPerSecond = 150.0,
    enableVerticalGait = true,
)

// 或足迹/省电/计步类择优替换实时测速核（:trajectory）
private val liveSpeedController = HybridLiveSpeedController(maxSpeedMetersPerSecond = 150.0)
```

**升级自查清单**：
- 将 `libs.versions.toml` 中的 `agame-common` 版本升至 `v2.26.0`；
- 如改用 `FusedSpeedTracker`，移除宿主侧重复的 `ImuMotionSource` / `TrajectoryProcessor` / `LiveSpeedProcessor` 与距离锚点样板；
- 独立粗定位超速报警建议在 `onIndependentSpeed` 中采用 2 帧连续确认防止边界毛刺。

---

## 从 `v2.24.0` 升级到 `v2.25.0`

`:trajectory` 兼容新增与行为增强（无破坏性接口变更、无权限/Manifest/minSdk 变更）：
- 新增 `FixedLagTrajectoryWindow`（含 `WindowTrackSample`、`WindowPoint`、`FixedLagWindowOptions`、`WindowCommitResult`）：提供固定滞后滑动纠偏窗，支持实时零延迟预览尾线（`provisional`）、窗口内局部 4 状态 CV-KF + RTS 反向平滑（3 m/s 以上自适应放宽过程加速度噪声，兼顾步行消抖与骑行/驾车过弯不切角）、单帧往返毛刺剔除、1Hz `tick()` 超时自动定稿，以及暂停/停止/切后台时 `flush(includeTentative = true)` 所见即所得固化。
- 新增 `StepDistanceFuser`（含 `StepDistanceFuserOptions`）：提供步数-GNSS 分段增量互补测距器，按行业通用身高步幅公式（步行 `0.415×身高`、跑步 `0.60×身高`，不做在线漂移校准）在弱信号/室内稀疏定位/原地绕圈时平滑补齐里程，强 1Hz 室外 GNSS 时完全以 GPS 距离为准，并内置对账防双计、息屏攒批步数去重、3 步防抖与 `>4.0 m/s` 车载颠簸抑制。
- 增强 `TrajectoryProcessor`：支持室内稀疏 Wi-Fi 步行与短时盲区（`<=120s`、`<=40m`）无缝续接、IMU/计步器确认步行时放宽室内连线步长阈值至 `<=4m`、新增 `confirmPendingSparsePointIfWalking(nowNanos)`（计步器冷启动唤醒后立即补连前一个室内稀疏点）、新增电梯/出楼冷启动多径跳变重捕获门控（`pendingStepIsPlausible`），以及 `seedRecordedPosition()` / `isSparseSampling()` / `currentConfirmedGapLimitNanos()` 辅助入口。
- `:imap` / `:mapboxmap` / `:amapmap` 兼容新增 `MapAttributionAlignment.BOTTOM_CENTER`，支持将底图 Logo 与版权信息图标整体水平居中避让底部面板。
- `:mapboxlocation` / `:googlelocation` 行为增强（后台久放/冷启动首定加速）：启动时主动拉取 `<=60s` 热缓存并触发一次 `FusedLocationProviderClient.getCurrentLocation` 唤醒 Doze 后的定位栈；在原生主源尚未出首点前不再强行压制 Fused 10 秒或按 60m 丢弃室内首定，并修复首启前 5 秒 `nativeFresh` 误判导致 `NETWORK_PROVIDER` 被抑制的问题；原生主源出点后自动降频回 5s 补字段角色。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:trajectory:v2.24.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:trajectory:v2.25.0")
```

接入滑动纠偏窗与步数互补测距示例：

```kotlin
import com.robining.games.trajectory.filter.FixedLagTrajectoryWindow
import com.robining.games.trajectory.filter.StepDistanceFuser

val window = FixedLagTrajectoryWindow()
val stepFuser = StepDistanceFuser(
    StepDistanceFuserOptions(initialStrideMeters = StepDistanceFuser.strideFromHeight(heightCm, isRunning = false))
)
```

**宿主自查**

- [ ] 同组 `agame-common` 依赖统一升级至 `v2.25.0`。
- [ ] 使用 `FixedLagTrajectoryWindow` 渲染实时预览尾线时，在暂停、停止、无后台定位权限切后台及断档前调用 `flush(includeTentative = true)`，确保停止后落库轨迹与实时画面一致。
- [ ] 使用 `StepDistanceFuser` 时，非步行/跑步类运动调用 `setStepComplementEnabled(false)`，并在停止录制重算轨迹指标时保留 `maxOf(recalculatedMeters, liveFusedMeters)` 避免丢失步数补齐里程。

---

## 从 `v2.23.0` 升级到 `v2.24.0`

`:sportui` 行为变更。`SportPermissionSettingsScreen` 中，具有非空标题、非空用途且未覆盖 `onClick` 的 `CAMERA` 行现在直接申请系统授权。已授权或系统不再允许申请时打开应用设置。授权回调和返回前台时刷新状态。未配置相机行的宿主不受影响。未新增 Manifest 权限或修改数据库。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.23.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.24.0")
```

要保留仅打开设置的旧行为，可显式指定动作。

```kotlin
import com.robining.games.sportui.settings.SportPermissionHelper
import com.robining.games.sportui.settings.SportPermissionItem
import com.robining.games.sportui.settings.SportPermissionKind

val cameraRow = SportPermissionItem(
    kind = SportPermissionKind.CAMERA,
    title = "相机",
    description = "用于拍摄标记点照片",
    onClick = { SportPermissionHelper.openAppSettings(it) },
)
```

**宿主自查**

- [ ] 仅实际使用相机且已声明 `android.permission.CAMERA` 的宿主配置此行，按应用语言展示用途。
- [ ] 打开页面不发起申请，点击本行不重复说明。验证拒绝、授权、系统设置返回和撤销。
- [ ] 相机授权不启动拍摄，也不影响普通轨迹录制。

---

## 从 `v2.22.0` 升级到 `v2.23.0`

`:sportui` 行为变更。`SportPermissionChecklist` 在需要系统设置的权限行直接展示 `settingsLabel` 按钮，移除重复的用途弹窗。点击时重新检查授权和前置条件，目标变化只刷新。公共相机弹窗使用独立的 `sportui_camera_access_title`，说明仅描述拍照用途。无接口删除、权限声明、最低 SDK 或数据库变更。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.22.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.23.0")
```

**宿主自查**

- [ ] 同组依赖升级到同一版本，各行完整展示用途，`settingsLabel` 使用当前语言的动作名称。清单无额外说明时传 `hint = ""`。
- [ ] 只将明确点击的本行视为已说明。独立功能入口保留用途说明，前后台定位分开申请。
- [ ] 检查普通拒绝、仅可前往设置、已授权和返回后的刷新。返回不能自动继续录制。

---

## 从 `v2.21.0` 升级到 `v2.22.0`

`:sportui` 兼容新增 `SportRecordingLimitDialog`。选择接入的宿主有交互行为变更。MyTracks 和 Speedometer 在新建记录达到免费上限时展示可取消的玻璃弹窗，只有选择升级才打开付费页。原 `SportMessageDialog` 行为不变。额度、权限声明、最低 SDK 和数据库结构不变。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.21.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.22.0")
```

**宿主自查**

- [ ] 对齐同组依赖版本，按 [接入示例](USAGE.md#记录上限弹窗) 替换原有额度提示，移除重复 Toast 和自动跳转。
- [ ] 由宿主传入免费上限及当前场景明暗。核对普通页、全屏地图、深浅图层与长文案。
- [ ] 取消、点外部或返回只关闭提示。选择升级时先关闭提示并复核权益。已购用户与续记不受影响。

---

## 从 `v2.20.0` 升级到 `v2.21.0`

`:sportui` 新增两参数系统栏接口，原单参数接口行为不变。产品预设行为变更仅涉及 MyTracks。免费保留 4 条实录，规划不再占用额度。权限、最低 SDK 与数据库结构不变。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.20.0")
```

```kotlin
SportSystemBars(lightBackground = pageLight)
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.21.0")
```

```kotlin
SportSystemBars(lightStatusBackground = pageLight && !darkCoverVisible, lightNavigationBackground = pageLight)
```

宿主升级自查

- [ ] 统一库版本。仅上下背景不同的页面需要传入第二个值，检查关闭覆盖层能还原两种颜色。
- [ ] 使用 MyTracks 预设时执行 `python3 -B miaozhi/sport-profiles/generate.py --product mytracks --write`，两端绑定应生成 `countPlannedRoutes = false`。3 条实录加多条规划时仍可新建，4 条实录后再新建需升级，续记不受影响。
- [ ] 验证品牌头图、普通设置和全屏地图分别按实际背景取色。

---

## 从 `v2.19.0` 升级到 `v2.20.0`

`:sportui` 新增可选的独立玻璃弹窗。接入后 Android 12 及以上会在弹窗显示期间监听跨窗口模糊开关，实时切换降级底色。旧 API、权限、最低 SDK、数据库及原有 Haze 覆盖层不变。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.19.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.20.0")
```

宿主升级自查

- [ ] 统一版本。使用独立窗口时参照 [接入示例](USAGE.md#独立玻璃弹窗)，宿主继续提供文字、回调与产品色。
- [ ] 下拉菜单传 dp 偏移，锚定菜单传绝对屏幕像素。底部面板移除重复的导航栏和输入法留白。
- [ ] 检查返回关闭、亮暗切换、关闭模糊后的可读性。系统授权弹窗仍由系统管理。

---

## 从 `v2.18.0` 升级到 `v2.19.0`

`:sportcore` 新增可选的 `RecordingInterval<T>`。这是兼容性 API 扩展。接入的宿主可在没有新定位时按间隔写入最近合格位置。默认行为、权限、依赖、最低 SDK 和数据库结构不变。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.18.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.19.0")
```

宿主升级自查

- [ ] 统一依赖版本。未接入定时记录的产品无需调整录制逻辑。
- [ ] 按 [定时记录示例](USAGE.md#定时记录无-ui) 处理首点、暂停、恢复与撤权。定位和定时器使用同一实例，回调延迟时只写一次。
- [ ] 检查零间隔仍使用原策略，旧轨迹能读取和续记。本版本无需升级表。以后修改持久化结构时同步提升库版本号、注册迁移，并验证旧数据保留。

---

## 从 `v2.17.0` 升级到 `v2.18.0`

`:sportui` 新增可选单选底部面板。行为变更仅影响接入的页面，其余接口、权限、依赖和最低 SDK 不变。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.17.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.18.0")
```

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

- [ ] 所有直接引用的公共模块统一升级。将面板按条件放在根 `Box` 最后，选择和取消都要关闭。
- [ ] 保留原设置值和会员策略。核对顺序、选中标记、未知旧值、列表滚动和横屏取消。
- [ ] 验证遮罩、返回和连点不会误写偏好。回退时恢复旧面板及原依赖版本。

---

## 从 `v2.16.0` 升级到 `v2.17.0`

`:sportcore`、`:sportui` 新增可选接口。接入后的行为变更涉及底图和前景颜色的选择。原布尔接口保持兼容，无新增权限、依赖或 SDK 要求。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.16.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.17.0")
```

```kotlin
val mapStyle = com.robining.games.sportui.glass.resolveMapAppearance(
    themeLight = true, styleLight = null, hybrid = true
)
val lightMap = mapStyle == com.robining.games.map.MapAppearance.LIGHT
```

- [ ] 所有直接引用的公共模块统一升级。仅需规则时单独使用 `sportcore:v2.17.0` 的 `resolveMapSurface`。
- [ ] 用同一设置快照驱动地图与覆盖层，验证卫星、混合、切换瓦片后返回、主题变化、地图重建与退出后普通页面栏色。
- [ ] 若需回退，先还原宿主对新 API 的调用，再统一恢复旧版依赖。

---

## 从 `v2.15.0` 升级到 `v2.16.0`

影响 `:sportui`，兼容扩展和行为变更。权限中心与语音播报设置页共用普通页面的玻璃返回键，返回说明使用本地化资源，标题增加无障碍标题语义。页面签名不变。行内编辑组件按需接入。未新增依赖、权限、初始化或 SDK 要求。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.15.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.16.0")
```

已使用 `SportPermissionSettingsScreen` 或 `SportVoiceDistanceScreen` 的宿主保持现有调用。自建设置页可选用以下写法。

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

升级自查

- [ ] 公共模块统一到 `v2.16.0`。检查长标题、返回动作、亮暗切换及从地图返回时的系统栏。
- [ ] 使用行内数字编辑时确认空串、零和超出范围的处理由宿主决定。检查键盘完成、焦点切换和直接返回时不会重复保存。
- [ ] 保留原业务的单位、购买权限及提醒生效规则。

---

## 从 `v2.14.0` 升级到 `v2.15.0`

影响 `:sportcore` 与 `:sportui`，属于兼容扩展、构建配置和按需启用的行为变更。旧通知入口仍打开应用通知设置。传入实际渠道 ID 后，单独被关闭的渠道可以直达对应设置。新增 `SportPermissionChecklist` 承担逐项授权、前台复查和设置二次确认。已有 `SportPermissionSwitch` 在已授权只读状态保留主题强调色，仍不能反向撤销。未新增 Manifest 权限、依赖、SDK 门槛或初始化步骤。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.14.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.14.0")
```

```kotlin
fun openNotifications(context: android.content.Context) =
    com.robining.games.sportui.settings.SportPermissionHelper.openNotificationSettings(context)
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.15.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.15.0")
```

```kotlin
fun openNotifications(context: android.content.Context, channelId: String) =
    com.robining.games.sportui.settings.SportPermissionHelper.openNotificationSettings(context, channelId)
```

**宿主自查**

- [ ] 同步模块版本。使用服务实际创建的渠道 ID，分别验证未创建、单渠道关闭、应用总开关关闭和运行时拒绝。应用内跳转之前解释用途。
- [ ] 接入[逐项授权清单](USAGE.md#逐项授权清单)时移除原面板的 launcher，保留申请历史、渠道 ID 与产品必选策略。后台定位必须配置前台定位行。
- [ ] 验证用户取消、快速连续点击、设置返回及系统版本不需要申请的项目。仅点击完成且复查通过才能继续。回退时恢复原面板和无渠道参数入口，再降级坐标。

## 从 `v2.13.0` 升级到 `v2.14.0`

影响 `:sportui`，属于接口扩展、构建配置和行为变更。`GlassRole` 新增 `DIALOG`，宿主对该枚举的穷尽式 `when` 应补充分支。保留原 `SportPermissionSheet` 签名，新增 `glass` 重载。标题和说明随列表滚动，底部按钮固定，最大宽度 560dp，点击遮罩边缘不再穿透。未增加权限、依赖和初始化步骤。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.13.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.14.0")
```

**宿主自查**

- [ ] 对齐各模块版本，检查使用 `GlassRole` 的穷尽分支。已有配色可以继续使用。分场景示例见 [USAGE](USAGE.md#聚合权限面板的玻璃外观)。
- [ ] 用普通页、浅深地图、横屏大字和无 Haze 采样的内容检查滚动、颜色、按钮与返回。弹层不要放入自身采样区。
- [ ] 检查忙碌、普通拒绝、前台定位未授权时点击后台定位、从设置返回。取消后不得自动开始。回退时移除新参数、枚举分支及类型引用，再还原依赖。

## 从 `v2.12.0` 升级到 `v2.13.0`

影响 `:sportui`，属于构建配置和行为变更。保留单权限 API，系统回调为空时不再写入已申请历史。精确定位申请自动带上粗略定位。首次仅获得大致位置不会被判为拒绝升级精度。未新增 Manifest 权限、依赖或初始化步骤。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.12.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.13.0")
```

**宿主自查**

- [ ] 所有 Android 模块统一版本，宿主声明实际使用的权限。精确定位需在 Manifest 同时声明粗略定位。独立的后台定位按系统版本和前台授权状态分步处理。
- [ ] 参照 [同一用途的一组权限](USAGE.md#同一用途的一组权限) 接入。保留原申请历史，确认功能允许大致位置后再选择 `acceptAny = true`。旧版没有单独记录升级拒绝，首次可能需要重新尝试系统申请。
- [ ] 验证旋转、取消、普通拒绝、保留大致位置、升级精度、设置返回和授权撤销。回退时先恢复原有权限入口，再降级依赖。

## 从 `v2.11.0` 升级到 `v2.12.0`

影响 `:sportcore` 与 `:sportui`，属于构建配置及行为变更。新增 `RecordingMarker` 和 `SportRecordingPopup`。`SportMapScreen` 的录制菜单带锚点箭头、暂停标题和取消行，结束采用普通文字色。`SportMessageDialog` 空标题不再留白。原有录制动作工厂和独立 Popover 仍保留既有危险色。未修改权限、minSdk、依赖关系或产品 schema。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.11.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.11.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.12.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.12.0")
```

**宿主自查**

- [ ] 各模块版本一致。用 `recordSheetLabels` 传本地化标题、动作与取消文案。核对横屏、浅深地图、暂停菜单和点外部关闭。
- [ ] 自有弹窗若需红色结束操作，按 [USAGE](USAGE.md) 使用 `finishDestructive = true`。检查空标题的消息布局。
- [ ] 选择使用定位标记时先确认产品规则。验证无定位、信号丢失、应用重启和保存期间才首次定位。回退需还原新 API 调用与版本。

## 从 `v2.10.0` 升级到 `v2.11.0`

影响 `:sportcore`，属于构建配置变更及可选新 API。新增无 UI 的 `recordingAccess` 与 `canOpenRecordedTrack`。旧接口、预设 schema 5、权限、依赖及 minSdk 不变。宿主选择接入后，已读可选提示不能跳过前台定位或系统开关，自动打开详情需等待写入且存在可用轨迹点。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.10.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.10.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.11.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.11.0")
```

**宿主自查**

- [ ] 同步使用的模块版本。纯逻辑宿主只需 sportcore，参考 [USAGE](USAGE.md)。
- [ ] 区分已提示与已授权，复查定位开关、拒绝、设置返回、会员失效和快速连点。
- [ ] 检查快速停止、写入失败、空轨迹、已有详情页和正常保存。回退时同时还原调用与依赖。

## 从 `v2.9.0` 升级到 `v2.10.0`

涉及 `:sportcore`、`:sportui` 及 `miaozhi/sport-profiles`。构建配置和行为变更，生成器对旧 schema 有破坏性变更。新增菜单分组与录制动作 API，保留既有弹窗接口。公共全屏地图录制弹窗跟随地图亮暗。未新增权限、依赖或 minSdk 要求。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.9.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.9.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.10.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.10.0")
```

使用产品预设的宿主从 schema 4 升级到 5，保留其他字段并按[登记表](miaozhi/sport-profiles/README.md)补充 `menus`。本库三份默认预设已更新。核对自定义预设后在库根执行以下命令，`--write` 会重写六个宿主的生成文件。

```sh
python3 -B miaozhi/sport-profiles/test_generate.py
python3 -B miaozhi/sport-profiles/generate.py --write
python3 -B miaozhi/sport-profiles/generate.py
```

**宿主自查**

- [ ] 同步本地版本，直接使用核心类型时显式依赖 sportcore。旧版生成器与旧预设须一起回退。
- [ ] 按 ID 绑定操作。验证重排、隐藏空组、空结果、权限和会员拦截、危险动作确认。
- [ ] 分别切换主题和地图样式，检查弹窗、暂停、继续和结束，确认弹窗关闭后不重复执行。

## 从 `v2.8.0` 升级到 `v2.9.0`

影响 `:sportcore`、`:sportui`，属于行为变更与构建配置变更。新增无 UI 权限决策、单权限请求、分组菜单、消息框与权限聚合面板。水印相机默认申请和声明了相机权限的拍照打卡改为先告知用途。用户取消时留在当前页，已授权直接继续，再申请时结合本地申请历史与系统状态决定是否显示设置引导。新增资源 `sportui_camera_purpose`。没有新增 Manifest 权限，也没有调整 minSdk。现有水印相机回调保留，宿主接管后自行负责用途说明。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.8.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.8.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.9.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.9.0")
```

**宿主自查**

- [ ] 同步各模块版本。沿用默认相机申请时移除重复的系统申请，保留自定义回调时按 [USAGE](USAGE.md) 的示例显式说明用途。
- [ ] 检查首次申请、取消、普通拒绝、无法再次弹窗、设置返回未授权、授权后撤销。测试相机无硬件及拍照打卡仅调用外部相机的路径。
- [ ] 聚合页分别检查必选与可选项，开始前复查权限和定位开关，确认返回设置不会自动开始录制。
- [ ] 若回退，同时还原宿主对新增 API 的调用及依赖版本。旧版不会读取新偏好。

## 从 `v2.7.0` 升级到 `v2.8.0`

`:sportui` 行为与构建配置变更。`SportSystemBars` 签名保持，改为每窗口按挂载顺序管理状态栏与导航栏，关闭弹层后采用下层最新颜色。新增内部视图标签资源 `sportui_system_bar_layers`。无权限、minSdk 或预设变更。

**Before**
```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.7.0")
```

**After**
```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.8.0")
```

```kotlin
// Compose 页面内容
SportSystemBars(lightBackground = lightMap)
if (photoOpen) SportSystemBars(lightBackground = false)
```

**宿主自查**

- [ ] 同步所有模块版本，保留窗口透明设置，移除同一页面上重复设置图标颜色的副作用。
- [ ] 检查主题切换、照片查看、地图返回、弹层交错退出及旋转重建。独立窗口分别挂载。
- [ ] 需要回退时同时还原直接控制窗口的宿主代码与库版本。

## 从 `v2.6.0` 升级到 `v2.7.0`

- 构建配置变更涉及所有库版本。`:sportcore` 新增无 UI 的 `SportNavigation`，`:sportui` 新增可选 `SportTabBar`。旧 API 保留，权限和 minSdk 不变。
- `:miaozhi` 运动产品生成器存在破坏性配置变更。schema 3 需迁到 4。未使用生成器的宿主无需迁移 JSON。
- 六端接入后的行为变化包括底栏等宽命中、无障碍选中状态、地图判定跟随原生路由。MyTracks Android 重建保留选择，StepToday 鸿蒙非首页启动直接挂载目标。默认顺序、首次启动页、权益与品牌配色仍由产品提供。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.6.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.6.0")
```

```kotlin
val order = profile.tabOrder(nativeIds)
val start = order[profile.startIndex]
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.7.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.7.0")
```

```kotlin
val nav = com.robining.games.sportcore.SportNavigation(profile, nativeIds, mapRoute = "map")
val order = nav.tabOrder
val start = nav.launchTab()
```

上例要求已登记 `map`。StepToday 使用 `workout`，没有地图的应用省略第三个参数。使用产品生成器时先合入[三个 schema 4 预设](miaozhi/sport-profiles/README.md)的 `schema` 和 `tabBar` 字段，保留其他自定义值，在库根运行以下命令。鸿蒙同步切换 v1.7.0 的 HAR 和锁文件。

```sh
python3 -B miaozhi/sport-profiles/test_generate.py
python3 -B miaozhi/sport-profiles/generate.py --write
python3 -B miaozhi/sport-profiles/generate.py
```

**宿主自查**

- [ ] 所有 Android 坐标版本一致。仅用核心可省略 sportui，底栏接入示例见 [USAGE](USAGE.md)。
- [ ] 重排后检查首屏、通知跳转、返回、旋转与重启。无效目标回退，重复点击不重复执行切页副作用。
- [ ] 验证主题和地图明暗相反时的系统栏、TabBar 文字、图标与选中态。核对大字体、本地化、无障碍和玻璃降级。
- [ ] 回退时同时还原旧生成器、JSON、六份绑定和宿主版本。

## 从 `v2.5.0` 升级到 `v2.6.0`

`:sportui` 新增场景、角色、系统栏和静态磨砂渲染 API。接入后普通页的系统栏与 TabBar 跟随应用主题，全屏地图使用当前底图，离开地图后恢复主题。既有入口保留。构建配置更新为 v2.6.0，无 schema、权限、数据或 minSdk 变更。Speedometer 接入后，深色全屏地图的会员横幅与底栏使用相同底色，轨迹回放跟随地图样式。MyTracks 与 StepToday 保留各自主题及边框参数。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.5.0")
```

```kotlin
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import com.robining.games.sportui.glass.mapGlassSurface

val mapControl = Modifier.mapGlassSurface(CircleShape, hazeState = null, light = false)
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.6.0")
```

```kotlin
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import com.robining.games.sportui.glass.*

val mapControl = Modifier.sceneGlass(
    CircleShape, null, GlassScene.FULLSCREEN_MAP, light = false, role = GlassRole.CONTROL,
)
```

**宿主升级自查**

- [ ] 全套依赖使用同版本。保留宿主地图源枚举、主题、会员入口和导航顺序。
- [ ] 地图主屏、回放、海拔页共用有效地图亮暗。对照浅色应用配深色地图、反向组合、卫星和固定瓦片。核对系统栏与菜单。
- [ ] 以 `overlayLight` 结果驱动 `SportSystemBars` 和 TabBar，检查切 Tab、前后台切换和地图返回普通页面，避免多处同时设置系统栏。
- [ ] 普通页面与全屏地图分别检查控制、面板、导航和横幅。无采样时检查降级色、圆角、文字对比度。真机实测滚动和地图拖动时的帧率。

## 从 `v2.4.0` 升级到 `v2.5.0`

`:frame`、`:sportcore` 新增可选网络接口、输入解析与查询来源。`:sportui` 有行为变更，包括默认图钉、升级提示、输入校验与手动选点时取消旧请求。`:miaozhi` 产品生成器有构建配置变更，schema 2 需升级为 3。库不新增定位权限，使用新客户端会将坐标发给 OpenTopoData，失败后可能发给 Open-Meteo。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.4.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.4.0")
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.5.0")
implementation("com.github.karsonluos.agame-common:sportui:v2.5.0")
// 采用公共网络请求时增加
implementation("com.github.karsonluos.agame-common:frame:v2.5.0")
```

自维护预设把 `"schema": 2` 改为 `"schema": 3`。MyTracks 新增 `"countPlannedRoutes": true` 并设置 `"freeTrackLimit": 4`，Speedometer 新增 `"overspeedCooldownMs": 3000, "extendedGpx": true`。StepToday 只升级 schema。完整文件见[三款产品预设](miaozhi/sport-profiles/README.md)。旧的记录门槛可用 3 和 false 复原。使用新版预设后在仓库根目录执行以下命令。

```sh
python3 -B miaozhi/sport-profiles/test_generate.py
python3 miaozhi/sport-profiles/generate.py --write
python3 miaozhi/sport-profiles/generate.py
```

**宿主升级自查**

- [ ] 同步依赖版本和双端绑定，核对 MyTracks 规划行与 3 / 4 条边界、会员页数字和续记。
- [ ] 检查告知与授权，确认允许访问两个服务后再接入。原网络回调仍可使用。
- [ ] 如需无图钉显式传 `markerForPoint = { null }`。自有额度弹窗继续用 `onQuotaExceeded`。自动定位不弹窗，手动选点、快速切换、退出与失败不能重复扣次。
- [ ] 核对 Speedometer 非录制播报、暂停静默、超速冷却与 GPX 本地时间、UTC、Garmin 选项。核对 StepToday 先进入地图、手动查询才提示升级。

## 从 `v2.3.0` 升级到 `v2.4.0`

涉及 `:sportcore` 新增 API、`:miaozhi` 配置生成器 schema 2 和整套构建版本。原有库接口保留。自维护 JSON 必须新增 `distanceReport` 并升级 schema。选择 `CURRENT_DISTANCE` 的宿主在跳点后从实际播报整数继续累计。保留原整档播报的宿主选 `INTERVAL_BOUNDARY`。已有周期序号的宿主选 `MILESTONE_INDEX`，继续单独保存起点和序号。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.3.0")
```

```kotlin
val distance = 35900.0
val latest = kotlin.math.floor(distance / 1000.0 / 10).toInt() * 10 // 30
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportcore:v2.4.0")
```

```kotlin
import com.robining.games.sportcore.*

val tracker = DistanceReportTracker(DistanceReportPolicy(DistanceReportMode.CURRENT_DISTANCE))
val latest = tracker.evaluate(35900.0, 10, 0.001) // 35
val following = tracker.evaluate(40000.0, 10, 0.001) // null
```

**宿主自查**

- [ ] 统一更新坐标。使用产品预设时按[三份配置](miaozhi/sport-profiles/README.md)修改并执行 `python3 miaozhi/sport-profiles/generate.py --write`，再去掉 `--write` 检查。
- [ ] 区分累计米数、显示距离与周期序号。续录测试同一条记录恢复，新记录不得继承旧游标。
- [ ] 检查暂停、关闭、跨多档、单位切换和手动重置。确认重置只影响播报，原轨迹总里程和历史数据保持不变。

---

## 从 `v2.2.0` 升级到 `v2.3.0`

涉及 `:sportcore`（新增 JVM 模块）、`:sportui`（依赖与行为变更）。整套制品统一升版。原海拔页签名保留，手动选点优先于迟到的自动定位。过期请求、重复回调及非有限海拔不再触发成功回填。业务副作用需要移到最新结果的成功回调。

**Before**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.2.0")
```

```kotlin
SportAltitudeQueryScreen(currentLocation = location, onBack = onBack,
    onQueryAltitude = { point -> fetch(point)?.also { consumeQuota() } })
```

**After**

```kotlin
implementation("com.github.karsonluos.agame-common:sportui:v2.3.0")
implementation("com.github.karsonluos.agame-common:sportcore:v2.3.0")
```

```kotlin
SportAltitudeQueryScreen(currentLocation = location, onBack = onBack,
    onQueryAltitude = { point -> fetch(point) },
    onAltitudeResolved = { _, _ -> consumeQuota() })
```

宿主自查

- [ ] 同一版本目录锁定全套模块，确认 Maven 仓库包含 sportcore 和 sportui。手工集成 AAR 时补上 sportcore JAR。
- [ ] 检查海拔页的扣次和标记回写只发生一次，覆盖快速切点、退出、零值、负值和失败重试。
- [ ] 使用预设的宿主保留原导航索引、记录计数范围及已验证会员来源。此版本不增加权限或修改数据库。
- [ ] 回退时同时回退宿主绑定与库版本，避免旧页面仍引用新类。

## 从 `v2.1.1` 升级到 `v2.2.0`（通用轨迹导出、非消耗内购管理、计步源与多语言资源）

本版本为**向后兼容的次版本升级**（不破坏 `v2.1.1` 现有调用），新增并沉淀了以下跨 App 公共能力：

### 1. `:trajectory` 新增通用多格式轨迹导出 `TrackExporter`（新增能力）
- 新增 `TrackExporter`（支持 CSV / NMEA / GPX / KML / KMZ），宿主无需在业务层重复拼接字符串或压缩 ZIP。

```kotlin
// 老版本（v2.1.1）：业务层自行实现 CSV/NMEA/GPX/KML/KMZ 编码
// 新版本（v2.2.0）：委托给 TrackExporter
val gpx = TrackExporter.gpx(tracks, GpxExportOptions(creator = "MyApp"))
val kmz = TrackExporter.kmz(TrackExporter.kml(tracks, KmlExportOptions(documentName = "Track")))
```

### 2. `:ipay` 新增非消耗型买断权益管理 `NonConsumableEntitlementManager`（新增能力）
- 新增 `NonConsumableEntitlementManager`，统一承载非消耗型商品（如去广告 / 终身高级版）的本地缓存、Google Play 对账、离线防误回收与 `IPay.Configuration` 接线。

### 3. `:ilocation` 新增硬件计步数据源 `PedometerSource`（新增能力）
- 新增 `PedometerSource`，封装 `TYPE_STEP_COUNTER` / `TYPE_STEP_DETECTOR` 计步读取与回调。

### 4. `:sportui` 与 `:frame` / 定位模块多语言补齐及组件增强
- `SportAltitudeQueryScreen` 新增可选参数 `initialPoint`、`initialAltitudeMeters`、`quickAction`、`onAltitudeResolved`，支持从标记点详情等入口直达并回填海拔。
- `SportCheckInScreen` 补充前置自拍菜单项与地点定位图标展示；`SportWatermarkCameraScreen` 维持全屏预览比例成片裁剪。
- `:frame`、`:googlelocation`、`:mapboxlocation`、`:miaozhi`、`:sportui` 补齐 `de`、`en-rGB`、`es`、`fr`、`ja`、`ko`、`tr`、`zh`、`zh-rTW` 多语言资源，并修复 `:frame` 韩文 `privacy_tips` 单引号未转义导致的 AAPT2 编译失败问题。

### `v2.2.0` 升级自查清单
- [ ] 将 `gradle/libs.versions.toml` 中的 `agame-common` 版本升至 `v2.2.0`。
- [ ] 如需复用 `TrackExporter` / `NonConsumableEntitlementManager` / `PedometerSource`，可移除业务侧重复模板代码。

---

## 从 `v2.0.1` 升级到 `v2.1.0`（局部相机更新、气压海拔/航向融合公共层、高速预设与可选 `:mapboxlocation`）

本版本为**向后兼容的次版本升级**（不破坏 `v2.0.1` 现有调用），旨在把各业务端沉淀的通用能力收口到公共库：

### 1. `:imap` / `:mapboxmap` / `:googlemap` / `:amapmap` 新增局部相机更新 `MapCameraUpdate`（新增能力）

**影响模块**：`:imap`、`:mapboxmap`、`:googlemap`、`:amapmap`

**变更内容**：
- 新增 `MapCameraUpdate(center = null, zoom = null, pitch = null, bearing = null)` 与 `AppMapController.updateCamera(update, animate = false)`。
- 任意字段传 `null` 均保留地图当前对应姿态（例如实时跟随中心点、倾角和航向时保持 `zoom = null`，不再覆盖用户双指缩放级别）；`:mapboxmap`、`:googlemap`、`:amapmap` 均提供原生实现。

```kotlin
// 老版本（v2.0.1）：moveTo 必须传非空 zoom，跟随时会重置用户缩放
// 新版本（v2.1.0）：局部更新仅修改非空字段，保留用户当前 zoom
controller.updateCamera(
    MapCameraUpdate(center = currentCoord, pitch = 45.0, bearing = heading),
    animate = false,
)
```

### 2. `:ilocation` 新增气压海拔融合、速度门控航向裁决与垂直精度补充，新增 `:mapboxlocation` 可选模块（新增能力）

**影响模块**：`:ilocation`、`:googlelocation`、`:mapboxlocation`（新增）

**变更内容**：
- 新增纯 Kotlin 策略 `AltitudeFusionFilter`（有气压计时标准大气海拔 + GPS 慢速 EMA 校准，无气压计时 GPS 海拔 EMA + 速率钳制 + 超时重锚定 + 标准大气气压估算）、`HeadingFusionPolicy`（车速/移速 ≥ 阈值时切 GPS 航迹向，静止回退罗盘并带死区防抖）及 `BarometerSource`（`Sensor.TYPE_PRESSURE` 封装）。
- `LocationRequestOptions` 新增默认关闭的可选开关 `enableBarometerAltitude: Boolean = false` 与 `preferCourseBearingMinSpeedMps: Float? = null`；`LocationSample` 新增默认可空字段 `verticalAccuracyMeters`、`pressureKpa`、`rawAltitudeMeters`；`LocationModule.createProvider(context)` 统一织入装饰器，所有定位适配器自动共享。
- `FixSupplementPolicy`、`AndroidLocationMapper` 与 `GoogleHybridLocationProvider` 补齐 `verticalAccuracyMeters` 的读取与 Fused 补充。
- 新增独立可选定位模块 `:mapboxlocation`（SPI `adapterId = "mapbox-android-fused-hybrid"`，minSdk 24）：以 Mapbox Common `DeviceLocationProviderType.ANDROID` 为主源（失败回退 `LocationManager`），GMS Fused 做 5s 补字段 / 10s 静默升主源，可与 `:googlelocation` 无缝切换对比。

```kotlin
// 可选切换 Mapbox 原生 + Fused 混合定位
LocationModule.select("mapbox-android-fused-hybrid") // 或 "google-fused-android-fallback"

// 开启气压计校准海拔 + 速度门控航向裁决（对所有定位适配器生效）
provider.start(
    listener = listener,
    options = LocationRequestOptions(
        priority = LocationPriority.HIGH_ACCURACY,
        enableBearingUpdates = true,
        enableBarometerAltitude = true,
        preferCourseBearingMinSpeedMps = 1.0f,
    ),
)
```

### 3. `:trajectory` 新增高速行车预设 `TrajectoryPolicy.VEHICLE`（新增能力）

**影响模块**：`:trajectory`

**变更内容**：
- `TrajectoryPolicy.Companion` 新增 `OUTDOOR_DEFAULT`（现有默认配置）与 `VEHICLE`（面向行车测速仪，支持最高 `150 m/s` ≈ 540 km/h）。

### 4. `:imap` 新增通用栅格离线地图能力，新增 `:openfreemap` 与 `:osmmap` 两个 SPI 地图模块（新增能力）

**影响模块**：`:imap`、`:openfreemap`（新增）、`:osmmap`（新增）

**变更内容**：
- `:imap`（包名 `com.robining.games.map.offline`）新增通用 XYZ 栅格瓦片与 MBTiles 离线地图能力：`RasterTileSource` / `RasterTileSourceRegistry`、`MapBounds` / `OfflineMapPackage` / `TileMath`、`OfflineMapManager`、`OfflineMapDownloader`、`MapTileServer`（本地回环离线优先代理）以及统一入口 `OfflineMapRuntime`（自动生成 Mapbox Style Spec v8 `CustomUri`）。`:imap` 相应新增 `api libs.kotlinx.coroutines.android` 依赖。
- 新增 `:openfreemap` 模块（SPI `adapterId = "openfreemap"`，`WGS84`）：提供 `OpenFreeMapAdapter` 与 `OpenFreeMapStyles`（浅色 `liberty` / 深色 `fiord`），底层委托 `:mapboxmap` 渲染，自动关闭路况图层。
- 新增 `:osmmap` 模块（SPI `adapterId = "osm"`，`WGS84`）：提供 `OsmMapAdapter`、`OsmTileSources` 与 `OsmMapStyles`，内置免 Key 的 `OSM_STANDARD` 与 `OPEN_SEA_MAP`，并提供 `OsmTileSources.registerThunderforest(apiKey)` 由宿主注入自己的 Thunderforest API Key（公共库不硬编码 Key 与宿主 User-Agent）。

```kotlin
// 1. 初始化与可选注册 Thunderforest 离线源
OfflineMapRuntime.install(application, userAgent = "MyApp-Android/1.0")
OsmTileSources.registerThunderforest(apiKey = BuildConfig.THUNDERFOREST_API_KEY)
MapRuntime.initialize(application, adapterId = "openfreemap")
MapRuntime.initialize(application, adapterId = "osm")

// 2. 通过 adapterId = "openfreemap" / "osm" 切换地图引擎
val controller = rememberAppMapController(adapterId = activeEngineId)
AppMap(
    adapterId = activeEngineId,
    controller = controller,
    style = MapStyleSpec.Standard(MapAppearance.LIGHT, darkTheme = isDark),
)
```

### 5. 新增 Android Sport 通用 UI 模块库 `:sportui`（新增能力）

**影响模块**：`:sportui`（新增）

**变更内容**：
- 新增可按需组合、支持深浅色主题配置（`SportUiTheme` / `SportUiPalette`）的运动类 Compose UI 库 `:sportui`（坐标：`com.github.karsonluos.agame-common:sportui:v2.1.0`，自动传递 `:imap`），内部按 10 个能力子包解耦：
  - `theme` / `glass`：深浅色主题与重力倾斜液态玻璃修饰符（`glassSurface`、`GlassCircleButton`、`mapGlassSurface` 等）；
  - `telemetry`：`SportGForceCard`、`SportCompassRulerCard`、`SportInclinometerCard`、`SportAccelerationCard` / `SportTelemetryGridCard`、`SportMusicCard`、`SportTrendChartCard`；
  - `map`：`SportMapScreen`（支持交互回调与自定义浮层插槽）、`SportMapSettingsScreen`、`SportMapEnginePickerScreen`、`SportOfflineMapScreen`（直接对接 `:imap` `OfflineMapRuntime`）、`SportAltitudeQueryScreen`、`SportMapSearchSheet`、`SportMarkersScreen`、`SportMarkerGuideScreen`；
  - `tracks`：`SportRecordActionSheet`、`SportTracksScreen`（支持异步缩略图插槽）、`SportTrackDetailScreen`、`SportTrackReplayScreen`（可配置三模式回放工作台 + 速度/海拔/气压三轴交互图表 + 分享预览）、`SportTrackRetraceScreen`（循迹返航）、`SportTrackExportScreen`（多格式导出与付费锁配置）、`SportTrackGeometry`、`SportLineChart`；
  - `voice` / `settings` / `about` / `checkin` / `dialog` / `picker` / `format`：`SportVoiceDistanceScreen`、`SportPermissionSettingsScreen`、`SportAboutScreen`（内置抖音版与 SF 图标预设）、`SportCheckInScreen`（内置 4 张默认背景图并支持自定义）、`SportGlassBottomSheet` / `SportGlassPopupMenu` / `SportGlassDialog` / `SportPermissionDialog`（支持合并多权限披露）、`SportWheelPickerSheet` / `SportWheelPickerPopup` / `SportDateWheelPickerSheet` / `SportAgePickerSheet`、`SportUnitFormatter`（含 `DMS`/`DDM`/`DECIMAL`/`UTM`/`MGRS` 与坐标文本解析）。

### `v2.1.0` 升级自查清单

- [ ] 实时跟随地图如需保留用户缩放级别，可改用 `controller.updateCamera(MapCameraUpdate(center = ..., pitch = ..., bearing = ...))`。
- [ ] 需要气压计海拔平滑/实时气压 `kPa` 或车载速度门控航向的业务，在 `LocationRequestOptions` 开启 `enableBarometerAltitude = true` / `preferCourseBearingMinSpeedMps = 1.0f`。
- [ ] 如需使用 Mapbox 原生定位混合策略，引入 `com.github.karsonluos.agame-common:mapboxlocation:v2.1.0` 并调用 `LocationModule.select("mapbox-android-fused-hybrid")`。
- [ ] 如需使用 OpenFreeMap 或 OSM（含 MBTiles 离线下载），按需引入 `:openfreemap` / `:osmmap` 并在宿主侧通过 `OfflineMapRuntime.install(context, userAgent = ...)` 与 `OsmTileSources.registerThunderforest(apiKey)` 注入配置。

---

## 从 `v2.0.0` 升级到 `v2.0.1`（定位与轨迹解耦、地图归属避让、批量多边形/地名下插槽与连续引导箭头）

本版本包含 `:ilocation` 解除 `:trajectory` 反向依赖的架构修正，以及 `:imap` / `:ilocation` 的多项向后兼容能力增强。

### 1. `:imap` / `:mapboxmap` / `:googlemap` / `:amapmap` 新增地图通用渲染与视口能力（新增能力）

**影响模块**：`:imap`、`:mapboxmap`、`:googlemap`、`:amapmap`

**变更内容**：
- **版权/Logo 归属避让**：新增 `MapAttributionAlignment`（`BOTTOM_START` / `BOTTOM_END`）与 `MapAttributionPlacement(alignment, marginBottomPx, marginHorizontalPx, infoOffsetPx)`；`AppMap(...)` 与 `MapAdapter.MapCanvas(...)` 新增可选参数 `attributionPlacement: MapAttributionPlacement? = null`。
  - `:mapboxmap` 动态调整原生 Mapbox Logo 与 ⓘ 归属按钮的对齐与边距，避免被底部卡片/面板遮挡；
  - `:amapmap` 同步高德 Logo 位置与底部边距；
  - `:googlemap` 安全忽略（不调用 `setPadding`，避免偏移相机投影中心）。
- **多边形图层插槽与自动合批**：新增 `MapPolygonPlacement`（`ABOVE_BASE_MAP` / `BELOW_LABELS`），`MapPolygon` 新增 `placement` 参数（默认 `ABOVE_BASE_MAP`）。
  - `:mapboxmap` 将共享相同样式签名 `(placement, zIndex, fillColor, strokeColor, strokeWidthDp)` 的多个 `MapPolygon` 自动合批为单个 `MultiPolygon` GeoJSON Source + 1 个 FillLayer（透明填充时跳过）+ 1 个 LineLayer（无描边时跳过），支撑上千个足迹/热力网格而不产生图层爆炸；
  - `placement = MapPolygonPlacement.BELOW_LABELS` 在 Mapbox Standard 样式自动放入 `middle` slot（道路之上、地名注记之下），非 Standard 样式自动插在首个 `symbol` 图层下方；`:googlemap` / `:amapmap` 对其压低有效 `zIndex` 并增加多边形 diff 缓存。
- **路线连续沿线箭头模式**：新增 `MapRouteArrowStyle`（`NONE` / `SAMPLED` / `CONTINUOUS`），`MapRoute` 及 `MapRoute.singleSegment(...)` 新增 `arrowStyle` 参数与 `effectiveArrowStyle` 属性（完全兼容 `showDirectionArrows`）。
  - `CONTINUOUS` 在 `:mapboxmap` 走 `SymbolPlacement.LINE` 沿线密集随图旋转箭头（支持多条并发，适合点对点导航引导线）；在 `:googlemap` / `:amapmap` 自动降级为缩放自适应采样箭头。
- **视口像素尺寸**：`AppMapController` 新增 `viewportWidthPx: Int` 与 `viewportHeightPx: Int` 只读属性，供离线选区反投影、比例尺计算等场景直接使用。
- **地图缓存清理**：`MapAdapter` 与 `MapRuntime` 新增 `clearCache(context, adapterId, onComplete)`（`:mapboxmap` 委派至 `MapboxMap.clearData`，其它适配器默认返回 `true`）。

**使用示例（Before → After）**：

```kotlin
// 老版本（v2.0.0）：需要直接触碰底层 MapView 调 logo 边距、单写足迹雾层和引导线
// 新版本（v2.0.1）：全程通过 :imap 声明式 API 完成
val guideRoute = MapRoute.singleSegment(
    id = "guide-line",
    points = listOf(MapRoutePoint(origin), MapRoutePoint(target)),
    color = Color(0xFF00D91A),
    widthDp = 8f,
    smooth = false,
    arrowStyle = MapRouteArrowStyle.CONTINUOUS,
)
val fogPolygon = MapPolygon(
    id = "world-fog",
    points = worldRect,
    holes = exploredBlockRings,
    fillColor = Color(0x80555555),
    placement = MapPolygonPlacement.BELOW_LABELS,
)

AppMap(
    adapterId = activeEngineId,
    controller = controller,
    style = styleSpec,
    routes = listOf(guideRoute),
    polygons = listOf(fogPolygon) + glowCellPolygons,
    attributionPlacement = MapAttributionPlacement(
        alignment = MapAttributionAlignment.BOTTOM_END,
        marginBottomPx = bottomPanelHeightPx,
        marginHorizontalPx = horizontalMarginPx,
    ),
)

// 读取视口尺寸反算选区边界
if (controller.viewportWidthPx > 0 && controller.viewportHeightPx > 0) {
    val topLeft = controller.unproject(Offset(insetPx, insetPx))
    val bottomRight = controller.unproject(
        Offset(controller.viewportWidthPx - insetPx, controller.viewportHeightPx - insetPx),
    )
}
```

### 2. `:ilocation` 解除对 `:trajectory` 的反向依赖 & 新增 `LocationSample.isMock`（破坏性变更 / 新增能力）

**影响模块**：`:ilocation`、`:amaplocation`、`:googlelocation`

**变更内容**：
- `:ilocation` 移除 `api project(":trajectory")`，定位模块不再强制拉入轨迹卡尔曼滤波、速度融合与路线配色算法；定位策略与高德纠偏内部改用轻量自包含的 `LocationGeoMath`。
- 移除 `LocationSample.toTrajectorySample()`；需要同时使用定位与轨迹引擎的宿主，请显式依赖 `:trajectory` 并在宿主侧自行映射为 `TrajectorySample`。
- `ImuMotionSource` 与 `StepCounterBatches` 的诊断回调由 `TrajectoryTracer` 替换为定位模块自有的 `MotionTracer`（同为 `fun interface`，Lambda 写法无需改动，仅显式类型名变更）。
- `LocationSample` 新增默认字段 `val isMock: Boolean = false`；`AndroidLocationMapper.toLocationSample(...)` 在 API 31+ 读取 `Location.isMock`，低版本读取 `Location.isFromMockProvider`，供诊断日志或防作弊校验使用。

**老版本升级方式**：

```kotlin
// 老版本（v2.0.0）：依赖 :googlelocation 隐式带入 :trajectory，并直接调 sample.toTrajectorySample()
implementation("com.github.karsonluos.agame-common:googlelocation:v2.0.0")
val trajectorySample = sample.toTrajectorySample()
val imu = ImuMotionSource(context, listener, TrajectoryTracer { tag, msg -> log(tag, msg()) })

// 新版本（v2.0.1）：按需显式声明 :trajectory，定位与轨迹彻底解耦
implementation("com.github.karsonluos.agame-common:googlelocation:v2.0.1")
implementation("com.github.karsonluos.agame-common:trajectory:v2.0.1")

val trajectorySample = TrajectorySample(
    latitude = sample.latitude,
    longitude = sample.longitude,
    altitudeMeters = sample.altitudeMeters,
    accuracyMeters = sample.accuracyMeters,
    timestampMillis = sample.recordedAtMillis,
    elapsedRealtimeNanos = sample.elapsedRealtimeNanos,
    speedMetersPerSecond = sample.speedMetersPerSecond,
    speedAccuracyMetersPerSecond = sample.speedAccuracyMetersPerSecond,
    courseAccuracyDegrees = sample.courseAccuracyDegrees,
    isPreciseSource = sample.isPreciseSource,
    isFusedSource = sample.providerName?.contains("fused", ignoreCase = true) == true,
)
val imu = ImuMotionSource(context, listener, MotionTracer { tag, msg -> log(tag, msg()) })
```

### `v2.0.1` 升级自查清单

- [ ] 如同时使用定位与轨迹算法，已在宿主 Gradle 显式添加 `com.github.karsonluos.agame-common:trajectory:v2.0.1`，并迁移 `LocationSample.toTrajectorySample()` 与 `MotionTracer`。
- [ ] 如实现了自定义 `MapAdapter`，在 `MapCanvas(...)` 重写签名中补齐 `attributionPlacement: MapAttributionPlacement?` 参数。
- [ ] 需要 Mapbox 版权标避让底部卡片的页面，可改用 `AppMap(..., attributionPlacement = ...)`，不再直接访问底层 `MapView`。
- [ ] 足迹迷雾/区域覆盖类 `MapPolygon` 可设置 `placement = MapPolygonPlacement.BELOW_LABELS` 以避免遮挡地名。

---

## 从 `v1.0.9` 升级到 `v2.0.0`（SDK 化重构 + 轨迹/定位/多引擎地图升级）

本次升级包含两阶段改造：
- **P0（独立运行、隐私合规与业务剥离）**：新增 `:miaozhi` 模块并剥离 `:frame` 妙智业务资产；广告与支付不再隐式依赖 `:frame`；高德不再写死隐私同意；移除硬编码测试设备 ID；修正 `:gpgsranking` `minSdk=24` 与 R8 规则。
- **P1（契约收口、依赖边界治理与范式统一）**：5 个契约模块全部启用 Kotlin `explicitApi()`；公开 `LiveData` 收口为只读；`:ipay` 引入强类型 `IPay.PayToken` 并将 `offers` 提上 `IProductDetail`；`:gpay` 收口 Billing 类型泄露；`:iranking` 补齐 `RankingModule` 并统一 SPI + 显式注册；修正 `doOnInitCompleted`、高德地图 `bearing`/增量渲染与定位日志/缓存默认策略；对齐全部模块的 `api`/`implementation` 依赖边界。

---

### 1. `:frame` 业务剥离 & 新增 `:miaozhi` 模块（破坏性变更）

**影响模块**：`:frame`、`:miaozhi`

**变更内容**：
- `:frame` 移除了妙智 8 款游戏的 Logo 图片（`logo_*.png`）、多语言游戏文案（`game_*`）、`GameContext.PACKAGE_NAME_*` 常量、`enum class Game`、硬编码的妙智官网/隐私/条款/商店链接，以及 Manifest 中的 `<queries>` 和 `ACCESS_WIFI_STATE` / `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` / `AD_ID` 权限。
- 以上妙智专属资产、常量、游戏目录与 `<queries>` 已完整迁移至新模块 `:miaozhi`（坐标：`com.github.karsonluos.agame-common:miaozhi:v2.0.0`）。
- `:frame` 的 `GameCenter` 改为默认留空的可配置对象，通过 `GameCenter.configure(...)` 与 `RecommendedApp` 注入品牌链接和推荐列表；未配置链接或推荐列表时，`SettingFragment` 自动隐藏对应条目。

#### 升级方式 A：妙智自有游戏项目（推荐，几乎零改动）

**Gradle 依赖替换**：

```kotlin
// 老版本（v1.0.9）
implementation("com.github.karsonluos.agame-common:frame:v1.0.9")

// 新版本：替换为 miaozhi（已通过 api 传递 :frame）
implementation("com.github.karsonluos.agame-common:miaozhi:v2.0.0")
```

引入 `:miaozhi` 后，`MiaozhiStartupInitializer` 会在启动时自动执行 `Miaozhi.applyToFrame(context)`，自动恢复：
1. 妙智隐私政策、服务条款、联系我们、开发者主页 URL；
2. 设置页 8 款游戏推荐列表与图标/文案；
3. 开屏页按包名匹配游戏 Logo（若宿主未手动设置 `SplashManager.overrideLogoResId`）；
4. 8 款游戏包名的 Manifest `<queries>`。

**代码引用迁移（仅当宿主代码直接引用了旧常量/枚举时）**：

```kotlin
// 老版本（v1.0.9）
import com.robining.games.frame.common.Game
import com.robining.games.frame.common.GameCenter
import com.robining.games.frame.common.GameContext

val url = GameCenter.URL_PRIVACY_POLICY
val pkg = GameContext.PACKAGE_NAME_KLOTSKI
val game = Game.findByPackageName(packageName)

// 新版本
import com.robining.games.miaozhi.MiaozhiBrand
import com.robining.games.miaozhi.MiaozhiGame

val url = MiaozhiBrand.URL_PRIVACY_POLICY
val pkg = MiaozhiBrand.PACKAGE_NAME_KLOTSKI
val game = MiaozhiGame.findByPackageName(packageName)
```

> 若宿主禁用了 `androidx.startup`，请在 `Application.onCreate()` 中手动调用 `Miaozhi.applyToFrame(this)`。

#### 升级方式 B：非妙智通用项目

继续依赖 `:frame`，按需在 `Application.onCreate()` 中注入宿主自己的品牌链接与推荐列表：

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

> **权限检查**：`:frame` 不再向宿主合并 `READ_EXTERNAL_STORAGE`、`WRITE_EXTERNAL_STORAGE`、`ACCESS_WIFI_STATE` 和 `com.google.android.gms.permission.AD_ID`。如业务自身需要这些权限，请在宿主 `AndroidManifest.xml` 中显式声明（注：集成 AdMob SDK 时，Google Ads SDK 自身清单仍会按官方规则声明 `AD_ID`）。

---

### 2. 广告模块解耦 `:frame` & 移除硬编码测试设备 ID（行为变更）

**影响模块**：`:iads`、`:ads_admob`、`:admob_next_gen`

**变更内容**：
- `:ads_admob` 与 `:admob_next_gen` 不再依赖 `:frame`（已移除 `compileOnly project(":frame")`），现可独立集成；进程前后台与网络恢复由 `:iads` 内置的 `AdProcessObserver` 自管。
- 广告实现不再内部读取 `frame` 的 `PrivacyManager.isAgree()`。
- 移除了硬编码在源码中的两个测试设备 ID。

**老版本升级方式**：

```kotlin
// 老版本（v1.0.9）：隐式依赖 frame 的 PrivacyManager.isAgree()，且内置写死的测试设备 ID
IAds.preInit(
    application,
    IAds.Config(
        appId = "...",
        bannerId = "...",
    ),
)
IAds.ready()

// 新版本：按需显式传入隐私状态回调与调试期测试设备 ID
IAds.preInit(
    application,
    IAds.Config(
        appId = "...",
        bannerId = "...",
        // 若宿主沿用 frame 的 PrivacyManager，可显式透传；若仅在同意后才调用 ready()，可省略（默认 true）
        isPrivacyAgreed = { PrivacyManager.isAgree() },
        // 仅在 Debug/QA 构建下传入测试设备 ID
        testDeviceIds = if (BuildConfig.DEBUG) listOf("YOUR_TEST_DEVICE_ID") else emptyList(),
    ),
)
// 用户同意后再调用
IAds.ready()
```

---

### 3. 高德地图与高德定位隐私同意改为宿主显式上报（破坏性行为变更）

**影响模块**：`:imap`、`:amapmap`、`:ilocation`、`:amaplocation`

**变更内容**：
- `AmapMapAdapter.initialize()` 和 `AmapLocationAdapter.createProvider()/createDiagnostics()` 不再写死 `updatePrivacyShow(..., true, true)` 与 `updatePrivacyAgree(..., true)`。
- 未先上报同意状态时：
  - 调用 `MapRuntime.initialize(context)` 会抛出 `IllegalStateException`；
  - 调用 `AmapLocationProvider.start(listener)`（原 `AmapTrajectoryLocationProvider`）会回调 `listener.onError(LocationErrorCode.PRIVACY_NOT_AGREED, ...)` 并返回 `false`。
- `AmapLocationProvider` 新增 `coordType` 判断，仅在非 WGS-84 时做 GCJ-02 → WGS-84 转换。

**老版本升级方式**：

```kotlin
// 老版本（v1.0.9）
MapModule.select("amap")
MapRuntime.initialize(this)

LocationModule.select("amap-location")
val provider = LocationModule.createProvider(this)

// 新版本：在向用户展示隐私政策并获得明确同意后，显式上报再初始化/定位
MapModule.select("amap")
MapRuntime.updatePrivacyConsent(this, privacyShown = true, privacyAgreed = true)
MapRuntime.initialize(this)

LocationModule.select("amap-location")
LocationModule.updatePrivacyConsent(this, privacyShown = true, privacyAgreed = true)
val provider = LocationModule.createProvider(this)
```

> 使用 `LocationModule.createAllDiagnostics(...)` 做多源诊断对比且包含高德时，如需启用高德诊断，可通过 `LocationModule.updatePrivacyConsent(context, "amap-location", true, true)` 单独授权。

---

### 4. `:gpay` 解除 `:frame` 依赖并支持无 Startup 初始化（兼容升级）

**影响模块**：`:gpay`

**变更内容**：
- 移除 `compileOnly project(":frame")`，显式引入 `kotlinx-coroutines-android`，自管前后台与网络重连监听，支持脱离 `:frame` 独立使用。
- `AndroidManifest.xml` 中 `InitializationProvider` 补齐 `tools:node="merge"`。
- `ownProductIdsLiveData` 改为发布不可变快照 `Set<String>`，避免多线程遍历并发修改异常。
- 若宿主禁用了 `androidx.startup`，现可调用新增重载 `GPay.init(context, configuration)`；默认开启 Startup 的旧宿主无需改动代码。

---

### 5. `:gpgsranking` 提高 `minSdk` 至 24 & 补齐 R8 规则（构建配置变更）

**影响模块**：`:iranking`、`:gpgsranking`

**变更内容**：
- `:gpgsranking` 的 `minSdk` 从 `23` 修正为 `24`（与 `play-services-games-v2:22.0.0` 实际要求一致）。
- `:iranking` 和 `:gpgsranking` 的 `consumer-rules.pro` 补齐 `LeaderboardAdapter` SPI keep 规则，开启 R8 后无需宿主手写 keep。

**老版本升级方式**：
- 依赖 `:gpgsranking` 的宿主需确保模块 `minSdk >= 24`。

---

### 6. 公开 `LiveData` 状态收口为只读 & `doOnInitCompleted` 时机修正（破坏性变更 / 行为变更）

**影响模块**：`:iads`、`:ads_admob`、`:admob_next_gen`、`:ipay`、`:gpay`

**变更内容**：
- 以下公开状态属性由 `MutableLiveData` 收口为只读 `LiveData`（禁止外部直接 `.value = ...` 或 `.postValue(...)`）：
  - `AdsProvider.rewardAdState`、`IAds.rewardAdState`
  - `NextGenAdManager.initializationState`
  - `IPay.ownProductIdsLiveData`
- `GPay.ownProductIds` 收口为私有，宿主通过 `IPay.ownProductIdsLiveData` 或 `IPay.isOwn(product)` 读取已购状态。
- `Ads` 与 `NextGenAdManager` 的 `doOnInitCompleted(...)` 改为在 `MobileAds.initialize(...)` **真正回调完成后**才触发（此前在 `ready()` 启动时即提前触发）。

**老版本升级方式**：

```kotlin
// 老版本（v1.0.9）
val state: MutableLiveData<Boolean> = IAds.rewardAdState
val owned: MutableSet<String> = GPay.ownProductIds

// 新版本
val state: LiveData<Boolean> = IAds.rewardAdState
val owned: Set<String> = IPayManager.ownProductIdsLiveData.value.orEmpty()
```

---

### 7. `:ipay` 引入强类型 `IPay.PayToken`、补齐 `IProductDetail.offers` & `:gpay` 收口 Billing 类型（破坏性变更）

**影响模块**：`:ipay`、`:gpay`

**变更内容**：
- 新增不透明标记接口 `IPay.PayToken`，替代原弱类型 `Any`：
  - `IPay.startPay(..., token: PayToken)`、`ProductDetail.token`、`PayOffer.token`、`PricePhase.token` 均改为 `IPay.PayToken`。
  - 新增带生命周期与回调的 `IPay.startPay(activity, product, offer, lifecycle, callback)` 重载。
- `IPay.IProductDetail` 提升公共属性 `val content: String` 与 `val offers: List<PayOffer>`，调用方无需强转即可直接访问 `detail.offers`。
- `IPayManager` 移除 `pay!!` 裸 NPE：未注册时访问 `ownProductIdsLiveData` 返回空只读 `LiveData`，调用其他方法抛出带指引的 `IllegalStateException`；新增 `IPayManager.isRegistered` 与 `reset()`。
- `:gpay` 收口内部实现细节，不再对外泄露 `com.android.billingclient.api.*` 类型：
  - `SubsPayToken`、`OneTimePayToken`、`GPay.queryProductDetail(...)` 改为 `internal`；
  - `GPayException` 由 `val billingResult: BillingResult` 改为中立字段 `val responseCode: Int` 与 `val debugMessage: String`。

**老版本升级方式**：

```kotlin
// 老版本（v1.0.9）
val detail = IPayManager.queryDetail(product).getOrThrow() ?: return
val token: Any = when (detail) {
    is IPay.ProductDetail -> detail.token
    is IPay.SubProductDetail -> detail.pricePhases.first().token
}
IPayManager.startPay(activity, product, token, lifecycle, callback)

// 错误处理（老版本直接访问 Google BillingResult）
if (error is GPayException) {
    val code = error.billingResult.responseCode
}

// 新版本：统一通过 detail.offers 与 PayOffer 发起支付
val detail = IPayManager.queryDetail(product).getOrThrow() ?: return
val offer = detail.offers.firstOrNull() ?: return
IPayManager.startPay(activity, product, offer, lifecycle, callback)

// 错误处理（新版本使用中立字段）
if (error is GPayException) {
    val code = error.responseCode
}
```

---

### 8. 统一 SPI + 显式注册入口 & 新增 `RankingModule`（新增能力 / 行为变更）

**影响模块**：`:iranking`、`:imap`、`:ilocation`

**变更内容**：
- `:iranking` 新增 `RankingModule`，提供与 `MapModule`、`LocationModule` 一致的 `ServiceLoader` SPI 发现与 `select(adapterId)` / `register(adapter, select = true)` / `reset()` 入口（仍兼容直接 `GooglePlayGamesLeaderboardAdapter()` 构造）。
- `MapModule` 与 `LocationModule` 新增 `register(adapter, select = false)`、`selectedAdapterIdOrNull` 和 `reset()`，方便单测与自定义适配器注册。

**新版本推荐写法**：

```kotlin
// 排行榜统一入口（与 MapModule / LocationModule 风格一致）
RankingModule.select("google-play-games")
RankingModule.submitScore(activity, "leaderboard_id", 12_500L)
```

---

### 9. 定位日志默认关闭 & 地图/定位策略可配置化（行为变更）

**影响模块**：`:ilocation`、`:amapmap`、`:mapboxmap`

**变更内容**：
- `LocationTraceLog.isEnabled` 默认改为 **`false`**（不再在生产环境静默向 Logcat 和磁盘写入明文经纬度），诊断场景请通过 `LocationModule.configure(enableTraceLog = true)` 显式开启；`LastLocationStore` 可通过 `enableLastLocationCache = false` 关闭并支持 `clear(context)`。
- `LocationAdapter` 新增可选扩展方法 `suspend fun reverseGeocode(...)`，`LocationReverseGeocoder.reverse(...)` 优先委派给当前选中的 Adapter，再回退到系统 `Geocoder`。
- `MapboxConfig.disableTelemetry`（默认 `true`）开放给宿主配置，不再只能硬编码关闭 Mapbox 遥测。
- `AmapMapCanvas` 修复了手势旋转后 `controller.bearing` 不更新、每次重组全量重建 Polyline/Marker 以及忽略 `marker.size` 的问题；`AmapMapAdapter.MapCanvas` 改为校验 controller 类型后抛出明确异常。

**老版本升级方式（仅当宿主依赖定位诊断日志文件时）**：

```kotlin
// 新版本：仅在调试或诊断页开启定位落盘日志
LocationModule.configure(
    enableTraceLog = BuildConfig.DEBUG,
    enableLastLocationCache = true,
)
```

---

### 10. 依赖传递边界修正（构建配置变更）

**影响模块**：`:imap`、`:ipay`、`:gpay`、`:admob_next_gen`、`:amapmap`、`:mapboxmap`、`:amaplocation`、`:googlelocation`、`:gpgsranking`

**变更内容**：
- `:admob_next_gen` 将 `ads-mobile-sdk` 由 `api` 改为 `implementation`，不再向宿主泄露 GMA Next-Gen 内部类；若宿主直接引用了 `com.google.android.libraries.ads.mobile.sdk.*`，请迁移到 `:iads` 接口或自行声明依赖。
- `:ads_admob` 移除未使用的 `androidx.startup:startup-runtime` 依赖，并将 `Ads.showBannerAdIn(container, adUnitId, adRequest: AdRequest)` 标记 `@Deprecated`，请迁移至 `IAds.showBannerAdIn(container, adUnitId, IAds.RequestOptions(...))`。
- `:ipay` 移除未使用的 `material` 及 `api(androidx.startup)`（`startup-runtime` 收归 `:gpay` 内部声明），并将公开 ABI 所需的 `appcompat` / `lifecycle` 显式标为 `api`；`:imap` 将公开 ABI 所需的 Compose UI / Graphics 显式标为 `api`。
- 6 个实现模块（`:gpay`、`:amapmap`、`:mapboxmap`、`:amaplocation`、`:googlelocation`、`:gpgsranking`）统一改为通过 `api` 传递各自对应的契约模块。
- 5 个契约模块（`:iads`、`:ipay`、`:imap`、`:ilocation`、`:iranking`）已全部开启 Kotlin `explicitApi()`。

---

### 11. 定位与地图契约去业务化重构（破坏性变更 / 行为变更）

**影响模块**：`:ilocation`、`:amaplocation`、`:googlelocation`、`:imap`、`:mapboxmap`、`:iads`

**变更内容**：
- **`:ilocation` 去轨迹化重构**：
  - `TrajectoryLocationProvider` 重命名为 `LocationProvider`，`TrajectoryLocationSample` 重命名为 `LocationSample`；
  - 移除业务专属字段 `motionProcessed`，新增标准字段 `bearingDegrees: Double? = null`；
  - 新增 `LocationRequestOptions(priority, intervalMillis, minUpdateIntervalMillis, enableBearingUpdates = false)` 与 `LocationPriority`（`HIGH_ACCURACY` / `BALANCED_POWER` / `LOW_POWER`），`LocationProvider.start(listener, options)` 按需控制频率、精度与罗盘传感器（`LocationModule.currentLocation` 不再误启旋转传感器）；
  - `LocationProvider.Listener.onError` 新增结构化错误码 `LocationErrorCode`（`PERMISSION_DENIED`、`PRIVACY_NOT_AGREED`、`LOCATION_DISABLED`、`PROVIDER_UNAVAILABLE`、`SDK_ERROR`）；
  - `AmapTrajectoryLocationProvider` 重命名为 `AmapLocationProvider`，`HybridTrajectoryLocationProvider` 重命名为 `GoogleHybridLocationProvider`，且两者的 `id` 统一与对应 `Adapter.id` 对齐；
  - `LocationDiagnosticSnapshot` 默认占位字段去中文硬编码（改为 `"--"`）。
- **`:imap` & `:mapboxmap` 路线渲染与参数对齐**：
  - `AppMap` 的 `mapName` 改为可选参数（默认 `""`），`MapRoutePoint.recordedAtMillis` 改为可选（默认 `0L`）；
  - 新增 `MapRouteStyle`（`SOLID` / `SPEED_GRADIENT`），`MapRoute.style` 默认 `SOLID`：Mapbox 与高德默认均严格按 `route.color` 绘制全部点位（不再默认按 >30 m/s 丢点并忽略 `route.color`）；运动轨迹测速渐变场景显式传 `style = MapRouteStyle.SPEED_GRADIENT`。
- **`:iads` 消除重载歧义**：移除 `IAds.doOnInitCompleted(listener: () -> Unit)` 冗余重载，统一保留 `IAds.doOnInitCompleted(listener: (IAds) -> Unit)`，使 Kotlin 尾随 Lambda `IAds.doOnInitCompleted { ... }` 可直接编译。
- **`:ipay` 新增集合重载**：新增默认方法 `IPay.queryDetails(products: List<IProduct>)`（兼容保留原有 `Array<IProduct>`）。

**老版本升级方式**：

```kotlin
// 老版本（v1.0.9）定位
val provider: TrajectoryLocationProvider = LocationModule.createProvider(context)
provider.start(object : TrajectoryLocationProvider.Listener {
    override fun onLocation(sample: TrajectoryLocationSample) { ... }
    override fun onError(message: String, cause: Throwable?) { ... }
})

// 新版本定位：标准命名 + 可配置请求选项 + 结构化错误码
val provider: LocationProvider = LocationModule.createProvider(context)
provider.start(
    listener = object : LocationProvider.Listener {
        override fun onLocation(sample: LocationSample) { ... }
        override fun onBearing(degrees: Double) { ... }
        override fun onError(code: LocationErrorCode, message: String, cause: Throwable?) {
            when (code) {
                LocationErrorCode.PERMISSION_DENIED -> { /* 引导授权 */ }
                LocationErrorCode.PRIVACY_NOT_AGREED -> { /* 展示隐私弹窗 */ }
                LocationErrorCode.LOCATION_DISABLED -> { /* 引导开启系统定位 */ }
                else -> { /* 通用错误提示 */ }
            }
        }
    },
    options = LocationRequestOptions(
        priority = LocationPriority.HIGH_ACCURACY,
        intervalMillis = 1_000L,
        enableBearingUpdates = true, // 需要电子罗盘/航向回调时显式开启
    ),
)

// 新版本地图：运动轨迹速度渐变需显式指定 MapRouteStyle.SPEED_GRADIENT
val route = MapRoute(
    points = points,
    color = Color.Blue,
    id = "workout-route",
    style = MapRouteStyle.SPEED_GRADIENT,
)
```

---

### 12. 新增 `:trajectory` 纯 Kotlin/JVM 轨迹引擎、`:googlemap` SPI 模块，并升级 `:imap` / `:ilocation`（破坏性变更 / 新增模块）

**影响模块**：`:trajectory`（新增）、`:googlemap`（新增）、`:imap`、`:mapboxmap`、`:amapmap`、`:ilocation`、`:googlelocation`、`:amaplocation`

**变更内容**：
- **新增纯 JVM 模块 `:trajectory`（`com.robining.games.trajectory.*`）**：
  - 零 Android/地图依赖，开启 `explicitApi()`，提供：
    - 在线轨迹管线：`TrajectoryProcessor`（三态运动状态机 `STATIONARY`/`UNCERTAIN`/`MOVING`、4 状态局部 ENU CV-KF、NIS 异常检验、3 点重定位确认队列、启动/静止锚点）与 `TrajectoryPolicy`；
    - 离线后处理：`TrajectoryPostProcessor.smoothAndSimplify(...)`（RTS 双向卡尔曼平滑 + 米制 Douglas-Peucker）、`recalculateMetrics(...)`、`canJoinRecordingRecovery(...)`；
    - 实时速度融合：`LiveSpeedProcessor`、`ImuSpeedFusion`（GNSS + IMU 加速度积分 + 步频自适应步长 + 零速更新锁零）；
    - 几何与配色：`GeoMath`（Haversine 距离/航向、WGS-84 ↔ GCJ-02）、`RouteGeometry`（分段、断档 gap、孤立尖刺剔除、DP + 单调 Fritsch-Carlson Catmull-Rom 平滑、跨日界线 `cameraForPoints`、方向箭头切线与缩放自适应采样、回放时间轴与 `RouteLineMeasure`）、`RouteColorScale`（速度/海拔渐变色相公式、自适应分段合并、回放置灰 `grayPlayedPrefix`）。
- **`:ilocation` & `:googlelocation` 增强（向后兼容）**：
  - `LocationSample` 新增默认字段 `courseAccuracyDegrees`、`isPreciseSource`、`providerName` 及 `toTrajectorySample()` 转换方法；
  - 新增 `LocationFixPolicy`、`FixSupplementPolicy`、`AndroidLocationMapper` 和 `ImuMotionSource` / `StepCounterBatches`；
  - `GoogleHybridLocationProvider` 在 `HIGH_ACCURACY` 下升级为「原生 GPS 主源 + GMS Fused 5s 补字段 / GPS 静默 10s 升主源」，显式避开国产 ROM 篡改的 `LocationManager.FUSED_PROVIDER`。
- **`:imap` 全面升级 & 新增 `:googlemap` SPI 模块（`id = "google"`）**：
  - **多引擎运行时切换**：`MapModule.adapter(adapterId)`、`MapRuntime.initialize(context, adapterId)`、`rememberAppMapController(initialCamera, adapterId)`、`AppMap(adapterId = ...)`、`MapSnapshotRenderer.renderRoute(..., adapterId = ...)` 均支持按 `adapterId` 指定引擎，同时兼容原有 `MapModule.select(...)`。
  - **坐标口径归属地图类型**：`MapAdapter.defaultCoordinateSystem` 声明该引擎固有坐标系（`:mapboxmap` 内置样式为 `WGS84`、`:googlemap` 与 `:amapmap` 为 `GCJ02`）；外部样式通过 `MapStyleSpec.CustomUri(styleUri, coordinateSystem, darkScrimAlpha, importProperties)` 声明自身坐标系，`:imap` 对外全程保持 WGS-84。
  - **`AppMapController` 能力扩展**：新增 `camera`、`moveTo(camera, animate = false)`、`fitBounds(points, insets, animate)`、`project`/`unproject`、`observeCamera`、绕过 Compose 重组的 `moveMarker(id, coordinate, rotationDegrees)` 快通道、`captureSnapshot` 以及 3D 俯仰透视航向角转换 `screenRotationForBearing(coordinate, trueNorthBearingDegrees)`。
  - **覆盖物与路线模型升级（破坏性变更）**：
    - `MapMarker` 新增必填 `id: String` 与强类型 `icon: MapMarkerIcon`（`Resource(resId)` / `BitmapImage(bitmap)`），支持 `anchorX/Y`、`mapBearingDegrees`、`flat`、`zIndex`、`draggable`（提供 `MapMarker.fromResource(...)` 便捷工厂）；
    - `MapRoute` 由单段 `points` 升级为多段 `segments: List<List<MapRoutePoint>>`（提供 `MapRoute.singleSegment(...)` 便捷工厂），新增 `MapRouteStyle.ALTITUDE_GRADIENT`、`widthDp`、`outlineColor`/`outlineWidthDp`、`smooth`、`gaps`（断档虚线）、`showDirectionArrows`、`playbackProgress`（回放置灰不重建几何），并可通过 `PreparedMapRoute.playbackCursor(pointPosition)` 计算紧贴平滑曲线的回放游标与进度；
    - 新增 `MapPolygon`（含 `holes` 带洞多边形），`AppMap` 新增 `routes: List<MapRoute>`、`polygons`、`interactive`、`trafficEnabled`、`onMapLongClick`、`onMarkerClick`、`onMarkerDragEnd`（同时保留接受单 `route` 和 `appearance` 的便捷重载）。
  - **新增 `:googlemap` 模块**：独立 SPI 模块（`id = "google"`），接入官方 Google Maps SDK（需在宿主声明 `com.google.android.geo.API_KEY`，详见 `MAP_KEYS.md`）；`:mapboxmap` 与 `:amapmap` 同步对齐上述全部新能力。

**老版本升级方式**：

```kotlin
// 老版本（MapMarker / MapRoute）
val marker = MapMarker(
    coordinate = MapCoordinate(31.23, 121.47),
    iconResourceId = R.drawable.ic_pin,
    size = 0.55,
    rotationDegrees = 45.0,
)
val route = MapRoute(
    points = points,
    color = Color.Blue,
    id = "workout-route",
    style = MapRouteStyle.SPEED_GRADIENT,
)

// 新版本（按 id 增量更新 + 多段/单段工厂 + 多引擎支持）
val marker = MapMarker.fromResource(
    id = "start-pin",
    coordinate = MapCoordinate(31.23, 121.47),
    iconResourceId = R.drawable.ic_pin,
    size = 0.55,
    rotationDegrees = 45.0,
)
val route = MapRoute.singleSegment(
    id = "workout-route",
    points = points,
    color = Color.Blue,
    style = MapRouteStyle.SPEED_GRADIENT,
    showDirectionArrows = true,
)

// 如需同时集成 Mapbox + Google Maps 并在运行时切换：
val controller = rememberAppMapController(adapterId = activeEngineId)
AppMap(
    adapterId = activeEngineId,
    controller = controller,
    style = MapStyleSpec.Standard(MapAppearance.DARK),
    routes = listOf(route),
    markers = listOf(marker),
    polygons = polygons,
    trafficEnabled = showTraffic,
)
```

---

### 升级自查清单

- [ ] 妙智项目已将 `:frame` 依赖替换为 `:miaozhi`，并迁移直接引用 `Game` / `GameCenter.URL_*` / `GameContext.PACKAGE_NAME_*` 的代码。
- [ ] 使用高德地图或高德定位的宿主，已在用户同意隐私后调用 `MapRuntime.updatePrivacyConsent` / `LocationModule.updatePrivacyConsent`。
- [ ] 使用定位模块的宿主已将 `TrajectoryLocationProvider` / `TrajectoryLocationSample` 迁移为 `LocationProvider` / `LocationSample`，补齐 `onError(code, message, cause)`，并在需要指南针/航向回调时传 `LocationRequestOptions(enableBearingUpdates = true)`。
- [ ] 使用地图模块的宿主已将 `MapMarker` 迁移为带 `id` 与 `MapMarkerIcon`（或 `MapMarker.fromResource(...)`），将 `MapRoute(points = ...)` 迁移为 `MapRoute(segments = ...)` 或 `MapRoute.singleSegment(...)`。
- [ ] 引入 `:googlemap` 的宿主已确保 `minSdk >= 24` 并在 `AndroidManifest.xml` 中配置 `com.google.android.geo.API_KEY`（详见 `MAP_KEYS.md`）。
- [ ] 广告接入方已按需配置 `IAds.Config.isPrivacyAgreed`，且 Debug 包需要测试广告时已通过 `testDeviceIds` 传入；检查是否依赖了 `doOnInitCompleted` 的旧提前触发时机。
- [ ] 检查宿主代码中对 `IAds.rewardAdState`、`NextGenAdManager.initializationState`、`IPay.ownProductIdsLiveData` 的类型声明已改为只读 `LiveData`，且不再直接访问 `GPay.ownProductIds`、`GPay.queryProductDetail` 或 `GPayException.billingResult`。
- [ ] 若宿主直接传递自定义 `Any` 作为支付 token，已改为使用 `detail.offers` / `IPay.PayToken`。
- [ ] 若宿主依赖定位轨迹诊断日志文件，已在调试或诊断入口调用 `LocationModule.configure(enableTraceLog = true)`。
- [ ] 若宿主直接引用了 GMA Next-Gen SDK 类（而非仅用 `IAds`），已迁移至 `IAds` 或在宿主显式添加 `ads-mobile-sdk` 依赖。
- [ ] 依赖 `:gpgsranking` 的宿主 `minSdk >= 24`。
- [ ] 如宿主业务依赖存储或 `ACCESS_WIFI_STATE` 权限，已确认在宿主自身 `AndroidManifest.xml` 中声明。
