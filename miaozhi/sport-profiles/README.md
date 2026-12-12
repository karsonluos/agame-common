# 运动产品配置

适用版本为 agame-common v2.4.0、hgame-common v1.4.0。三份产品 JSON 在此维护，宿主提交生成的静态 Kotlin / ArkTS 文件。两端独立编译，用户启动应用时无需读取 JSON 或访问网络。通用库不内置品牌预设。

| 文件 | 默认首屏 | 新增记录的免费上限 | 海拔查询 |
|---|---|---:|---|
| [mytracks.json](mytracks.json) | 地图 | 3 | 会员或可用余额 |
| [speedometer.json](speedometer.json) | 速度 | 2 | 会员 |
| [steptoday.json](steptoday.json) | 首页 | 2 | 会员，在运动页入口拦截 |

沿用各宿主对“已保存记录”的查询范围和已有会员来源。MyTracks 仍按两端现有的 3 条判断，iOS 源码中大于 3 与计数范围的差异仍须产品核对。StepToday 以 Android 为候选，另有心率 3 次、累计活动重置 2 次、前 2 个主题的设置。鸿蒙平台的临时权益来源没有变更，不代表已完成真实支付。额度、试用和价格文案如有调整，需另查各语言资源和产品回归测试。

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

schema 2 必填 `distanceReport`。每个绑定生成一个无状态 `distanceReportPolicy`。宿主选择实际档位、显示比例、会员门禁和发声时机。开启播报的用户偏好不会写入预设。

| 产品 | 基准 | 配置与验收 |
|---|---|---|
| MyTracks | iOS 8.2 `MyTracksDelegate.m` 的 `distanceVoiceAlert` | `CURRENT_DISTANCE`。间隔 10 公里，35.9 → 40 → 45 公里依次播报 35、静默、45。鸿蒙恢复同一轨迹的游标，首个有效点不得重复播报。 |
| Speedometer | iOS 5.9 `TabBarViewController.m` 的 `distanceVoiceAlert` | `CURRENT_DISTANCE`。跳点规则同上。播报距离可独立清零，轨迹总距离保留。Android 续录以已存轨迹距离为新起点。 |
| StepToday | Android `WorkoutVoiceAnnouncement.kt` 候选 | `MILESTONE_INDEX`。起点 250 米，间隔 500 米，总距离 1800 米时只保存周期 3，口播使用累计距离。重复输入不得再触发。 |

前两款可选 `INTERVAL_BOUNDARY` 恢复旧整档逻辑，同一组距离返回 30、40、静默。StepToday 只接受周期序号，避免误写已保存进度。无效采样和暂停不会推进播报游标。应用负责轨迹身份、偏好存储和真实发声。

**仍有差异**

- iOS 两个工程使用近似的英里、海里比例。MyTracks 双端和 Speedometer Android 沿用各自的物理单位换算，Speedometer 鸿蒙沿用显示配置。相同米数在临界点可能落入不同整数。MyTracks Android 切换单位保留已播物理距离，鸿蒙按设置重置。鸿蒙老存档缺少设置标识时按当前设置恢复。
- 仅对齐已采纳累计距离上的决策。Speedometer iOS 的 `GPSManager` 独立累加 `gVoiceDistance`，双端仍以现有录制生命周期为准。定位过滤、后台工作方式和恢复策略仍由各宿主负责。
- StepToday 暂无 iOS 基准。鸿蒙 `WorkoutVoiceSpeaker` 仍依赖 AGC 开通实际发声，当前仅记录日志。测试还需覆盖真机断续录、后台音频、切换单位和重置后首个里程碑。

## 验证及回退

先执行 `./gradlew publishToMavenLocal`，再在 hgame-common 根目录运行 `bash scripts/build-and-publish.sh --version-only`。鸿蒙宿主按本机现有分版本 HAR 路径锁定，在其他机器上对应调整用户目录，并运行 `ohpm install --all`。本地发布不等于远端发布。

Android 使用 MyTracks premiumRelease、Speedometer prodRelease、StepToday productRelease 的编译与合并检查，单测分别使用 freeDebug、devDebug、devDebug。鸿蒙对前两款用 prod、StepToday 用 default 验证 release，并运行各自的 default 单测。核对 Hypium 测试结果文件中的失败数。真机另测地图选点、快速改选、离开后迟到回调、会员/非会员和定位生命周期。

回退本轮时将各适配提交与配置一起切回 v2.3.0 / v1.3.0 对应版本和锁文件。发布脚本使用 --version-only 保留原有 HAR。切换前保护工作区原有未提交修改。
