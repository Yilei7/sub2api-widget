# iOS WidgetKit 原型

这是 Sub2API 限额小组件的 iOS 原型，使用 **SwiftUI + WidgetKit + App Intents** 重新实现，不是 Android 代码的移植。

## 现状

- 代码已按 iOS 17+ 的 WidgetKit 结构写好，但**尚未在 Xcode 中编译或真机验证**（当前机器只有 Command Line Tools，没有 iOS SDK 与 Xcode 工程）。
- 数据接口与 Android 完全一致，见 [`../docs/API.md`](../docs/API.md)。
- 需要你在 Xcode 里新建工程并把文件加入对应的 target。

## 已实现的设计

| 项目 | 说明 |
| --- | --- |
| 尺寸 | 小号、中号、大号 |
| 小号 | 最多 2 个账号，单列 |
| 中号 | 最多 4 个账号，单列 |
| 大号 | 最多 8 个账号；超过 4 个时两列 |
| 分组选择 | 每个组件实例通过 App Intent 单独选择分组 |
| 多实例 | 同一个 App 可添加多个组件，各自绑定不同分组 |
| 额度条 | 收起态只显示账号名、平台圆点与额度条；Grok 仅显示周期额度 |
| 离线 | 请求失败时回退到 App Group 缓存，并在标题右侧标记「离线 HH:mm」 |
| 样式 | 自动跟随系统浅色/深色 |
| 点击 | 点击组件打开 App，并带上分组信息（`sub2apiwidget://group/<id>`） |
| 刷新 | Timeline 请求 30 分钟后刷新，实际频率由系统决定 |

## 未实现 / iOS 平台限制

- Widget 内不能像 Android 那样自由滚动账号列表，超过上限的账号只提示数量，完整列表在 App 内查看。
- 不能保证点击后立即联网刷新；刷新时机由系统控制。
- 原型尚未实现 Widget 内「刷新」按钮。iOS 17 交互式组件可以用 `Button(intent:)` 触发 App Intent，但无法保证完成网络请求，建议后续用 App 内的后台刷新配合 `WidgetCenter.shared.reloadTimelines` 实现。
- 账号级「展开详情」交互未实现，卡片只展示额度条；完整明细放在 App 内。
- Token 目前存在 App Group 的 `UserDefaults`，原型阶段可用；正式发布建议换成带 App Group 访问组的 Keychain 存储。

## 在 Xcode 中接入

1. 新建 iOS App 工程，Bundle ID 建议 `top.chanceapi.widget`（或你自己的域名）。
2. 新建 Widget Extension target（勾选 **Include Configuration Intent**，iOS 17+）。
3. 为 App target 和 Widget Extension target 都添加同一个 App Group，例如 `group.top.chanceapi.widget`，与 `SharedStore.appGroup` 保持一致。
4. 把文件加入 target：

| 文件 | App target | Widget Extension target |
| --- | --- | --- |
| `Sub2APIWidget/Shared/SharedStore.swift` | ✅ | ✅ |
| `Sub2APIWidget/Shared/Models.swift` | ✅ | ✅ |
| `Sub2APIWidget/Shared/WidgetAPI.swift` | ✅ | ✅ |
| `Sub2APIWidget/Widget/SelectGroupIntent.swift` | | ✅ |
| `Sub2APIWidget/Widget/Provider.swift` | | ✅ |
| `Sub2APIWidget/Widget/QuotaWidgetView.swift` | | ✅ |
| `Sub2APIWidget/Widget/Sub2APIWidget.swift` | | ✅ |
| `Sub2APIWidget/Widget/Sub2APIWidgetBundle.swift` | | ✅ |
| `Sub2APIWidget/Info.plist` | | ✅（替换模板 Info.plist） |
| `HostApp/HostSettingsView.swift` | ✅ | |

5. Widget Extension 的 Deployment Target 设为 iOS 17.0。
6. 在 App 里展示 `HostSettingsView` 填写接口地址与 Widget Token。
7. 主屏幕添加组件，长按 → 编辑小组件 → 选择分组。

## 与 Android 的差异

- Android 支持主动刷新按钮、滚动列表、展开详情、密度设置；iOS 原型按系统固定尺寸重新排布，更偏向「一眼看重点账号」。
- 两端的配色与收起态规则保持一致：平台圆点区分类型，缺失或过期额度显示 `—`，不用文字占位。

## 目录

```text
ios/
├── HostApp/
│   └── HostSettingsView.swift      # 宿主 App 配置页示例
└── Sub2APIWidget/
    ├── Info.plist
    ├── Shared/                     # 两端共用：配置存储、模型、接口
    └── Widget/                     # 组件扩展：Intent、Provider、视图
```
