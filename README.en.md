**English** · [简体中文](README.md)

# Sub2API Quota Widget

[![Build APK](https://github.com/Yilei7/sub2api-widget/actions/workflows/build.yml/badge.svg)](https://github.com/Yilei7/sub2api-widget/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/Yilei7/sub2api-widget?display_name=tag&sort=semver)](https://github.com/Yilei7/sub2api-widget/releases/latest)
[![License](https://img.shields.io/github/license/Yilei7/sub2api-widget)](LICENSE)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7F52FF?logo=kotlin&logoColor=white)

A native Android home-screen widget that shows the **remaining quota of every account in a [Sub2API](https://github.com/Wei-Shaw/sub2api) relay group**.

Each widget instance is bound to one group and lists all eligible accounts in it, with their 5-hour / 7-day (or actual platform window) usage and reset time. It supports scrolling, multiple instances, light / dark / system themes, manual refresh and ~30-minute background refresh.

> The app never talks to Sub2API directly and never needs an admin key. It calls a small read-only middle layer that you host yourself (see [`server/`](server/) and [`docs/API.md`](docs/API.md)), authenticated with a dedicated Widget Token.

> **Three steps**: ① stand up the read-only middle layer as described in [`docs/DEPLOY.md`](docs/DEPLOY.md) (or hand this repository to an AI agent and let it follow `AGENTS.md`); ② install the APK from [Releases](https://github.com/Yilei7/sub2api-widget/releases/latest) and enter the endpoint and Widget Token; ③ add the 「限额小组件」 widget to your home screen and pick a group.

## Screenshots

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/widget-home.png" width="270" alt="Two widget instances on the home screen, one for the GPT group and one for Grok"><br><sub>One instance per group: GPT · 3, Grok · 2</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/widget-expanded.png" width="270" alt="An expanded account row showing 5-hour and 7-day usage plus the estimated reset countdown"><br><sub>Tap 「详情」 to expand: account name, reset countdown</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/app-settings.png" width="270" alt="App settings screen with endpoint and Widget Token fields and a save button"><br><sub>Settings: endpoint and Widget Token</sub></td>
  </tr>
</table>

> Taken on a real Xiaomi phone. Only the connection part of the settings screen is kept, so the images contain no full email address, domain or token.

## Download

Grab the latest APK from [GitHub Releases](https://github.com/Yilei7/sub2api-widget/releases/latest) — Android 8.0 (API 26) or newer.

Current builds are signed with the repository's public debug keystore ([`ci/debug.keystore`](ci/debug.keystore)), so they install directly. If an older install used another key, uninstall it first. Then follow [`docs/DEPLOY.md`](docs/DEPLOY.md) to set up the server and enter the endpoint and token.

### Updates

- **In-app update check**: the button at the bottom of the settings screen queries the public GitHub Releases API and opens the download page when a newer version exists. It only talks to `api.github.com`, reports no device or account data, and never goes through your self-hosted server.
- **Obtainium**: add this repository to [Obtainium](https://obtainium.imranr.dev/) and it will periodically check GitHub Releases and prompt you to install new versions.
- Android does not allow silent self-updates; the system installer always asks for confirmation.

## Features

- **Group-based**: pick a group when adding a widget, tap the widget title to change it later. Group, appearance and expansion state are stored per instance.
- **Multiple accounts**: every eligible account returned by the API is shown; more than 8 switches to two columns, and landscape / tablet layouts use 2-3 columns based on the widget's actual width; accounts are never hidden just because quota data is missing.
- **Multiple platforms**: OpenAI / Codex 5h and 7d; Grok billing-period quota plus request / token limits; Claude 5h, 7d and 7d OI; Kimi, Zhipu and DeepSeek coding-plan windows and balances.
- **No invented numbers**: missing values show `—`, stale snapshots are marked as stale, a real `0%` stays `0%`. Labels follow the actual `window_minutes` returned by the API instead of assuming 5 hours / 7 days.
- **Refresh**: the top-right button refreshes only the group of that instance and spins the small circular arrow in front of it until the request finishes (30s safety timeout, never spins forever); concurrent requests for the same connection and group are coalesced; a failed refresh keeps the last successful snapshot.
- **Appearance**: light, dark and follow-system color sets; progress bars change color at 70% / 90%.
- **Display density**: standard / compact; compact tightens padding and font size so more accounts fit on one screen.
- **Multiple size entries**: the widget picker offers two fixed sizes (standard 3x3, wide 4x2) because Xiaomi Pad cannot resize widgets; resizable launchers can still drag the borders, and content reflows into 1-3 columns based on width.
- **Privacy**: the token lives only in the app's private SharedPreferences, `allowBackup=false`, and cleartext HTTP is blocked.

## Repository layout

```text
.
├── app/                       Android client (Kotlin)
│   └── src/main/java/top/chanceapi/widget/
├── server/                    Read-only Sub2API middle layer (Flask), serves /widget/api/*
│   ├── Dockerfile
│   └── nginx.conf.example     reverse-proxy snippet
├── docs/API.md                API contract between client and middle layer
├── docs/DEPLOY.md             server + phone deployment guide (Chinese)
├── docs/screenshots/          real-device screenshots used by the READMEs
├── AGENTS.md                  entry point for AI-agent deployment
├── docker-compose.yml         one-command middle layer
├── ci/debug.keystore          public debug signing key (installable test builds only)
├── .github/workflows/         GitHub Actions: tests + debug APK, tagged release APK
├── README.en.md               this file
├── build.gradle.kts
├── settings.gradle.kts
└── gradlew / gradlew.bat
```

## Requirements

| Component | Version |
| --- | --- |
| JDK | 17 |
| Android SDK | Platform 34, Build-Tools 34.0.0 |
| Gradle | 8.7 (via wrapper) |
| Android | 8.0 (API 26) or newer |

## Build the client

```bash
./gradlew testDebugUnitTest assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`.

You can also open the repository root directly in Android Studio. Do not commit the SDK path in `local.properties`.

### Signed release build

No signing material is included in the repository. To build a release APK, create `keystore.properties` in the repository root (it is ignored by git):

```properties
storeFile=/absolute/path/to/your-release.jks
storePassword=******
keyAlias=your-alias
keyPassword=******
```

```bash
./gradlew assembleRelease
```

Without that file the release variant is simply unsigned and the debug build is unaffected.

### Release via GitHub Actions

Pushing a tag such as `v2.11.0` runs `.github/workflows/release.yml`, builds a signed release APK and attaches it to a GitHub Release. Without `RELEASE_KEYSTORE_BASE64` the workflow falls back to the repository's debug keystore and publishes a debug APK instead, so tagging still produces a downloadable build. Configure these repository secrets first:

| Secret | Description |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded keystore: `base64 -w0 release.keystore` |
| `RELEASE_STORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Key alias |
| `RELEASE_KEY_PASSWORD` | Key password |

```bash
git tag v2.11.0
git push origin v2.11.0
```

## Configure the server

The client needs an HTTPS middle layer exposing `/widget/api/groups` and `/widget/api/accounts`. It reads the Sub2API database in read-only mode and returns per-group account quotas. See [`docs/API.md`](docs/API.md) for the fields and [`server/README.md`](server/README.md) for deployment; the full runbook (Docker Compose, Nginx, verification, rollback) is in [`docs/DEPLOY.md`](docs/DEPLOY.md) (Chinese).

If an AI agent handles the deployment, point it at [`AGENTS.md`](AGENTS.md) — it leads to the agent runbook in section 10 of `docs/DEPLOY.md`.

Then open the app and fill in:

- **Endpoint**: `https://your-domain.example/widget/api/accounts`
- **Widget Token**: the read-only token configured on the server

Save, add the widget to your home screen and choose a group when prompted.

> The server is self-hosted; this project does not provide a public instance.

## FAQ

**Do I have to host the server myself?**
Yes. The project ships no public instance, because the middle layer needs to read your own Sub2API database. `server/` is a small read-only Flask service; [`docs/DEPLOY.md`](docs/DEPLOY.md) starts it with Docker Compose and needs one read-only database role plus a few environment variables.

**Why not let the app talk to Sub2API with an admin key?**
That would put admin credentials on a phone. The middle layer only exposes a read-only Widget Token, only returns quota snapshots for allowed groups, drops fields such as `extra`, and never probes upstream providers because a widget refreshed.

**Where does my data go?**
Only to the endpoint you enter yourself. The optional update check also calls the public `api.github.com` Releases API. There is no analytics, crash reporting or ad SDK.

**How often does it refresh?**
The refresh button updates that widget instance immediately. Automatic refresh runs roughly every 30 minutes on the system AppWidget schedule and can be delayed by battery optimizations.

**Why does an account show `—` or "unknown period"?**
The server has no persisted quota snapshot for that account (Gemini, API keys, Bedrock, ...), or nothing new has been reported yet. The widget shows the gap instead of guessing a number.

**Is there an iOS version?**
Only the WidgetKit prototype under `ios/`; it has not been built in Xcode or verified on a device. See [`ios/README.md`](ios/README.md).

## Security and privacy

- The client only accepts HTTPS and does not follow redirects.
- The token is stored in the app's private storage and excluded from system backups.
- Use a dedicated read-only Widget Token on the server and restrict which groups it may query; never ship an admin key in the client.
- The quota adapters only read whitelisted snapshot fields from the database and **never** probe upstream providers because a widget refreshed. The legacy non-group endpoint keeps its historical refresh behavior; migrating to the group endpoint stops triggering it.

Please report vulnerabilities privately as described in [SECURITY.md](SECURITY.md) instead of posting tokens or server details in a public issue.

`ci/debug.keystore` is the public Android debug signing key (password `android`). It only exists to produce installable debug packages and protects no secrets; configure your own release keystore in GitHub Secrets before publishing a real release.

## Known limitations

- Android only. iOS is just a WidgetKit prototype under [`ios/`](ios/README.md), not yet built in Xcode or verified on a device.
- Background refresh relies on the system AppWidget schedule (roughly every 30 minutes) and may be delayed by battery optimizations.
- Account types without persisted quota snapshots (Gemini, Antigravity, API keys, Bedrock, ...) show no window quota yet — "no built-in window quota" or "no usage data" — and never a fake percentage. This is planned for a later stage.
- Grok period quota and Claude multi-window display require the newer `quota` field from the server; older servers still work for basic OpenAI and Grok data through `h5` / `d7`.
- UI behavior has been manually checked on a Xiaomi phone, but automated tests cover parsing and state logic only, not on-device UI.
- Widget size is controlled by the launcher: on launchers that support resizing, the app re-lays out on `onAppWidgetOptionsChanged`; Xiaomi Pad does not allow resizing third-party widgets at all, so the widget picker offers fixed sizes instead: standard 3x3 and wide 4x2 (the pad picker only lists up to 3 rows tall).

## Contributing

Issues and pull requests are welcome. Before submitting, run:

```bash
./gradlew testDebugUnitTest assembleDebug
```

When adding or changing platform fields, update `docs/API.md` and the sanitized fixture tests under `app/src/test`. Never commit real accounts, tokens, domains or server paths.

## License

[MIT](LICENSE)

## Acknowledgements

- [Wei-Shaw/sub2api](https://github.com/Wei-Shaw/sub2api) — the upstream relay project
- Every open-source AI quota widget on GitHub — this tool learned a lot from them
