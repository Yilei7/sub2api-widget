# 服务端中间层

`usage_api.py` 是一个只读的 Flask 服务，部署在 Sub2API 同机或内网，向小组件暴露：

- `GET /widget/api/groups`
- `GET /widget/api/accounts?group_id=<id>`（以及旧版无 `group_id` 的兼容接口）

它只读 Sub2API 的数据库和 `accounts.extra` 里已有的额度快照，不主动探测上游平台，也不写库。接口字段见 [`../docs/API.md`](../docs/API.md)。

## 文件

| 文件 | 说明 |
| --- | --- |
| `usage_api.py` | 生产服务端源码 |
| `test_usage_api.py` | 脱敏单元测试，不依赖数据库或网络 |

## 部署要求

- Python 3，依赖 Flask 与只读数据库访问（以实际源码为准）。
- 一个数据库只读账号（仅 `SELECT`）。
- 一个独立的 Widget Token，仅用于本服务；不要复用管理员 Key。
- 反向代理上的 HTTPS 证书，并把 `/widget/api/` 转发到本服务。

## 配置项

以 `usage_api.py` 中实际读取的环境变量为准，至少需要：

- 数据库连接（只读）
- `WIDGET_TOKEN`（Widget Token）
- `WIDGET_ALLOWED_GROUP_IDS`（允许查询的分组白名单，逗号分隔）

## 运行单元测试

```bash
python3 -m unittest -v test_usage_api.py
```

## 安全注意

- 不要把 `.env`、数据库密码、Token、管理员 Key 提交到仓库。
- 服务账号只授予 `SELECT`；连接参数保持只读。
- 用 Nginx 等反向代理限制访问来源与速率。
