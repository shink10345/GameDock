# 官方规范与文档索引

本项目按下列 Google / Android 官方资料实现。修改代码前建议先阅读对应章节。

## Material 3

- Material 3 总览：<https://m3.material.io/>
- 颜色系统与动态取色：<https://m3.material.io/styles/color/overview>
- 排版：<https://m3.material.io/styles/typography/overview>
- 形状：<https://m3.material.io/styles/shape/overview>
- 动效：<https://m3.material.io/styles/motion/overview>
- 按钮 / 分段按钮 / 开关 / 导航栏 / 底部面板 / 对话框：
  <https://m3.material.io/components>
- Android 动态取色：<https://developer.android.com/develop/ui/views/theming/dynamic-colors>
- 边到边布局：<https://developer.android.com/develop/ui/views/layout/edge-to-edge>
- 预测性返回：<https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture>

## 应用架构与打包

- Android 应用架构指南：<https://developer.android.com/topic/architecture>
- 应用清单与权限：<https://developer.android.com/guide/topics/manifest/manifest-intro>
- 自适应图标：<https://developer.android.com/develop/ui/views/launch/icon_design_adaptive>
- 签名与 APK：<https://developer.android.com/studio/publish/app-signing>
- 单一 Activity + 导航：<https://developer.android.com/guide/navigation>

## 使用情况统计

- `UsageStatsManager`：<https://developer.android.com/reference/android/app/usage/UsageStatsManager>
- `UsageEvents`：<https://developer.android.com/reference/android/app/usage/UsageEvents>
- 使用情况访问权限（特殊权限）：<https://developer.android.com/reference/android/Manifest.permission#PACKAGE_USAGE_STATS>
- 应用使用统计指南：<https://developer.android.com/usage/usage-stats>

## 前台服务

- 前台服务类型（`specialUse`）：<https://developer.android.com/develop/background-work/services/fg-service-types>
- 前台服务权限与启动限制：<https://developer.android.com/develop/background-work/services/fgs>
- 通知渠道与通知权限：<https://developer.android.com/develop/ui/views/notifications>

## 包可见性

- 包可见性（Android 11+）：<https://developer.android.com/training/package-visibility>
- `QUERY_ALL_PACKAGES`：<https://developer.android.com/training/package-visibility/use-cases>

## 图标

- Material Symbols：<https://fonts.google.com/icons>
- 图标许可：Apache License 2.0，见 `assets/MATERIAL_SYMBOLS_LICENSE.txt`

## 本项目的实现取舍

- 为保持“无第三方依赖、可直接用官方 SDK 工具链构建”，界面组件全部自绘，
  没有引入 `com.google.android.material` 或 Compose；颜色、形状、状态层与动效
  参数按 Material 3 规范近似实现。
- 动态取色读取系统 `system_accent*` / `system_neutral*` 资源，并按 CIE L\* 目标
  色调插值，避免只使用单一系统色导致层级不足。
- 统计只使用系统公开 API，不依赖 Root、无障碍或通知读取。
