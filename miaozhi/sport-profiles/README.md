# 运动产品配置

适用版本为 agame-common v2.3.0、hgame-common v1.3.0。三份产品 JSON 在此维护，宿主提交生成的静态 Kotlin / ArkTS 文件。两端独立编译，用户启动应用时无需读取 JSON 或访问网络。通用库不内置品牌预设。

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

## 验证及回退

先执行 `./gradlew publishToMavenLocal`，再在 hgame-common 根目录运行 `bash scripts/build-and-publish.sh --version-only`。鸿蒙宿主按本机现有分版本 HAR 路径锁定，在其他机器上对应调整用户目录，并运行 `ohpm install --all`。本地发布不等于远端发布。

Android 使用 MyTracks premiumRelease、Speedometer prodRelease、StepToday productRelease 的编译与合并检查，单测分别使用 freeDebug、devDebug、devDebug。鸿蒙对前两款用 prod、StepToday 用 default 验证 release，并运行各自的 default 单测。核对 Hypium 测试结果文件中的失败数。真机另测地图选点、快速改选、离开后迟到回调、会员/非会员和定位生命周期。

回退时使用各自适配分支的父提交和原锁文件。StepToday 鸿蒙原本使用无版本目录，本次通过 --version-only 保留原副本。切换前保护工作区原有未提交修改。
