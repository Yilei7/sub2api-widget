# 部署指南（服务端 + 手机端）

这份文档写给两类读者：自己动手部署的人，以及拿着仓库地址准备执行的 Agent。目标是把「只读中间层 + 反向代理」跑起来，并让手机小组件能读到分组和账号。

## 整体结构

```text
手机小组件 ──HTTPS──> Nginx（你的域名）
                         │ /widget/api/ 转发
                         ▼
                   widget-api 容器 / 进程（127.0.0.1:8099）
                         │ 只读 SELECT
                         ▼
                   Sub2API 的 Postgres（groups / account_groups / accounts）
```

组件只拿到账号名称、平台和额度快照，不会拿到完整 `extra`、数据库密码或管理员 Key。

## 开始前需要准备

| 信息 | 说明 | 谁提供 |
| --- | --- | --- |
| 服务器 | 能访问 Sub2API 数据库的 Linux 主机，推荐已有 Docker 的环境 | 用户 |
| 只读数据库连接串 | 例如 `postgresql://widget_ro:***@127.0.0.1:5432/sub2api` | 用户在数据库上新建只读账号 |
| Widget Token | 建议 `openssl rand -hex 24` 生成 | 用户或 Agent 生成后告诉用户 |
| 分组 ID | 要展示哪些分组，例如 `7,20,21` | 用户确认，可在库中查 |
| 域名与 HTTPS | 复用 Sub2API 已有域名和证书即可 | 用户已有 |
| 手机 | Android 8.0+，用来装 APK | 用户 |
| Sub2API 后端地址 | 默认 `http://127.0.0.1:8080`，同机部署一般不用改 | 可选 |

Agent 无法替用户决定的是：数据库凭据、暴露的域名、允许展示哪些分组、以及手机上的安装和填写。

## 1. 创建只读数据库账号

在 Sub2API 的 Postgres 上执行（库名、表前缀按实际环境调整）：

```sql
CREATE ROLE widget_ro LOGIN PASSWORD 'CHANGE_ME_STRONG_PASSWORD';
GRANT CONNECT ON DATABASE sub2api TO widget_ro;
GRANT USAGE ON SCHEMA public TO widget_ro;
GRANT SELECT ON groups, account_groups, accounts, api_keys TO widget_ro;
```

- `widget_ro` 只需要 `SELECT`；不要授予写权限。
- `api_keys` 只有 `/widget/api/usage` 用到，小组件本身不需要，但留着无妨。
- 检查分组 ID：

```sql
SELECT id, name, platform, status FROM groups WHERE deleted_at IS NULL ORDER BY id;
```

## 2. 配置环境变量

```bash
git clone https://github.com/Yilei7/sub2api-widget.git
cd sub2api-widget
cp server/.env.example server/.env
```

编辑 `server/.env`：

```dotenv
SUB2API_DSN=postgresql://widget_ro:CHANGE_ME_STRONG_PASSWORD@127.0.0.1:5432/sub2api
WIDGET_TOKEN=<openssl rand -hex 24 的输出>
SUB2API_BASE=http://127.0.0.1:8080
SUB2API_ADMIN_KEY=
WIDGET_ALLOWED_GROUP_IDS=7,20,21
```

说明：

- `WIDGET_ALLOWED_GROUP_IDS` 在开源源码里默认是空，等于不开放任何分组，必须显式配置。
- `SUB2API_ADMIN_KEY` 只影响旧版无分组接口，建议留空，避免手机轮询触发上游探测。
- `server/.env` 已被 `.gitignore` 忽略，不要提交。

## 3. 启动服务

### 方式 A：Docker Compose（推荐）

```bash
sudo docker compose up -d --build
```

只发布到 `127.0.0.1:8099`，不会直接暴露到公网。

```bash
sudo docker compose ps
sudo docker compose logs --tail=50 widget-api
```

### 方式 B：直接运行

```bash
cd server
pip install -r requirements.txt
set -a; . ./.env; set +a
gunicorn --bind 127.0.0.1:8099 --workers 2 --timeout 30 usage_api:app
```

生产环境请用 systemd / supervisor 之类的进程管理器守护。

## 4. 配置 Nginx

把 [`server/nginx.conf.example`](../server/nginx.conf.example) 里的 `location /widget/api/` 加到已有的 Sub2API HTTPS 站点里，检查后重载：

```bash
sudo nginx -t && sudo systemctl reload nginx
```

只新增这一条 `location`，不要改动 Sub2API 自己的转发规则。修改前先备份配置。

## 5. 验证接口

不需要动手机，先用 curl 验证：

```bash
BASE=https://your-domain.example/widget/api
TOKEN=<WIDGET_TOKEN>

curl -s "$BASE/groups?token=$TOKEN" | python3 -m json.tool | head -30
curl -s "$BASE/accounts?group_id=21&token=$TOKEN" | python3 -m json.tool | head -40
```

预期：

- `groups` 只返回 `WIDGET_ALLOWED_GROUP_IDS` 里的分组，`account_count` 不为负；
- `accounts?group_id=...` 返回的 `group.id` 与请求一致，`accounts` 数组包含组内合格账号，每个账号有 `h5`/`d7` 及 `quota`；
- 错误 Token 返回 `401`；未配置的白名单分组返回 `404`。

之后再用错误 Token 测一次，确认鉴权生效；并确认服务日志和响应里没有完整 `extra`。

## 6. 手机端

1. 安装 APK：到 [Releases](https://github.com/Yilei7/sub2api-widget/releases/latest) 下载最新安装包。
2. 打开 App，填写：
   - 接口地址：`https://your-domain.example/widget/api/accounts`
   - Widget Token：与 `server/.env` 中 `WIDGET_TOKEN` 一致
3. 保存并刷新，确认「最近一次成功数据」出现账号。
4. 长按桌面空白处，把「限额小组件」拖到桌面，选择要展示的分组和外观。

当前 Releases 里的包使用公开的 debug 签名密钥，可以直接安装。如果以后换成正式签名，覆盖安装前需要先卸载旧版。

## 7. 验收清单

- [ ] `curl` 分组接口返回 200，账号数与预期一致；
- [ ] 桌面组件显示该分组的全部账号，无「鉴权失败」「数据格式异常」；
- [ ] 5h / 7d 数值与接口返回一致，缺失值显示 `—` 而不是 `0%`；
- [ ] 点刷新按钮只刷新当前实例的分组；
- [ ] 断网时保留上次成功快照，恢复后能继续刷新；
- [ ] 切换分组后组件标题和内容一起更新。

## 8. 常见问题

| 现象 | 排查 |
| --- | --- |
| `groups` 返回空数组 | `WIDGET_ALLOWED_GROUP_IDS` 没配或配错 |
| `accounts?group_id=...` 返回 404 | 分组不在白名单，或分组已删除 / 未启用 |
| 手机显示「鉴权失败」 | App 里的 Token 与服务端 `WIDGET_TOKEN` 不一致，检查首尾空格 |
| 手机显示「接口地址需为 https:// 开头」 | 客户端只接受 HTTPS |
| 502 / 504 | 中间层没启动、端口不是 8099，或 Nginx 代理地址写错 |
| 显示「暂无用量数据」 | 该账号类型暂无快照，或 `extra` 里没有对应白名单字段；这是预期行为，不会补 0 |
| 全组账号都显示「待更新」 | 快照时间超过 15 分钟，等 Sub2API 下次采集，或检查快照时间字段是否正确 |

## 9. 回滚

- 只回滚中间层：恢复旧的 `server/usage_api.py` 或旧镜像，重启 `widget-api`。
- 撤销反向代理：删除新增的 `location /widget/api/`，`nginx -t` 后重载。
- 整个过程不需要修改 Sub2API 本体或数据库数据。

## 10. 给 Agent 的执行提示

可以自动完成：拉取仓库、检查依赖、生成 `server/.env` 模板、启动服务、写 Nginx location、跑 curl 验证、把结果汇报给用户。

必须先向用户确认或索要：数据库只读账号与密码、允许展示的分组 ID、对外域名与证书环境、是否允许修改 Nginx 配置并重载。

不要做：用管理员 Key 替代 Widget Token、把数据库连接或 Token 写进仓库、调用上游探测接口、修改 Sub2API 数据表、扫描或改动无关服务。
