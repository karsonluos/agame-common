# AGENTS.md — `agame-common` 仓库工程与协作规范

本文件定义了在本仓库开发、重构和维护模块时必须遵守的硬性规矩。

## 1. 文档维护与破坏性变更规范（强制）

1. **任何对外可见的破坏性变更或行为变更，必须同步更新根目录 [`MIGRATION.md`](./MIGRATION.md)**，禁止只改代码不写升级路径。需记录的场景包括但不限于：
   - 公开类、接口、方法签名、常量或资源的删除、重命名、移动或语义变化；
   - 模块拆分、合并或依赖关系调整（例如业务能力从 `:frame` 迁至 `:miaozhi`）；
   - 权限声明、Manifest 占位符 / 资源键、`minSdk` / `compileSdk`、初始化时机或混淆规则的变化；
   - 默认行为变更（例如隐私同意不再默认写死、测试设备 ID 不再内置）。
2. **`MIGRATION.md` 每条升级说明必须包含**：
   - 影响模块与变更性质（破坏性变更 / 行为变更 / 构建配置变更）；
   - **老版本写法（Before）→ 新版本升级写法（After）** 的可直接复制代码或 Gradle 片段；
   - 面向宿主的升级自查清单。
3. **使用说明文档 [`USAGE.md`](./USAGE.md) 同步维护（强制）**：
   - 后期维护中，凡是涉及 **新增/删除/重命名模块、版本号升级、Gradle 坐标或 `minSdk` / 依赖传递变更、SPI `adapterId` 变更、公开 API 或初始化/配置方式变更**，**必须同步更新 [`USAGE.md`](./USAGE.md)**，确保模块坐标表、环境要求、代码示例与最新代码库 100% 一致，禁止代码已变更但使用文档过时。
4. **专项文档与索引同步更新**：涉及对应能力域时，同步更新 `ADS_NEXT_GEN.md`、`MAP_KEYS.md`、`PAY_OFFERS.md`、`RANKING.md` 和 `README.md`。

## 2. 模块边界与 SDK 标准规范

1. **通用层与业务层严格隔离**：
   - `:frame`、所有 `:i*` 契约模块（`iads`、`ipay`、`imap`、`ilocation`、`iranking`）及各厂商实现模块**严禁硬编码妙智业务资产**（品牌 URL、自家游戏包名、游戏文案、Logo 图片、`<queries>`、个人测试设备 ID）。
   - 妙智自有业务的公共配置、推荐列表、资源和 `<queries>` 统一归口到 `:miaozhi` 模块。
2. **禁止隐式跨模块依赖**：
   - 厂商实现模块（`ads_admob`、`admob_next_gen`、`gpay`、`amapmap`、`mapboxmap`、`googlemap`、`amaplocation`、`googlelocation`、`gpgsranking`）与纯算法模块（`:trajectory`）**禁止依赖 `:frame`**（包括 `compileOnly project(":frame")`），必须保证可以脱离 `:frame` 独立集成与运行。
   - `:trajectory` 为纯 Kotlin/JVM 库，禁止引入任何 `android.*` 或地图厂商 SDK 依赖。
3. **隐私合规红线**：
   - 任何模块不得在内部静默写死用户隐私同意（例如高德 `updatePrivacyShow(..., true, true)` / `updatePrivacyAgree(..., true)`）。
   - 需要隐私前置确认的第三方 SDK，必须通过公开 API 由宿主在获得真实用户同意后显式上报。
4. **Manifest、混淆与版本卫生**：
   - 库模块禁止向宿主合并自身未使用的敏感权限（如外部存储权限、`AD_ID` 等）。
   - 库模块声明 `androidx.startup.InitializationProvider` 时必须添加 `tools:node="merge"`。
   - 使用 `ServiceLoader`（`META-INF/services/*`）的契约与实现模块，必须在 `consumer-rules.pro` 中保留对应接口及实现类的无参构造方法。
   - 库模块 `defaultConfig.minSdk` 不得低于其直接依赖第三方 SDK 的最低 API 要求。

## 3. 工程构建与改动后验证要求

1. **统一构建约定**：所有 Android Library 模块统一通过 `apply from: rootProject.file("gradle/android-library-common.gradle")`、纯 Kotlin/JVM 模块（如 `:trajectory`）通过 `apply from: rootProject.file("gradle/kotlin-jvm-common.gradle")` 复用公共编译、测试与 `maven-publish` 配置，禁止在子模块重复复制粘贴发布样板（仅当 `artifactId != project.name` 时声明 `ext.publishArtifactId`）。
2. **契约与算法模块强约束**：`:iads`、`:ipay`、`:imap`、`:ilocation`、`:iranking` 及 `:trajectory` 必须保持开启 Kotlin `explicitApi()`，并维护对应的 JVM 单元测试。
3. **改动后必须验证**：每次修改代码、资源、Manifest 或 Gradle 配置后，必须执行：
   - 受影响模块的 Release 编译与 Manifest 处理（`:compileReleaseSources`、`:processReleaseManifest`）；
   - 契约、算法与业务模块的单元测试（`:trajectory:test`、`:iads:testDebugUnitTest`、`:ipay:testDebugUnitTest`、`:imap:testDebugUnitTest`、`:ilocation:testDebugUnitTest`、`:iranking:testDebugUnitTest`、`:miaozhi:testDebugUnitTest`）；
   - 集成验收宿主检查（`:app:compileReleaseSources`、`:app:checkReleaseDuplicateClasses`、`:app:processReleaseMainManifest`、`:app:mergeReleaseJavaResource`）。
