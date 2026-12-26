# 各大手机厂商 IAP（应用内支付）官方文档索引

> 核验日期：**2026-12-25**（所有链接均已实测打开并核对页面最新版本 / 更新日志；针对 `agame-common` Android 端 `:ipay` 适配整理，另附鸿蒙原生参考）。

## 总览速查

| 厂商 / 商店 | 适用平台 | 最新主文档地址 | 实测状态 | 最新版本 / 文档更新时间 | 关键说明 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Google Play** | Android（海外，已实现 `:gpay`） | https://developer.android.com/google/play/billing | ✅ 可打开 | **Play Billing Library 9.2.1**（2026-12-08） | 支持一次性商品多优惠、自动续期订阅、预购、跨应用交叉销售 |
| **华为（Huawei）** | Android（HMS Core IAP） | https://developer.huawei.com/consumer/cn/doc/HMSCore-Guides/android-introduction-0000001265784086/ | ✅ 可打开 | `com.huawei.hms:iap:6.13.0.300` | 支持消耗/非消耗/订阅；`createPurchaseIntentWithPrice` 已废弃，需走 PMS 商品 |
| **荣耀（Honor）** | Android（MagicOS 应用市场） | https://developer.honor.com/cn/docs/11017/guides/introduction | ✅ 可打开 | SDK `7.0.6.300+`（FAQ 标注 `7.0.6.302`） | 支持消耗/非消耗/订阅（PMS），客户端数据验签为 `SHA256withRSA/PSS` |
| **小米（Xiaomi）** | Android（国内澎湃OS / MIUI） | https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2239 | ✅ 可打开 | **2026-01-20** 更新 | 独立 `com.xiaomi.ecosys.iap.Iap` SDK；仅国内版设备，当前支持消耗/非消耗型 |
| **OPPO** | Android（软件商店 / 游戏中心） | https://open.oppomobile.com/documentation/page/info?id=12184 | ✅ 可打开 | **v1.0.5**（2026-08-19） | 归口在合作游戏 SDK（`GameCenterSDK.doPay`），需 `.nearme.gamecenter` 包名及服务端回调 |
| **vivo** | Android（应用商店 / 游戏中心） | https://dev.vivo.com.cn/documentCenter/doc/450 | ⚠️ SPA 需浏览器 JS | 后台持续维护 | 国内联运/支付 SDK 需在文档中心「游戏/联运服务」或登录后获取；海外旧文档见下文 |
| **三星（Samsung）** | Android（Galaxy Store） | https://developer.samsung.com/iap/programming-guide.html | ✅ 可打开 | 2026-01-14 规则更新（版权 ©2026） | 2026-01-14 起不再区分注册非消耗型，统一按 `Item` + 消耗/确认区分，另支持订阅 |
| **亚马逊（Amazon）** | Android / Fire OS（海外补充） | https://developer.amazon.com/docs/in-app-purchasing/iap-implement-iap | ✅ 可打开 | **Appstore SDK 3.0.9**（文档更新 2026-11-16） | Billing Compatibility SDK 已于 **2026-09-15** 停服，新接入必须用 Appstore SDK 3.x |
| **魅族（Meizu）** | Android（Flyme 游戏中心） | https://open.flyme.cn/service?type=game | ✅ 可打开 | 入口正常（版权 ©2025） | 提供网游/单机联运 SDK 入口，具体支付接口手册需登录开发者后台下载 |

---

## 分厂商详细地址与接入要点

### 1. Google Play（`agame-common` 已实现 `:gpay`）

- **总览**：https://developer.android.com/google/play/billing （✅ 可打开）
- **集成指南**：https://developer.android.com/google/play/billing/integrate （✅ 可打开，示例已更新至 `9.2.1`）
- **版本发布说明**：https://developer.android.com/google/play/billing/release-notes （✅ 可打开，最新 `9.2.1` / `2026-12-08`）
- **要点**：
  - 8.0+ 引入一次性商品多购买选项与优惠（对应本仓库 `PAY_OFFERS.md` 中的 `IPay.PayOffer`）、自动重连 `enableAutoServiceReconnection()`，并移除 `querySkuDetailsAsync()` / `queryPurchaseHistory()`。
  - 9.2.1 新增 `Purchase.getProductsList()`、应用内订阅管理流及跨应用交叉销售 API。

### 2. 华为（Huawei）

- **Android HMS Core IAP 产品主页**：https://developer.huawei.com/consumer/cn/hms/huawei-iap/ （✅ 可打开）
- **Android HMS Core IAP 开发指南（业务简介）**：https://developer.huawei.com/consumer/cn/doc/HMSCore-Guides/android-introduction-0000001265784086/ （✅ 可打开）
- **Android IAP SDK 版本更新说明**：https://developer.huawei.com/consumer/cn/doc/HMSCore-Guides/version-change-history-0000001050065947/ （✅ 可打开，最新 `com.huawei.hms:iap:6.13.0.300`）
- **补充：HarmonyOS 原生 IAP Kit（对应 `hgame-common`）**：https://developer.huawei.com/consumer/cn/doc/harmonyos-guides/iap-kit-guide （✅ 可打开）
- **要点**：
  - Android 端需设备安装 HMS Core（APK）4.0.4.300+，支持华为手机及非华为 Android 手机（Android 4.4+）。
  - 非 PMS 接口 `createPurchaseIntentWithPrice` 已标记废弃，接入 `:ipay` 应统一使用 PMS 商品管理 + `createPurchaseIntent`。

### 3. 荣耀（Honor）

- **应用内支付服务（IAP）业务介绍与接入目录**：https://developer.honor.com/cn/docs/11017/guides/introduction （✅ 可打开）
- **支付 SDK 接入 FAQ**：https://developer.honor.com/cn/docs/game_center/guides/jieruzhinan/zhifufaq （✅ 可打开）
- **要点**：
  - 支持消耗型、非消耗型和自动续期订阅（PMS 托管，核心方法 `getProductInfo` / `createPurchaseIntent`）。
  - 验签注意：客户端数据使用 `SHA256withRSA/PSS`，服务端接口返回数据使用 `SHA256withRSA`。
  - 沙盒测试需同时在后台添加沙盒账号且下单设置 `setNeedSandboxTest(1)`。

### 4. 小米（Xiaomi / HyperOS）

- **应用内支付（IAP）技术接入说明**：https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2239 （✅ 可打开，更新于 `2026-01-20`）
- **要点**：
  - 最新独立支付组件类为 `com.xiaomi.ecosys.iap.Iap`，流程为：`RomUtils.isDeviceSupport()` → `MiBasicApi.getInstance().onUserAgreed(context)` → `queryEnvironmentStatus` → `queryProducts` → `createPurchase` → `finishPurchase`（及启动时 `queryPurchases` 补单）。
  - **隐私合规硬约束**：用户同意隐私协议前严禁调用任何 SDK 接口，必须由宿主在获同意后显式调用 `onUserAgreed`，与 `AGENTS.md` 隐私红线一致。
  - 仅支持国内版小米设备且要求游戏服务版本 > 8.8.12；文档目前覆盖消耗型与非消耗型商品，不含账号登录。

### 5. OPPO（软件商店 / 游戏中心）

- **合作游戏支付流程**：https://open.oppomobile.com/documentation/page/info?id=12184 （✅ 可打开，更新日志至 `v1.0.5` / `2026-08-19`）
- **合作游戏 SDK 集成**：https://open.oppomobile.com/documentation/page/info?id=12176 （✅ 可打开）
- **要点**：
  - 当前公开文档位于「合作游戏服务」体系下，核心接口为 `GameCenterSDK.getInstance().doPay(context, payInfo, callback)`，金额单位为分，强依赖 `callbackUrl` 服务端异步回调验签发货。
  - 合作游戏包名需以 `.nearme.gamecenter` 结尾，且内购游戏最小接入要求包含登录流程、支付流程与退出引导。

### 6. vivo（应用商店 / 游戏中心）

- **中国大陆开放平台文档中心**：https://dev.vivo.com.cn/documentCenter/doc/450 （⚠️ 前端 SPA 页面，需真实浏览器启用 JS；联运与支付 SDK 完整文档及下载位于站内「游戏服务 / 联运服务」栏目或开发者后台）
- **海外站联运支付 SDK 接入指南（旧版参考）**：https://developer.vivo.com/doc/detail?id=30 （✅ 可打开，但发布日期为 `2020-05-15`，仅作海外联运参考，国内项目勿直接沿用）
- **OriginOS 开放能力文档中心（非支付）**：https://developers.vivo.com/doc/ （✅ 可打开，偏系统能力/推送/AI，不含联运支付 SDK）

### 7. 三星（Samsung Galaxy Store）

- **Samsung IAP 首页**：https://developer.samsung.com/iap （✅ 可打开）
- **编程指南（Programming Guide）**：https://developer.samsung.com/iap/programming-guide.html （✅ 可打开）
- **服务端 API（Galaxy Store Developer API）**：https://developer.samsung.com/galaxy-store/galaxy-store-developer-api.html （✅ 可打开，含 IAP API Orders / Subscription）
- **要点**：
  - 支持 Android API 23+（自 SDK v6.1.1 起）。
  - **2026-01-14 重要变更**：后台已停止区分注册“非消耗型”商品，统一注册为 `Item`；复购型（原消耗型）调用 `consumePurchasedItems()`，不可复购型（原非消耗型）与订阅调用 `acknowledgePurchases()`。

### 8. 亚马逊（Amazon Appstore，海外补充渠道）

- **Appstore SDK 集成指南**：https://developer.amazon.com/docs/appstore-sdk/integrate-appstore-sdk （✅ 可打开，更新于 `2026-11-16`）
- **Appstore SDK IAP 实现指南**：https://developer.amazon.com/docs/in-app-purchasing/iap-implement-iap （✅ 可打开，更新于 `2026-05-20`）
- **IAP 版本更新说明**：https://developer.amazon.com/docs/in-app-purchasing/iap-whats-new （✅ 可打开，更新于 `2026-10-08`）
- **要点**：
  - Maven Central 坐标：`com.amazon.device:amazon-appstore-sdk:3.0.9`（或 `3.+`），需将后台下载的 `AppstoreAuthenticationKey.pem` 放入 `app/src/main/assets/`。
  - **避坑**：曾兼容 Google Play Billing API 的 `Appstore Billing Compatibility SDK` 已于 **2026-09-15** 正式停止技术支持与维护，请直接接入原生 `Appstore SDK 3.x`。

### 9. 魅族（Meizu / Flyme）

- **游戏联运服务入口**：https://open.flyme.cn/service?type=game （✅ 可打开）
- **要点**：公开页面仅提供网游/单机 SDK 概览与下载入口，具体支付接口与服务端验签文档需登录魅族开放平台开发者后台获取。

---

## 实测补充（2026-12-25 浏览器核验 & 仓库实现）

- **小米 Maven 集成文档**：https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2233 （2026-12-01 更新，`com.xiaomi.ecosys:iap:1.6.0`），已落地为 `:mipay` 模块。
- **荣耀独立 IAP 集成与客户端/服务端文档**：https://developer.honor.com/cn/docs/11017/guides/intergrate （`com.hihonor.mcs:iap-sdk:8.1.6.300`）、https://developer.honor.com/cn/docs/game_center/guides/jieruzhinan/kehuduan 、https://developer.honor.com/cn/docs/game_center/guides/jieruzhinan/shangpinfuwuduan ，已落地为 `:honorpay` 模块。
- **vivo 联运 SDK 接入指导**：https://dev.vivo.com.cn/documentCenter/doc/450 （2026-06-12 更新，`vivo:vivounionsdk:4.9.3.1`，Maven 仓 `https://repos.vivo.com.cn/maven/repository/external-lib/`），免登录可看全文。
- **魅族公开文档现状**：在 https://open.flyme.cn/service?type=game 点击“SDK 接入手册”、“下载 Flyme 网游 SDK”、“下载 Flyme 单机 SDK”均免登录跳转至 https://open.flyme.cn/docs?id=42 并显示“暂无相关文档”。

## agame-common 接入注意事项（`:gpay` / `:mipay` / `:honorpay`）

- **契约完全兼容**：`:mipay` 与 `:honorpay` 均实现 `:ipay` 统一接口并通过 `androidx.startup` 自动注册至 `IPayManager`，宿主使用 `IPayManager`、`PaywallSession`、`NonConsumableEntitlementManager` 和 `:paywallui` 时无需修改业务代码。
- **单包单渠道原则**：正式发包请按 `productFlavor` 隔离引入单一支付实现模块；若同包引入多个实现模块，必须在 `Application.onCreate()` 显式调用 `IPayManager.register(...)` 指定生效实现。
- **小米（`:mipay`）**：
  - 仅支持消耗型与非消耗型（`SUBSCRIPTION` 查询安全返回 `null`）；
  - 必须在用户真实同意隐私协议后显式调用 `MiPay.onUserAgreed(context)`（否则返回 `-10005`）；
  - 宿主需提供带 `mi_` 前缀的 `MI_IAP_APP_ID` / `MI_IAP_APP_KEY` Manifest 占位符；
  - 查价与恢复需在有前台 `Activity` 后调用（模块已自动跟踪当前 `Activity`，也可通过 `MiPay.bindActivity(activity)` 显式绑定）。
- **荣耀（`:honorpay`）**：
  - 适用于独立应用内支付 IAP SDK（荣耀游戏中心联运游戏请按官方要求接入 `GCJointSdk.launchPayFlow`）；
  - 完整支持消耗型、非消耗型与订阅型（恢复订阅时核验 `subscription.subscriptionState == 1`）；
  - 需通过 `HonorPay.configure(appId, cpId, needSandboxTest)` 或宿主 Manifest `com.hihonor.iap.sdk.appid` / `com.hihonor.iap.sdk.cpid` 提供凭证；
  - 荣耀官方 Maven 仓 `https://developer.honor.com/repo` 建议放在仓库列表末尾。
