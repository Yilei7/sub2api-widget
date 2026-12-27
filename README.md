**简体中文** · [English](README.en.md)

# Sub2API 限额小组件

[![Build APK](https://github.com/Yilei7/sub2api-widget/actions/workflows/build.yml/badge.svg)](https://github.com/Yilei7/sub2api-widget/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/Yilei7/sub2api-widget?display_name=tag&sort=semver)](https://github.com/Yilei7/sub2api-widget/releases/latest)
[![License](https://img.shields.io/github/license/Yilei7/sub2api-widget)](LICENSE)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7F52FF?logo=kotlin&logoColor=white)

一个 Android 原生桌面小组件，用来在手机桌面上查看 [Sub2API](https://github.com/Wei-Shaw/sub2api) 中转站里**各分组账号的额度余量**。

一个组件实例绑定一个分组，展示组内全部合格账号的 5 小时 / 7 天（或平台实际周期）用量与重置时间；支持多账号滚动、浅色 / 深色 / 跟随系统，以及手动和约 30 分钟一次的自动刷新。

> 客户端不直连 Sub2API，也不需要管理员 Key。它只调用一个部署在你服务器上的只读中间层（见 [`server/`](server/) 与 [`docs/API.md`](docs/API.md)），用单独的 Widget Token 鉴权。

> **三步上手**：① 按 [`docs/DEPLOY.md`](docs/DEPLOY.md) 起一个只读中间层（也可以把仓库链接丢给 AI Agent，让它照着 `AGENTS.md` 做）；② 从 [Releases](https://github.com/Yilei7/sub2api-widget/releases/latest) 安装 APK，填接口地址和 Widget Token；③ 回到桌面添加「限额小组件」并选分组。

## 截图

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/widget-home.png" width="270" alt="桌面上的两个限额小组件，分别绑定 GPT 和 Grok 分组"><br><sub>一个实例绑定一个分组：GPT · 3、Grok · 2</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/widget-expanded.png" width="270" alt="点开详情后显示账号名、5 小时与 7 天额度和预计重置倒计时"><br><sub>点「详情」展开：账号名、重置倒计时</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/app-settings.png" width="270" alt="应用设置页：接口地址、Widget Token 输入框与保存并刷新按钮"><br><sub>设置页：接口地址与 Widget Token</sub></td>
  </tr>
</table>

> 截图取自真机（小米）。设置页只保留了连接设置部分，图片中不含完整邮箱、域名或 Token。

## 下载

从 [GitHub Releases](https://github.com/Yilei7/sub2api-widget/releases/latest) 下载最新 APK，支持 Android 8.0（API 26）及以上。

当前安装包使用仓库公开的 debug 签名密钥（[`ci/debug.keystore`](ci/debug.keystore)）签名，可以直接安装。如果旧版本用了别的签名，需要先卸载旧版再装。装好后按 [`docs/DEPLOY.md`](docs/DEPLOY.md) 部署服务端、填写接口地址与 Token。

### 更新

- **应用内检查更新**：设置页底部的「检查更新」会请求 GitHub Releases 公开接口；有新版本时打开下载页。它只访问 `api.github.com`，不上报设备或账号信息，也不经过你自己的服务端。
- **Obtainium**：把本仓库地址加到 [Obtainium](https://obtainium.imranr.dev/)，它会定期检查 GitHub Releases 并提示安装新版本。
- Android 不允许应用静默自更新，安装新版本时仍需在系统界面确认。

## 功能

- **按分组展示**：新增组件时选择一个分组；点组件标题可随时改组，分组、外观、展开状态按实例独立保存。
- **多账号**：显示接口返回的全部合格账号；超过 8 个自动两列，横屏 / 平板按组件宽度自动排 2~3 列；不因缺少额度数据而隐藏账号。
- **多平台额度**：OpenAI / Codex 的 5h、7d；Grok 的周期额度与请求 / Token 用量；Claude 的 5h、7d 与 7d OI；Kimi、智谱、DeepSeek 的 Coding Plan 窗口与余额。
- **不伪装数据**：缺失值显示 `—`，过期快照标记待更新，真实的 `0%` 仍显示 `0%`；标签按接口返回的实际 `window_minutes` 显示，不写死 5 小时 / 7 天。
- **刷新**：右上角刷新只更新当前实例所在的分组，点击后按钮前的小圆圈会旋转，刷新结束自动停下（30 秒兜底，不会一直转）；同连接同分组的并发请求合并；刷新失败保留上次成功快照。
- **外观**：浅色、深色、跟随系统三套配色；进度条按 70% / 90% 阈值变色。
- **显示密度**：标准 / 紧凑两档，紧凑会收紧卡片内边距和字号，同一屏能看到更多账号。
- **多种尺寸入口**：小部件列表提供 标准 3×3、宽版 4×2 两个固定尺寸入口（小米平板桌面不能拖动缩放，且列表只列出 3 行以内的尺寸）；可缩放的桌面仍可拖动调整，内容按宽度自动 1~3 列。
- **隐私**：Token 只保存在本机 SharedPreferences，`allowBackup=false`，全局禁止明文 HTTP。

## 目录结构

```text
.
├── app/                       Android 客户端（Kotlin）
│   └── src/main/java/top/chanceapi/widget/
├── server/                    Sub2API 只读中间层（Flask），提供 /widget/api/*
│   ├── Dockerfile
│   └── nginx.conf.example     反向代理片段
├── docs/API.md                客户端与中间层的接口契约
├── docs/DEPLOY.md             服务端 + 手机端部署指南
├── docs/screenshots/          真机截图（README 引用）
├── AGENTS.md                  AI Agent 部署入口
├── docker-compose.yml         一键启动中间层
├── ci/debug.keystore          公开的 debug 签名密钥（仅供安装测试）
├── .github/workflows/         GitHub Actions：测试 + Debug APK，标签触发 Release APK
├── README.en.md               英文说明
├── build.gradle.kts
├── settings.gradle.kts
└── gradlew / gradlew.bat
```

## 环境要求

| 组件 | 版本 |
| --- | --- |
| JDK | 17 |
| Android SDK | Platform 34，Build-Tools 34.0.0 |
| Gradle | 8.7（随 Wrapper 提供） |
| Android 系统 | 8.0（API 26）及以上 |

## 构建客户端

```bash
./gradlew testDebugUnitTest assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`。

使用 Android Studio 时直接打开仓库根目录即可。`local.properties` 中的 SDK 路径不要提交。

### 签名发布包

仓库不包含任何签名文件。要构建 release 包，在仓库根目录新建 `keystore.properties`（已在 `.gitignore` 中）：

```properties
storeFile=/absolute/path/to/your-release.jks
storePassword=******
keyAlias=your-alias
keyPassword=******
```

```bash
./gradlew assembleRelease
```

没有该文件时 release 变体不会签名，不影响 debug 构建。

### 用 GitHub Actions 发布

推送 `v` 开头的标签（如 `v2.11.0`）会触发 `.github/workflows/release.yml`，构建签名后的 release APK 并创建 GitHub Release。如果没有配置 `RELEASE_KEYSTORE_BASE64`，会退回用仓库的 debug 密钥构建 debug APK 并发布，方便直接下载。先在仓库 Secrets 里配置：

| Secret | 说明 |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | keystore 的 Base64：`base64 -w0 release.keystore` |
| `RELEASE_STORE_PASSWORD` | keystore 密码 |
| `RELEASE_KEY_ALIAS` | 密钥别名 |
| `RELEASE_KEY_PASSWORD` | 密钥密码 |

```bash
git tag v2.11.0
git push origin v2.11.0
```

## 配置服务端

客户端需要一个提供 `/widget/api/groups` 与 `/widget/api/accounts` 的 HTTPS 中间层，它只读 Sub2API 的数据库，按分组返回账号额度。接口字段见 [`docs/API.md`](docs/API.md)，部署步骤与依赖见 [`server/README.md`](server/README.md)。完整部署（含 Docker Compose、Nginx、验收与回滚）见 [`docs/DEPLOY.md`](docs/DEPLOY.md)。

如果交给 AI Agent 部署，让它先读 [`AGENTS.md`](AGENTS.md)，里面指向 `docs/DEPLOY.md` 第 10 节的执行手册。

部署完成后，在 App 里填写：

- **接口地址**：`https://your-domain.example/widget/api/accounts`
- **Widget Token**：服务端配置的只读 Token

保存后把小组件拖到桌面，并在新增时选择要展示的分组。

> 服务端属于自建组件，需要你自己部署并配置。项目不提供公共实例。

## 常见问题

**必须自己部署服务端吗？**
是。仓库不提供公共实例，因为它需要读取你自己的 Sub2API 数据库。`server/` 是一个 Flask 只读中间层，按 [`docs/DEPLOY.md`](docs/DEPLOY.md) 用 Docker Compose 启动，只需要一个只读数据库角色和容器里的几个环境变量。

**为什么不直接让 App 拿管理员 Key 连 Sub2API？**
那等于把管理员权限放进手机。中间层只暴露一个只读 Widget Token，只能按分组读额度快照，不返回 `extra` 等字段，也不会因为组件刷新去探测上游平台。

**我的数据会发到哪里？**
只发给你自己填写的接口地址。另外「检查更新」会访问 `api.github.com` 的公开 Release 接口。应用没有统计、崩溃上报或广告等第三方 SDK。

**多久刷新一次？**
点组件右上角「刷新」立即更新当前实例；系统自动刷新约 30 分钟一次，具体时间由系统 AppWidget 调度决定，省电策略可能让它更晚。

**为什么有的账号显示「—」或「周期未知」？**
服务端没有该账号的持久化额度快照（例如 Gemini、API Key、Bedrock 这类账号），或者还没有上报过新数据。组件不会猜数字，缺数据就显示缺失。

**iOS 能用吗？**
目前只有 `ios/` 下的 WidgetKit 原型源码，尚未在 Xcode 中编译和真机验证，详见 [`ios/README.md`](ios/README.md)。

## 安全与隐私

- 客户端只认 HTTPS，不跟随 HTTP 重定向。
- Token 保存在本机应用私有存储，不参与系统备份。
- 服务端应使用独立的只读 Widget Token，并限制允许查询的分组，不要把管理员 Key 打进客户端。
- 中间层的额度适配只读取数据库中的快照字段，**不会**因为组件刷新而去探测上游平台；旧版无分组接口的主动刷新逻辑保持原样，迁移到分组接口后不会再触发。

发现问题请按 [SECURITY.md](SECURITY.md) 私密报告，不要在公开 Issue 里贴 Token 或服务器信息。

仓库中的 `ci/debug.keystore` 是公开的 Android debug 签名密钥（口令 `android`），只用于生成可直接安装的 debug 分发包，不保护任何秘密；正式发布请在 Secrets 中配置自己的 release keystore。

## 已知限制

- Android 客户端已可用；iOS 目前只有 WidgetKit 原型源码（见 [`ios/README.md`](ios/README.md)），尚未在 Xcode 中编译和真机验证。
- 自动刷新依赖系统 AppWidget 调度（约 30 分钟一次），系统省电策略可能延迟，不保证准点。
- Gemini / Antigravity / API Key / Bedrock 等没有持久化额度快照的账号类型暂不提供窗口额度，会显示「无内置窗口额度」或「暂无用量数据」，不会伪造百分比；这是后续阶段的工作。
- Grok 周期额度与 Claude 多窗口依赖服务端返回新版 `quota` 字段；旧版本服务端仍可通过 `h5` / `d7` 兼容显示 OpenAI 与 Grok 的基础数据。
- 项目的界面效果和刷新行为在小米手机上做过人工回归，但自动化测试只覆盖解析与状态逻辑，不包含真机 UI 测试。
- 组件尺寸由桌面启动器决定：在支持缩放的桌面上拖动边框后会重排（`onAppWidgetOptionsChanged`）；小米平板桌面不允许缩放任何第三方组件，因此在小部件列表里另提供了固定尺寸入口：标准 3×3、宽版 4×2（实测平板列表最大只能放 4×2）。

## 贡献

欢迎提 Issue 和 PR。提交前请至少运行：

```bash
./gradlew testDebugUnitTest assembleDebug
```

新增或修改平台字段时，请同步更新 `docs/API.md` 与 `app/src/test` 下的脱敏样例测试，不要提交真实账号、Token、域名或服务器路径。

## 许可证

[MIT](LICENSE)

## 致谢

- [Wei-Shaw/sub2api](https://github.com/Wei-Shaw/sub2api)：上游中转站项目
- 所有在 GitHub 上公开做 AI 额度小组件的项目，它们让这个小工具少走了很多弯路
