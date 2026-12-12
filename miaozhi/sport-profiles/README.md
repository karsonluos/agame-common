# 运动产品配置

适用版本为 agame-common v2.24.0、hgame-common v1.22.0。三份产品 JSON 在此维护，宿主提交生成的静态 Kotlin / ArkTS 文件。两端独立编译，用户启动应用时无需读取 JSON 或访问网络。通用库不内置品牌预设。

MyTracks 和 Speedometer Android 使用 `SportRecordingLimitDialog` 展示配置中的实录上限。取消或返回后留在原页，仅主动选择升级才打开付费页。

MyTracks 两端在「记录权限」中启用相机行。相机不影响录制准入。Speedometer 与 StepToday 保持 Android v2.23.0、鸿蒙 v1.21.0。

三款应用的权限中心和聚合弹窗在行内展示用途。点击后直接进入本项系统授权或设置。单独的功能入口仍说明用途，标题标明权限或功能，正文只交代使用场景，操作由按钮表达。申请另一项前置权限时，单独检查该项用途是否已说明。

| 文件 | 默认首屏 | 新增记录的免费上限 | 海拔查询 |
|---|---|---:|---|
| [mytracks.json](mytracks.json) | 地图 | 4 | 会员或可用余额 |
| [speedometer.json](speedometer.json) | 速度 | 2 | 会员 |
| [steptoday.json](steptoday.json) | 首页 | 2 | 会员 |

**基准**　保留各平台经过验证的产品改进与专属入口。MyTracks 对照 iOS 8.2，Speedometer 对照 iOS 5.9，StepToday 缺少 iOS 工程，暂用 Android。只有海拔查询统一按 MyTracks Android 的逻辑与交互。

- 所有宿主先进入地图。初次定位缺额度不弹窗，点选地图不平移，输入坐标或主动定位会聚焦。MyTracks 保留标记点回填，初始不送次数，只在最新查询成功后扣非会员余额。其余两款没有余额账本。
- MyTracks 的定时模式参考 iOS 8.2 的 `recordIntervalTimerTick`。无新定位时可用已确认位置和当前时间写一个点，暂停、关闭定位或撤权后不复用。延迟不追补，零间隔沿用原有距离策略。间隔是用户设置，不写入产品 JSON。Android Room 保持 11，鸿蒙保持 1。
- MyTracks 的 `countPlannedRoutes` 默认关闭，规划不占免费额度。非会员已有 3 条实录还能新建，达到 4 条实录时拦截。续记直接进入录制，保留分段边界，避免跨中断累加直线距离。
- Speedometer 的 `overspeedCooldownMs` 默认 3000，保留防抖。`extendedGpx` 打开 UTC 与 Garmin 导出选项。普通 GPX 默认本地时间。
- StepToday 保留心率 3 次、活动重置 2 次及前 2 个主题。鸿蒙 default、prod 按实际授权处理，free 开放高级功能，freeAds 额外保留测试广告。测试权益不写入正式授权账本，真实购买与恢复仍需对接。

## schema 5 菜单

保留底栏等原有字段。每份预设必须声明该产品登记的全部菜单。`menus` 的键是菜单名，值是分组数组。组内使用稳定动作 ID，可重排、重分组和裁减。空菜单、空组、重复、未登记或跨菜单的 ID 会被生成器拒绝。新动作需要先实现两个宿主的适配并更新生成器白名单。

| 产品 | 菜单 | 默认分组 | 参考入口 |
|---|---|---|---|
| MyTracks | mapMore | `[["search","import","plan","altitude"]]` | iOS 8.2 MyTracksUIViewController.buildMoreMenu |
| Speedometer | tracksMore | `[["filter","edit","export"]]` | iOS 5.9 TracksViewController |
| Speedometer | trackDetailMore | `[["map"],["export","delete"]]` | iOS 5.9 TrackDetailViewController |
| StepToday | workoutMore | `[["history"],["altitude"],["settings"]]` | Android WorkoutMapScreen |

生成绑定名为菜单名加 `Menu`。宿主传入当前可用动作，按 ID 绑定图标、语言、风险色和回调。过滤空组后只在相邻可见组之间加分隔线。保留禁用项的场景仍占据原分组。StepToday 使用同一分组规则渲染带副标题的底部面板。隐藏入口不会改变权限或会员规则。录制中的暂停、继续、结束由运行状态决定，不能从配置里删掉结束入口。

## 主题与分区背景

- 「我的 → 海拔」跟随 MyTracks 生效主题，分享海报沿用同一套背景与文字颜色。地图海拔查询沿用实际地图图层的明暗。
- Android 和鸿蒙允许状态栏与系统导航栏分别取色。MyTracks 个人头图和 Speedometer 设置头图在状态栏下方时优先保证文字可读性，底栏仍跟随页面。居中的普通设置页不继承头图颜色。相机、记录海报、HUD 及座舱按各自的固定背景处理。

## 普通设置页

`SportSettingsHeader` 在 Android 复用大标题与玻璃返回键，在鸿蒙支持居中标题和大标题。宿主传入图标、文案和安全区。MyTracks 与 Speedometer 的权限页、语音播报页分别经已有公共视图使用，StepToday 保留自有主题。Speedometer 的限速和图标页使用页面主题。鸿蒙的权限页也跟随有效主题，可选广告跟踪未开启时用中性色。普通页不从被覆盖的地图取色。

对照 Speedometer iOS 5.9 的 `Constants.h`、`SettingVC/AppIcons/AppIconsViewController.m`、`PermissionViewController.m`、`SpeedLimitViewController.m`。两端用 `SportNumberSetting` 在列表内编辑限速与偏移。与 iOS 逐字写入的差异为仅在完成、失焦或离开时保存，防止临时数字影响提醒。Android 保留无效值回退上次有效值的规则。鸿蒙沿用限速 1–500、偏移 0–200 和空值默认值 100、0。单位、会员门槛、广告与提醒逻辑仍由宿主处理。

## 弹窗和权限

MyTracks Android 的 `GlassAlertDialog`、`GlassBottomSheet`、`GlassDropdownMenu`、`GlassAnchoredPopup` 保留原有调用方式，通过 `SportGlassDialogWindow` 渲染。需要独立窗口、输入法避让或绝对屏幕坐标时用该组件。Speedometer 仍通过页面内的 Haze 采样地图，保留原有弹窗层级与锚点。颜色、标题、按钮与回调由宿主决定。系统权限框和文件选择器继续由系统展示。

鸿蒙 v1.21.0 的 MyTracks 和 Speedometer 使用 `SportPermissionCenter`，仅前者配置运动识别，仅后者在权限设置提供可选的广告跟踪授权。鸿蒙保留按功能动态申请，不复刻 iOS 的启动权限引导。两者的 `SportLocationSession` 在启动与回前台时仅检查授权和系统定位状态，用户点击相应横幅时才说明用途或引导设置。广告加载不申请跟踪权限。StepToday 在原权限健康页使用 `PermissionPanelSession`，首次设置仅保留身体指标与每日目标。计步由首页授权按钮触发，通知由启用提醒等入口触发。天气、海拔和分享可接受大概位置，锻炼保留精确位置要求。三者均由宿主提供用途说明，回前台只刷新权限状态，定位服务恢复与开始记录由业务层决定。

Android 逐项授权由 `SportPermissionChecklist` 配置。StepToday 的核心组要求运动权限和计步渠道可用，后台定位组要求前台和后台两行均满足。MyTracks 和 Speedometer 的设置页读取各自录制服务的通知渠道，Speedometer 录制面板仍将通知设为可选。宿主引用服务的渠道常量，不在 JSON 中维护副本。

规则在 sportcore，系统能力由 Android 宿主或鸿蒙 frame 提供，sportui 负责交互。权限状态、拒绝历史、系统设置入口和文案随系统和语言动态变化，不写入产品 JSON。

Android 三个宿主都通过 `planSportPermissions` 判断下一步。MyTracks 保留前台授权后再提示后台的时序。Speedometer 海拔入口使用 `rememberSportPermissionGroupRequest`，拿到大致位置可继续。StepToday 的天气、海拔等入口允许大致位置，距离追踪和 GPS 诊断要求精确位置。拒绝升级后仍可在接受大致位置的入口继续。各应用沿用原有申请历史，首次选择大致位置与拒绝升级分别处理。

| 场景 | 宿主提供 | 公共行为 |
|---|---|---|
| 单项申请 | 当前权限、用途、文案与授权后动作 | 已满足直接继续，否则用户确认后申请。取消不启动。需要设置时先提示 |
| 录制面板 | 行顺序、必选标志、主题色、开关动作 | 必选项未齐或忙碌时禁止继续，可选项不拦截 |
| 消息和菜单 | 标题、图标、分组、动作与危险色 | 区分取消和确认，禁用项不触发动作 |

Android 和鸿蒙的 `GlassRole.DIALOG` 用于遮罩上需要阅读多行文字的弹层，使用更高的不透明度。Speedometer 两端在普通页使用页面材质，全屏地图从实际图层取亮暗，横屏 HUD 和深色摩托车头图保留深色。MyTracks 鸿蒙录制面板跟随地图图层，保留自己的语义色、运动权限和授权后的定位回调。鸿蒙两端通过 `SportRecordingPermissionSheet` 共用面板会话，关闭时使尚未结束的授权流程失效。

MyTracks 和 Speedometer 鸿蒙录制面板仅前台定位必选，开始前另查系统定位开关。Speedometer Android 另有电池、自启动入口。StepToday Android 计步组按系统版本检查运动与通知，后台定位组先检查前台。StepToday 鸿蒙分享、天气和海拔各有用途说明，只请求模糊位置。锻炼仍按现有鸿蒙要求检查精确定位。设备上分别检查部分授权、应用重建、从设置返回和关闭总开关。

## 录制前检查和保存后跳转

`sportcore.recordingAccess` 只处理定位权限、定位开关和可选项提醒。初次点击待授权或待提示时由宿主展示面板。用户明确点击开始后复查当前状态。授权回调、应用回前台和设置页返回都不自动录制。`optionalReviewed` 只表示已展示可选用途，不能表示已授权。依然通过 `sportProfile.canRecord` 检查会员与记录数。

| 入口 | 平台读取与独有规则 |
|---|---|
| Speedometer Android | 普通和面板开始共用同一入口。后台定位、通知和电池优化为可选检查，自启动保留设置入口。数据库队列在建轨迹、写点、写末次统计后才向界面交付 ID。 |
| Speedometer 鸿蒙 | 仪表、地图、HUD 共用一份操作互斥，按页面生命周期取消失效的后续动作。读取数据库实际数量，缺权限时展示面板。后台定位、通知可选。 |
| MyTracks 鸿蒙 | 同一权限快照额外读取运动权限。引擎复查定位与会员，规划是否计入额度仍由配置决定。 |
| MyTracks Android、StepToday 两端 | 沿用原有的分步请求和锻炼模式选择。未强加 Speedometer 权限弹窗。 |

Speedometer iOS 5.9 的 `RootMarkerObj.m` 以无效坐标初始化，`TabBarViewController.m` 的定位回调更新全局标记，`pushTrackDetailIfPossible` 检查标记和详情页状态。两端用 `RecordingMarker` 记录当前进程是否收到过有效定位。它只保留一个布尔值，不保存坐标，不用数据库历史点推断当前位置，也不因暂停、停止或短暂失去信号而清空。停止时锁定该值，保存成功后再决定是否打开详情。没有有效定位时仍按原逻辑保存和计数。真实的 (0, 0) 有效，未定位时的默认零值不算定位。

`TrackRecordingViewController.m` 的 `showRecordActionSheet` 和 `startTrackingPressed` 是速度、海拔、指南针、地图四个录制胶囊的交互基准。录制时显示暂停、结束、取消，暂停时加状态标题并改为继续。结束与普通动作使用相同的文字色。超额先展示原因，用户确认后再打开付费页。横屏 HUD 复用上述录制交互，保留固定深色外观。普通页和全屏地图采用各自的面板材质。

## 使用

在 agame-common 根目录运行。默认只比较生成结果，只有 `--write` 才会写宿主。六份输出分别位于 Android 的应用包目录 `SportConfig.kt`、鸿蒙的 `entry/src/main/ets/app/SportConfig.ets`。

```sh
python3 -B miaozhi/sport-profiles/test_generate.py
python3 miaozhi/sport-profiles/generate.py
# 改完一个预设后，仅更新该产品两个平台的绑定
python3 miaozhi/sport-profiles/generate.py --product steptoday --write
# 仅核对单端。可选 --workspace 指定包含六个工程的父目录
python3 miaozhi/sport-profiles/generate.py --product steptoday --platform android
```

- `tabs` 是既有根目的地的完整排列。`start` 必须在列表中。`tabOrder` 将可见顺序转换回原生索引，保留已有通知、返回栈、快捷方式和状态恢复的标识。首屏仅影响新的默认入口。
- `freeTrackLimit` 是非负整数。非会员已有记录数达到上限即阻止新建。计数存储、规划行过滤和续记决策留在原仓储。
- `altitudeAccess` 支持会员和余额策略。余额策略只适配已持有余额账本的产品。请求以页面为作用域，旧结果不能覆盖最新结果。成功后才能扣次。
- `quotas` 只针对 StepToday。配置不包含会员授权、隐私同意、广告 ID、密钥或设备数据。拒绝未知 schema、遗漏或额外字段、无适配器的余额模式、错误路由和负数额度。
- 本次范围包括导航装配、免费准入、海拔请求协调和 StepToday 预览定位归属。现有数据表、后台记录会话、运动算法、仪表盘样式和产品专属页面继续由原实现提供。历史设计中的 `profiles.example.json` 仅作设计参考。

## 距离播报基准及差异

schema 5 保留必填字段 `distanceReport`。每个绑定生成一个无状态 `distanceReportPolicy`。宿主选择实际档位、显示比例、会员门禁和发声时机。开启播报的用户偏好不会写入预设。

| 产品 | 基准 | 配置与验收 |
|---|---|---|
| MyTracks | iOS 8.2 `MyTracksDelegate.m` 的 `distanceVoiceAlert` | `CURRENT_DISTANCE`。间隔 10 公里，35.9 → 40 → 45 公里依次播报 35、静默、45。鸿蒙恢复同一轨迹的游标，首个有效点不得重复播报。 |
| Speedometer | iOS 5.9 `TabBarViewController.m` 的 `distanceVoiceAlert` | `CURRENT_DISTANCE`。跳点规则同上。播报距离可独立清零，轨迹总距离保留。Android 续录以已存轨迹距离为新起点。 |
| StepToday | Android `WorkoutVoiceAnnouncement.kt` 候选 | `MILESTONE_INDEX`。起点 250 米，间隔 500 米，总距离 1800 米时只保存周期 3，口播使用累计距离。重复输入不得再触发。 |

前两款可选 `INTERVAL_BOUNDARY` 恢复旧整档逻辑，同一组距离返回 30、40、静默。StepToday 只接受周期序号，避免误写已保存进度。无效采样和暂停不会推进播报游标。应用负责轨迹身份、偏好存储和真实发声。

**仍有差异**

- iOS 两个工程使用近似的英里、海里比例。MyTracks 双端和 Speedometer Android 沿用各自的物理单位换算，Speedometer 鸿蒙沿用显示配置。相同米数在临界点可能落入不同整数。MyTracks Android 切换单位保留已播物理距离，鸿蒙按设置重置。鸿蒙老存档缺少设置标识时按当前设置恢复。
- Speedometer 在已有定位流运行且未暂停时允许独立播报，不会为播报单独开启后台定位。定位过滤和持久化留在宿主。
- StepToday 鸿蒙按需请求系统离线发声，沿用 Android 当前隐藏的设置入口。锁屏定位、离线语音包、音频焦点、复录与切换单位需真机验收。

## 底栏（自 schema 4 引入，以下为历史增量示例）

保留 schema 3 的产品字段，`schema` 改为 4，并增加 `tabBar`。以 Speedometer 的字段为例。

```json
{
  "schema": 4,
  "tabBar": {
    "android": { "iconSize": 20, "labelSize": 11, "gap": 2 },
    "harmony": { "iconSize": 22, "labelSize": 10, "gap": 2 }
  }
}
```

图标边长、文字和上下间距均取整数，前两项为正，间距允许为零。Android 使用 dp、sp、dp，鸿蒙使用 vp 和各产品原字体规则。生成器检查默认字号下的内容高度，放大字体仍需设备核对。

| 产品 | Android 图标 / 文字 / 间距 | 鸿蒙图标 / 文字 / 间距 | Android / 鸿蒙可用高度 | 地图路由 |
|---|---|---|---|---|
| MyTracks | 24 / 11 / 2 | 24 / 11 / 2，固定行高 14 | 60 / 52 | map |
| Speedometer | 20 / 11 / 2 | 22 / 10 / 2 | 52 / 48 | map |
| StepToday | 20 / 9 / 3 | 20 / 9 / 3 | 47 / 47 | workout |

- `SportNavigation` 接受原生登记顺序和地图路由。`tabOrder` 只决定展示，`isMap`、`shouldSwitch`、`launchTab` 均使用原生编号。修改顺序时不改变地图身份或旧通知目标。新增原生页面需先在平台适配器注册。
- `SportTabBar` 按展示顺序接收 `SportTabItem`，使用原生编号回调。共同实现图标、单行标签、选中底衬、等宽点击区域及无障碍选中状态。应用提供本地化资源、材质、安全区与行为。重复点击不重复切页、计费或触发广告，MyTracks Android 仍可提供触感。
- MyTracks Android 在重建时恢复已选页，新跳转才优先读取新的 `tab`。StepToday 鸿蒙在首次挂载和完成引导后打开配置目的页，有路径时保留原栈。验证时可临时将 `start` 设为 `workout`，不应触发模拟点击或插屏。测试后恢复原 JSON 并重新生成绑定。

## 公共 UI 与产品边界

玻璃场景随屏幕内容变化。UI 库接收场景、角色、有效亮暗和可选覆盖，产品配置负责稳定的业务规则与底栏尺寸。颜色、系统 API 和品牌控件不能进入 sportcore。缓存中保留的卫星状态不应盖过当前 OSM 的实际瓦片样式。

| 位置 | 规则 | 保留在宿主的选择 |
|---|---|---|
| Speedometer 主地图、回放、海拔 | 地图亮暗统一解析。Android 导航和会员横幅使用同场景，鸿蒙浅色导航与横幅保留较实底色 | 地图源与样式枚举、按钮尺寸、仪表覆盖层 |
| Speedometer 普通页 | 中性玻璃，嵌入缩略图不影响整页 | 全屏仪表等固定深色背景保留浅色前景 |
| MyTracks | Android 复用磨砂渲染，鸿蒙主题将卡片、菜单、导航传给场景工厂 | 渐变高光、边框、主题颜色和旧设备模糊开关 |
| StepToday | Android 复用固定描边渲染，鸿蒙使用页面与地图独立配置 | 九套主题、运动地图浅深色与退化底色 |

Android 用窗口上的 SportSystemBars 跟踪叠层。鸿蒙每主窗口持有 SportSystemBars，显示、更新与隐藏分别调用 show、update、hide，窗口销毁时调用 detach。系统栏与 TabBar 同步取前台背景。普通页面读主题，覆盖全屏的地图读图层。切换地图和普通 Tab 时测试固定亮、固定暗、跟随系统、卫星、混合和瓦片，返回时检查旧页面的异步回调不会盖过当前颜色。MyTracks 保留主题权益边界。StepToday 的九款主题均为深色表面，浅色地图单独使用深色文字与加深的选中强调色。全屏相机、暗色仪表等固定深色背景保留浅色前景。

参考 Speedometer iOS 5.9 的 `MainVC/MapViewController.m`、`TracksVC/TrackMapViewController.m` 和 `MainVC/TabBarViewController.m`，分别核对地图、回放与普通导航材质。与 iOS 的对照按操作与可读性验收。海拔仍以 MyTracks Android 为唯一交互基准。构建只能验证参数和接入，地图底图采样、动态高光和实际对比度需要设备对照。StepToday 暂无 iOS 基线。

## 验证及回退

先执行 `./gradlew publishToMavenLocal`，再在 hgame-common 根目录运行 `bash scripts/build-and-publish.sh --version-only`。鸿蒙宿主按本机现有分版本 HAR 路径锁定，在其他机器上对应调整用户目录，并运行 `ohpm install --all`。本地发布不等于远端发布。

Android 使用 MyTracks premiumRelease、Speedometer prodRelease、StepToday productRelease 的编译与合并检查，单测分别使用 freeDebug、devDebug、devDebug。鸿蒙对前两款用 prod、StepToday 用 default 验证 release，并运行各自的 default 单测。核对 Hypium 测试结果文件中的失败数。真机另测地图选点、快速改选、离开后迟到回调、会员/非会员和定位生命周期。

回退时将宿主代码、配置绑定与依赖版本作为一组恢复。分区栏色之前的版本是 Android v2.20.0 和鸿蒙 v1.19.0。旧的 MyTracks 预设会将规划计入免费额度，回退 UI 时应保留 `countPlannedRoutes = false` 和对应生成文件。两阶段未改轨迹表。切换前保护工作区已有修改。

### 地图显示由运行时设置决定

产品配置控制入口和能力。图层、系统外观和地图设置属于运行时状态，不写进产品 JSON。Speedometer 参考 iOS 5.9 的 `MapViewController.m`，保留跟随、强制浅色和强制深色。Android 标准 OSM 瓦片固定浅色。鸿蒙继续隐藏地图源切换入口，旧的瓦片样式仍能参与判断。StepToday 暂以 Android 为候选，跟随系统时让底图和栏色使用同一个系统明暗值。海拔查询仍以 MyTracks Android 为基准。

### 设置单选面板

两端 `sportui` 提供 `SportChoiceSheet`。选项值、顺序、用途文案、会员校验和持久化留在宿主。配置中的菜单顺序与实际设置值是两个独立概念。

- MyTracks 8.2 对照 `GPSConfigViewController.m`、`AppConfigViewController.m`。13 档间隔、七类单位、主题与语言使用公共面板。Android 距离播报也使用此面板。定位精度仍进入二级页。保留间隔会员入口和深色首次试用。无新定位时的写点规则见开头的定时模式说明。
- Speedometer 5.9 对照 `SettingAppConfigViewController.m` 和 `Toolbox.m`。主题顺序为自动、浅色、深色，均免费。鸿蒙设置页直接弹出面板，兼容原 ThemePage 路由。iOS 语言入口跳系统设置，两端保留原生应用内选择及各自支持的语言。
- 鸿蒙 MyTracks 的主题值依次为 4、0、1，Speedometer 依次为 2、1、0。系统语言在 MyTracks 使用空字符串，在 Speedometer 使用 `default`。禁止按列表位置或翻译后的标签写回偏好。
