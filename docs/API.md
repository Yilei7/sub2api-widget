# 接口契约

客户端只与自建的只读中间层通信，不直接访问 Sub2API。所有接口使用 `GET`，只接受 `https://`。

服务端 `usage_api.py` 的 Flask 路由是 `/api/groups`、`/api/accounts`，经反向代理后对外暴露为 `/widget/api/groups`、`/widget/api/accounts`。下文统一用对外路径描述，部署方式见 [`../server/README.md`](../server/README.md)。

## 鉴权

- 通过查询参数传 `token`：`?token=<Widget Token>`；服务端也接受 `X-Widget-Token` 请求头。
- 客户端会对 Token 做 URL 编码，且不会把它写入日志。
- 服务端对无效 Token 返回 `401` 或 `403`，客户端统一显示「鉴权失败，请检查 Token」。
- 不要使用管理员 Key 作为 Widget Token；服务端应只暴露只读数据，并限制可访问的分组。

## 端点

客户端配置的是一个 `accounts` 地址，例如：

```text
https://your-domain.example/widget/api/accounts
```

| 端点 | 用途 |
| --- | --- |
| `GET <accounts>?token=...&group_id=<id>` | 读取指定分组的账号与额度（新版，按实例绑定分组） |
| `GET <accounts>?token=...` | 旧版全局接口，仅用于未绑定分组的旧组件 |
| `GET <groups>?token=...` | 读取可选分组列表；`<groups>` 由 `<accounts>` 同源替换最后一段路径得到 |

客户端不会跟随重定向。

### `GET /widget/api/groups`

```json
{
  "generated_at": "2026-12-25T08:00:00+00:00",
  "groups": [
    { "id": 7, "name": "绘图月套餐", "platform": "openai", "sort_order": 1, "account_count": 2 },
    { "id": 20, "name": "GPT", "platform": "openai", "sort_order": 2, "account_count": 3 },
    { "id": 21, "name": "Grok", "platform": "grok", "sort_order": 3, "account_count": 2 }
  ]
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | number | 分组 ID，必须为正整数 |
| `name` | string | 分组名，缺失时显示 `分组 <id>` |
| `platform` | string? | 分组平台，可为空 |
| `sort_order` | number | 排序，客户端忽略（服务端已按此排序） |
| `account_count` | number? | 组内合格账号数，仅用于展示 |

只返回 `WIDGET_ALLOWED_GROUP_IDS` 白名单内且未删除、启用的分组。

### `GET /widget/api/accounts?group_id=<id>`

```json
{
  "generated_at": "2026-12-25T08:00:00+00:00",
  "group": { "id": 21, "name": "Grok", "platform": "grok" },
  "accounts": [
    {
      "id": 56,
      "name": "SuperGrok",
      "short": "SuperGrok",
      "platform": "grok",
      "type": "oauth",
      "status": "active",
      "schedulable": true,
      "last_used_at": "2026-12-25T07:40:00+00:00",
      "quota_snapshot_at": null,
      "h5": { "used_percent": null, "remaining_percent": null, "reset_at": null, "reset_in": null, "reset_after_seconds": null, "window_minutes": null, "stale": false },
      "d7": { "used_percent": null, "remaining_percent": null, "reset_at": null, "reset_in": null, "reset_after_seconds": null, "window_minutes": null, "stale": false },
      "billing_period": {
        "period_type": "weekly",
        "period_start": "2026-12-24T05:03:38.292505+00:00",
        "period_end": "2026-12-31T05:03:38.292505+00:00",
        "updated_at": "2026-12-25T06:31:12Z",
        "usage_percent": 4,
        "monthly_limit": 0,
        "monthly_used": 0
      },
      "limits": [
        { "kind": "requests", "model": "grok-4.6", "used": 0, "limit": 8300, "remaining": 8300, "observed_at": "2026-12-25T06:31:12Z" }
      ],
      "quota": {
        "available": true,
        "source": "extra_snapshot",
        "observed_at": "2026-12-25T06:31:12Z",
        "stale": false,
        "windows": [
          {
            "key": "weekly",
            "label": "7d",
            "used_percent": 4,
            "remaining_percent": 96,
            "reset_at": "2026-12-31T05:03:38.292505+00:00",
            "reset_in": "5天21小时",
            "window_minutes": 10080
          }
        ],
        "limits": [],
        "balances": [],
        "models": [],
        "unavailable_reason": null
      }
    }
  ]
}
```

- 响应必须带上 `group`，且 `group.id` 必须等于请求的 `group_id`；不一致时客户端按数据格式异常处理，不显示数据。
- 缺少 `accounts` 数组时同样按格式异常处理。
- 返回空数组是合法结果，客户端显示空态。
- 账号范围由服务端决定：绑定在允许分组下、未软删、启用且可调度的账号。客户端不再过滤账号，也不因缺额度字段而隐藏。

#### 账号字段

| 字段 | 说明 |
| --- | --- |
| `id` | 账号 ID，用于卡片展开状态；缺失时用 `name|short` |
| `name` | 完整账号名，展开后显示 |
| `short` | 卡片显示名；重名时客户端会追加账号名尾部并去重 |
| `platform` | 平台标识，如 `openai`、`grok`、`anthropic`、`kimi`、`zhipu`、`deepseek` |
| `type` | 账号类型，如 `oauth`、`apikey`、`setup-token`、`upstream`、`bedrock`、`service_account` |
| `status` / `schedulable` | 账号状态，服务端已过滤为 `active` 且可调度 |
| `last_used_at` | 最近使用时间，仅作参考 |
| `quota_snapshot_at` | 快照采集时间（ISO 8601） |
| `h5` / `d7` | 旧版窗口字段，见下 |
| `limits[]` | Grok 的请求 / Token 用量快照 |
| `billing_period` | Grok 账单周期 |
| `quota` | 新版统一额度对象，见下 |

#### 旧版窗口字段 `h5` / `d7`

```json
{
  "used_percent": 4.0,
  "remaining_percent": 96.0,
  "reset_at": "2026-12-31T05:03:38Z",
  "reset_in": "5天21小时",
  "reset_after_seconds": 502000,
  "window_minutes": 10080,
  "stale": false
}
```

- `used_percent`：已用百分比 0–100；缺失或快照过期时为 `null`，**不要**用 `0` 代替。
- `remaining_percent`：剩余百分比，随 `used_percent` 一起为 `null`。
- `reset_in`：获取时的剩余时长文本，仅作展示，不是实时倒计时。
- `stale`：数据已过期 / 超过重置时间仍无新值。
- `window_minutes`：该窗口的实际长度，客户端据此显示标签（例如 `43200` → `30 天`，`0` 或缺失 → 周期未知）。
- `reset_at`：重置时间（ISO 8601）。

`h5` / `d7` 只是历史字段名，不代表真实周期。

#### 新版统一额度 `quota`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `available` | boolean | 该账号是否存在可展示的额度信息 |
| `source` | string? | 数据来源，当前为 `extra_snapshot` |
| `observed_at` | string? | 快照时间（ISO 8601） |
| `stale` | boolean | 整份额度是否已过期（快照超过 15 分钟，或 reset 已过期且没有新快照） |
| `windows[]` | array | 额度窗口，见下 |
| `limits[]` | array | 请求 / Token 一类限额，结构同 Grok `limits` |
| `balances[]` | array | 余额，见下 |
| `models[]` | array | 预留，客户端目前不渲染 |
| `unavailable_reason` | string? | 不可用原因 |

窗口对象：

| 字段 | 说明 |
| --- | --- |
| `key` | 窗口标识：`5h`、`7d`、`7d_oi`、`weekly` 等 |
| `label` | 展示用短标签，如 `5h`、`7d`、`7d OI` |
| `used_percent` | 已用百分比 0–100；缺失为 `null` |
| `remaining_percent` | 剩余百分比；缺失为 `null` |
| `reset_at` | 重置时间（ISO 8601） |
| `reset_in` | 获取时的剩余时长文本 |
| `window_minutes` | 窗口长度（分钟） |

余额对象：

```json
{ "currency": "CNY", "balance": 12.5 }
```

`unavailable_reason` 取值：

| 值 | 含义 |
| --- | --- |
| `unsupported_account_type` | 该账号类型没有内置窗口额度（如 API Key、Upstream、Bedrock） |
| `no_snapshot` | 还没有额度快照（含 Gemini / Antigravity） |
| `snapshot_stale` | 预留 |
| `upstream_error` | 预留（当前阶段不产生） |

#### 客户端渲染规则

1. 优先使用旧 `h5` / `d7`（OpenAI、Grok 兼容路径）；旧字段缺失时用 `quota.windows` 中 `key=5h` / `7d` 的窗口兜底。
2. Grok 账号继续用 `billing_period` 与 `limits` 渲染，`quota` 中的 Grok 数据为等价补充。
3. Claude 等平台通过 `quota.windows` 显示多窗口：`5h`、`7d` 各占一行，`7d_oi` 显示在状态行。
4. `quota.stale=true` 或窗口 `used_percent=null` 时进度条不绘制，显示 `—` / 「待更新」。
5. `quota.available=false` 且 `unavailable_reason=unsupported_account_type` 时显示「无内置窗口额度」。
6. `quota.balances` 非空时在状态行显示余额，不伪造百分比。
7. 真实 `used_percent=0` 正常显示 `0%`。
8. 服务端未返回 `quota` 时，客户端按旧协议工作。

### 旧版 `GET /widget/api/accounts`（不带 `group_id`）

返回 `{"generated_at": "...", "accounts":[...]}`，没有 `group` 字段。旧服务端会跳过 `h5`、`d7` 都为空的账号，所以 Claude、CN 等只有 `quota` 的账号不会出现在这个接口里；新组件请使用分组接口。

该接口保留原有主动刷新逻辑：对 `codex_5h_used_percent > 0` 的账号调用 Sub2API 的 `/api/v1/admin/accounts/<id>/usage?source=active&force=true`，30 秒内不重复。`SUB2API_ADMIN_KEY` 为空时刷新请求会失败但不影响响应。迁移到分组接口后不会再触发该逻辑。

### 其他端点

- `GET /widget/api/usage`：用户 API Key 配额（`api_keys` 表），小组件不使用。
- `GET /healthz`：返回 `ok`，不经过 `/widget/api/` 前缀。
