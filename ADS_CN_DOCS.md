# 中国区主流广告 SDK 官方文档索引与 `:iads` 接入规划

> 实测核验日期：**2026-12-25**（以下官方链接均已实测核对可访问性与最新版本信息）。

## 1. 主流广告平台与聚合 SDK 总览

| 平台 / 聚合 | 定位 | 官方核心文档（实测可打开） | 最新版本 / 依赖方式 | 关键变更与接入注意点 |
| :--- | :--- | :--- | :--- | :--- |
| **穿山甲融合 SDK（GroMore）** | 国内头部预算 + 官方免费聚合（推荐首选） | [SDK 集成与工程配置](https://www.csjplatform.com/supportcenter/28659)<br>[SDK 发版记录](https://www.csjplatform.com/supportcenter/28649) | `open_ad_sdk_v7.9.2.3`（2026-12-08）<br>后台「可视化接入工具」生成 Maven / AAR | 68xx 起仅支持 `minSdk >= 24`；74xx 起仅支持 `arm64-v8a` 单架构；73xx 起无需配 `TTMultiProvider`；支持 `TTAdSdk.init` + `start` 两段式合规初始化 |
| **优量汇（腾讯营销联盟 / GDT）** | 国内头部品牌与微信生态预算 | [SDK 工程配置与初始化](https://e.qq.com/dev/help_detail.html?cid=3430&pid=10040) | Maven Central：`com.qq.e.union:union:+`（GroMore 7.9.2.3 适配 `4.701.1571`） | 4.560.1430+ 提供 `initWithoutStart` + `start` 两段式初始化；4.650.1520+ 已移除粗略位置采集；需配置 `GDTFileProvider` |
| **快手联盟（KS / 磁力引擎）** | 激励视频与下沉流量主力补充源 | [快手联盟 SDK 使用规范](https://m-u.kuaishou.com/home/detail/1220) | 通常通过后台下载 `ks_adsdk_xxx.aar` 或聚合侧 Maven 引入（GroMore 7.9.2.3 适配 `kssdk-ad-5.7.20.1`） | 3.3.61+ 采用 `KsAdSDK.init` + `KsAdSDK.start()` 两段式初始化；资源混淆需保留 `ksad_*` |
| **Taku（原 TopOn 国内版）** | 主流中立第三方聚合（国内专用） | [Taku 帮助中心](https://help.takuad.com/)<br>[Android 集成文档](https://help.takuad.com/docs/lDOJB6) | 后台按勾选广告源生成中国内地版 Gradle 依赖（2026-06-17 更新） | 原 `docs.toponad.com` 已拆分迁移：**国内用 `help.takuad.com`**，海外用 `help.toponad.net`；双区 API 一致 |
| **TradPlus** | 中立第三方聚合（海内外通吃） | [Android 基础集成说明](https://docs.tradplusad.com/docs/tradplussdk_android_doc_v6/tradplussdk_android_doc_v6/download_info/)<br>[SDK 下载入口](https://docs.tradplusad.com/docs/tradplussdk_android_doc_v6/download/) | Maven Central：`com.tradplusad:tradplus:<version>`（后台打包平台生成） | 官方强调国内广告源不可带入 Google Play 包；穿山甲国内版与海外 Pangle 不可同包混引 |
| **华为鲸鸿动能（Petal Ads）** | 华为终端与鸿蒙生态核心广告源 | [流量变现入口](https://developer.huawei.com/consumer/cn/monetize/)<br>[HarmonyOS Ads Kit 简介](https://developer.huawei.com/consumer/cn/doc/harmonyos-guides/ads-introduction) | 华为 Maven 仓（`https://developer.huawei.com/repo/`）或鸿蒙系统 Kit | 华为联运游戏应用通常限制接入鲸鸿动能以外的广告 SDK；可同时服务 `hgame-common` |
| **百度百青藤（MobAds）** | 国内老牌兜底补充源 | 通常作为 GroMore / Taku 聚合子节点引入 | GroMore 7.9.2.3 适配 `Baidu_MobAds_SDK_v9.4603` | 单独维护收益不如聚合并发，建议通过 GroMore / Taku 挂载 |

---

## 2. 穿山甲融合 SDK（GroMore 7.9.2.3）官方适配 ADN 版本矩阵

若在国内采用 **GroMore** 一次接入多家预算，官方 2026-12-09 文档给出的配套版本如下（ADN 与 adapter 必须严格匹配）：

| ADN | SDK 版本 | GroMore Adapter 版本 |
| :--- | :--- | :--- |
| 穿山甲（CSJ） | `open_ad_sdk_v7.9.2.3` | 内置 |
| 优量汇（GDT） | `com.qq.e.union:union:4.701.1571` | `gdt:4.701.1571.1` |
| 快手（KS） | `kssdk-ad-5.7.20.1` | `ks:5.7.20.1.1` |
| 百度（Baidu） | `Baidu_MobAds_SDK_v9.4603` | `baidu:9.4603.1` |
| Sigmob | `windAd-4.25.82` + `sigmob_common:2.1.0` | `sigmob:4.25.82.1` |

> 注：GroMore 已下线 AdMob、Unity、Mintegral、游可赢 adapter，当前完全聚焦国内主流预算。

---

## 3. 对接 `agame-common` 的 `:iads` 契约设计方案

`agame-common` 的 `:iads`（`AdsProvider` + `IAds` + `IAds.Config`）天然采用两段式初始化，**无需修改 `:iads` 契约**即可对接国内聚合 SDK：

### 3.1 推荐模块拆分

按与 `:admob_next_gen` / `:ads_admob` 相同的隔离模式新增独立实现模块（例如 **`:ads_gromore`** 或 **`:ads_taku`**）：
- 宿主按地区 `productFlavor` 隔离依赖：
  - 海外包：`globalImplementation(

---

## 4. `agame-common` 与 `hgame-common` 当前落地状态

- **`:ads_gromore`（已落地，Android `agame-common`）**：接入 `com.pangle.cn:mediation-sdk:7.9.2.3` + `okhttp:4.12.0`，`minSdk = 24`，入口类 `com.robining.games.ads.gromore.GroMoreAdManager`，实现 `AdsProvider` 全 5 种广告位（Banner / Native Express / Interstitial FullScreen / Reward / Splash Open）。
- **`:ads_ylh`（已落地，Android `agame-common`）**：接入 `com.qq.e.union:union:4.701.1571`，`minSdk = 23`，入口类 `com.robining.games.ads.ylh.YlhAdManager`，内置 `GDTFileProvider` + `ylh_gdt_file_path.xml`，实现 `AdsProvider` 全 5 种广告位。
- **`:ads_ks`（暂缓）**：快手联盟核心包 `kssdk-ad-5.7.20.1.aar` 目前无公开官方 Maven 坐标（仅控制台下载本地 AAR，字节 Pangle Maven 仅托管了 `com.pangle.cn:mediation-ks-adapter:5.7.20.1.1`），待后续具备可公开构建的 Maven 源或宿主自行提供本地 AAR 时再按同模式接入。
- **华为鲸鸿动能（已落地，HarmonyOS `hgame-common`）**：已在 `hgame-common` 的 `iads/`（`@miaozhi/iads`，基于 `@kit.AdsKit`）完成抽取，提供 `AdsManager` / `SharedAdsManager`、`SportAdsBannerView` / `SplashOverlay` 及 `frame` 中的 `OaidHelper`。

---

## 5. 与 `:iads` / `:adsui` 的兼容性与行为差异

`:ads_gromore` 与 `:ads_ylh` 完整实现了 `AdsProvider` 的全部方法与 `rewardAdState`，业务侧与 `:adsui`（`BannerAdPageHost` / `InlineBanner` / `bannerHeightDp`）**无需改代码**，仅需切换 `IAds.setProvider(...)` 与广告位配置。但受国内 SDK 固有机制影响，接入时需注意以下 4 点行为差异：

| 关注点 | `:admob_next_gen`（海外） | `:ads_gromore`（穿山甲融合） | `:ads_ylh`（优量汇 / GDT） | 宿主接入注意事项 |
| :--- | :--- | :--- | :--- | :--- |
| **`IAds.RequestOptions` 与 `testDeviceIds`** | 透传至 `BannerAdRequest` / `RequestConfiguration` | 静默忽略 | 静默忽略 | 联调测试需在穿山甲 / 优量汇后台配置测试设备与测试代码位；穿山甲可通过 `GroMoreAdManager.Config(debug = true)` 开启调试日志 |
| **原生广告（`showNativeAd`）** | 自渲染 `NativeAdView` | GroMore 统一 `loadFeedAd` / `TTFeedAd` 模板渲染（`Medium = 260dp` / `Small = 120dp`） | 模板 2.0 `NativeExpressAD`（`FULL_WIDTH × AUTO_HEIGHT`） | 穿山甲和优量汇后台**必须创建模板信息流广告位**，不要建自渲染广告位 |
| **开屏广告（`showOpenAd`）** | SDK 自带全屏载体 | 自动在当前前台 Activity 的 `android.R.id.content` 叠全屏 `FrameLayout`，关闭时移除 | 同左（`SplashAD.showFullScreenAd` 叠全屏 `FrameLayout`） | 确保 `isValidOpenAdActivity` 放行允许展示开屏的前台 Activity |
| **Banner 高度与预加载时机** | 自适应横幅高度 | 默认 `60dp`（可通过 `GroMoreAdManager.Config.bannerHeightDp` 调整）；`createAdNative(activity)` 需前台 `Activity` | 按官方 `6.4 : 1` 比例换算像素高度；Banner、原生模板与插屏强依赖 `Activity` 构造 | 若在 `Application.onCreate()` 时尚无前台 `Activity` 调用 `ready()`，两家实现均会在 `AdProcessObserver` 捕获前台恢复时自动补拉 |

> **高级配置入口**：如需控制穿山甲 `useMediation`、`customController`、`allowPersonalizedAds`，或优量汇 `allowPersonalizedAds`、`agreeReadDeviceId`、`agreeReadAndroidId`、`enableCollectAppInstallStatus`，可将 `IAds.preInit(...)` 替换为 `GroMoreAdManager.preInit(app, GroMoreAdManager.Config(...))` 或 `YlhAdManager.preInit(app, YlhAdManager.Config(...))`，后续所有展示调用仍统一走 `IAds.*`。
