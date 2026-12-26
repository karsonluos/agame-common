[![](https://jitpack.io/v/karsonluos/agame-common.svg)](https://jitpack.io/#karsonluos/agame-common)

本地版本 **v2.29.10** 在 `:trajectory` / `:ilocation` 新增可选网络定位辅助轨迹记录与 30/40m 分级步态绘图隔离（默认关闭），新增独立可复用的诊断日志采集与邮件导出组件 `:diaglog` 与动态会员/免广告模式组件 `:entitlement`，并包含可拖动、缩放的头像和背景裁剪组件，同时统一轨迹回放、坐标投影、运动单位、评价事件、会员弹窗、基础标题栏和桌面图标切换。可选的 `:paywallui` 提供 Compose 购买与恢复反馈。参阅 [接入与实测回归](USAGE.md) 和 [升级步骤](MIGRATION.md)。

## 文档索引

- [运动配置与接入验证](miaozhi/sport-profiles/README.md) — v2.24.0 权限中心相机管理、权限清单行内授权与设置、记录上限玻璃弹窗、上下系统栏独立明暗、独立玻璃弹窗、定时记录、单选底部面板、地图图层与栏色联动、无 UI 核心、设置页标题与行内数字编辑、可配置底栏、系统栏层级、地图与普通玻璃、权限聚合弹层、逐项授权清单、通知渠道设置、权限组、精度升级、录制准入与定位标记、锚定录制弹窗、配置化菜单、弹窗、海拔、播报与六端绑定
- [运动公共库设计与后续工作](docs/sport-suite/README.md)

- [使用说明文档（USAGE.md）](./USAGE.md) — 模块坐标总览、各能力域接入指南、构建发布与常见问题
- [升级指南（MIGRATION.md）](./MIGRATION.md) — 版本破坏性变更与老版本迁移步骤
- [广告 Next-Gen 接入说明（ADS_NEXT_GEN.md）](./ADS_NEXT_GEN.md)
- [中国区广告 SDK 接入与官方文档索引（ADS_CN_DOCS.md）](./ADS_CN_DOCS.md)
- [地图与定位 Key 及隐私配置（MAP_KEYS.md）](./MAP_KEYS.md)
- [支付报价与优惠模型（PAY_OFFERS.md）](./PAY_OFFERS.md)
- [各大手机厂商 IAP 官方文档索引（IAP_DOCS.md）](./IAP_DOCS.md)
- [排行榜接入说明（RANKING.md）](./RANKING.md)
- [仓库协作与 SDK 规范（AGENTS.md）](./AGENTS.md)
