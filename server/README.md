# 服务端中间层

`usage_api.py` 是一个只读的 Flask 服务，部署在 Sub2API 同机或内网，向小组件暴露：

| Flask 路由 | 反向代理后的对外地址 | 说明 |
| --- | --- | --- |
| `GET /api/groups` | `/widget/api/groups` | 返回允许查询的分组列表 |
| `GET /api/accounts?group_id=<id>` | `/widget/api/accounts?group_id=<id>` | 返回分组及组内账号额度 |
| `GET /api/accounts` | `/widget/api/accounts` | 旧版全局接口，保留兼容 |
| `GET /api/usage` | `/widget/api/usage` | 用户 API Key 配额（小组件不使用） |
| `GET /healthz` | — | 健康检查 |

客户端配置的地址是 `https://<域名>/widget/api/accounts`，由反向代理转发到 Flask 的 `/api/accounts`。接口字段见 [`../docs/API.md`](../docs/API.md)。

服务只读 Sub2API 的数据库和 `accounts.extra` 里已有的额度快照，不主动探测上游平台，也不写库；只有旧版无 `group_id` 接口保留了原有的主动刷新逻辑。

完整的部署步骤（数据库只读账号、Docker Compose、Nginx、验收与回滚）见 [`../docs/DEPLOY.md`](../docs/DEPLOY.md)。快速启动：

```bash
cp server/.env.example server/.env   # 填写 DSN、Token 与分组白名单
sudo docker compose up -d --build
```

再把 [`nginx.conf.example`](nginx.conf.example) 里的 location 加到现有 HTTPS 站点即可。

## 文件

| 文件 | 说明 |
| --- | --- |
| `usage_api.py` | 生产服务端源码 |
| `test_usage_api.py` | 脱敏单元测试，不依赖数据库或网络 |
| `requirements.txt` | 运行依赖 |
| `.env.example` | 环境变量样例 |

## 环境变量

| 变量 | 必填 | 说明 |
| --- | --- | --- |
| `SUB2API_DSN` | 是 | 只读数据库连接串 |
| `WIDGET_TOKEN` | 是 | 小组件专用的只读 Token；留空时所有接口返回 401 |
| `WIDGET_ALLOWED_GROUP_IDS` | 是 | 允许查询的分组 ID，逗号分隔；**开源版默认空，表示不开放任何分组** |
| `SUB2API_BASE` | 否 | Sub2API 后端地址，默认 `http://127.0.0.1:8080` |
| `SUB2API_ADMIN_KEY` | 否 | 仅旧版无分组接口的主动刷新使用，可留空 |

环境变量可通过 `.env` 或容器环境注入；`server/.env` 已在 `.gitignore` 中。

## 本地运行

```bash
pip install -r requirements.txt
export SUB2API_DSN=postgresql://widget_ro:CHANGE_ME@127.0.0.1:5432/sub2api
export WIDGET_TOKEN=CHANGE_ME
export WIDGET_ALLOWED_GROUP_IDS=7,20,21
python3 usage_api.py
```

默认监听 `127.0.0.1:8099`，容器或进程管理器负责守护和暴露端口。

## 反向代理

Nginx 示例（把 `/widget/api/` 转发到中间层并在内网取数据）：

```nginx
location /widget/api/ {
    proxy_pass http://127.0.0.1:8099/api/;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_read_timeout 20s;
}
```

HTTPS 由反向代理终止。客户端拒绝明文 HTTP，也会拒绝重定向。

## 运行单元测试

```bash
python3 -m unittest -v test_usage_api.py
```

测试只调用纯函数，不需要数据库、Flask 服务实例或网络连接。

## 账号类型支持

| 平台 / 类型 | 展示内容 |
| --- | --- |
| OpenAI OAuth | `codex_5h_*` / `codex_7d_*` 窗口 |
| Anthropic OAuth / Setup Token | `session_window_utilization`（5h）、`passive_usage_7d_*`（7d）、`passive_usage_7d_oi_*`（7d OI） |
| Grok OAuth | `grok_billing_snapshot` 周期额度 + `grok_usage_snapshot` 请求 / Token 快照 |
| Kimi / 智谱 / DeepSeek | `*_5h_*`、`*_weekly_*` 窗口，以及 `*_balance*` 余额 |
| API Key / Upstream / Bedrock / Service Account | `unsupported_account_type`，不伪造 0% |
| Gemini / Antigravity | `no_snapshot`（当前阶段不查询上游） |

适配器只读取白名单字段，响应里不会返回完整 `extra`。

## 安全注意

- 不要把 `.env`、数据库密码、Token、管理员 Key 提交到仓库。
- 服务账号只授予 `SELECT`；连接参数保持只读。
- 用 Nginx 等反向代理限制访问来源与速率。
- 如果从旧版全局接口迁移到分组接口，建议把 `SUB2API_ADMIN_KEY` 留空，避免组件刷新触发上游探测。
