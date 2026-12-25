# 部署指南（服务端 + 手机端）

这份文档写给两类读者：自己动手部署的人，以及拿着仓库地址准备执行的服务器 Agent。目标是把「只读中间层 + 反向代理」跑起来，并让手机小组件能读到分组和账号。

> 如果你是 AI Agent，直接跳到 [第 10 节：服务器 Agent 执行手册](#10-服务器-agent-执行手册)，那里有完整的执行顺序、验收命令和禁止事项。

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

## 10. 服务器 Agent 执行手册

这一节是自包含的：把仓库链接和服务器访问权限交给 Agent，Agent 按下面的顺序执行即可。缺少只有用户才知道的信息时先问，不要猜。

### 10.1 开始前需要向用户确认或索要

| 信息 | 缺失时怎么办 |
| --- | --- |
| 服务器 shell 权限（最好有 sudo）和部署目录（默认 `/opt/sub2api-widget`） | 询问 |
| Sub2API 的 Postgres 位置：同机还是容器、是否已有只读角色 | 能连库就新建只读角色；不能就连同现有只读 DSN 一起问用户 |
| 对外域名（复用现有 HTTPS 站点的域名） | 询问 |
| 允许展示的分组 ID | 先把库里的分组列给用户选，不要默认放全部 |
| 是否允许在现有 Nginx 里新增一段 `location` 并重载 | 明确同意后再改，改前备份 |
| 是否需要兼容旧版无 `group_id` 接口 | 默认不需要：`SUB2API_ADMIN_KEY` 留空 |

### 10.2 执行步骤

**第 1 步：前置检查**

```bash
docker --version && sudo docker compose version
sudo nginx -v
git --version
curl --version | head -1
```

没有 Docker 也可以改用第 3 节方式 B（Python venv + gunicorn），后面的配置、Nginx、验证步骤不变。

**第 2 步：拉取仓库**

```bash
sudo git clone https://github.com/Yilei7/sub2api-widget.git /opt/sub2api-widget
cd /opt/sub2api-widget
```

只需要仓库本身，Android 客户端不需要在服务器上构建。

**第 3 步：找到数据库并确认表结构**

```bash
sudo docker ps --format '{{.Names}}\t{{.Image}}\t{{.Ports}}' | grep -iE 'postgres|sub2api'
```

进入 Postgres 容器（容器名、库名按实际环境替换）：

```bash
sudo docker exec -it <pg容器名> psql -U postgres -d sub2api
```

在 psql 里确认表存在且字段齐全：

```sql
\dt groups
SELECT column_name FROM information_schema.columns
WHERE table_name = 'accounts'
  AND column_name IN ('id','name','platform','type','status','schedulable','deleted_at','extra','last_used_at')
ORDER BY column_name;
```

`groups`、`account_groups`、`accounts` 三张表必须存在；`accounts` 至少要有 `id, name, platform, type, status, schedulable, deleted_at, extra, last_used_at`。缺字段说明 Sub2API 版本不同，先回报用户，不要改表。

**第 4 步：新建只读角色并列出分组**

```sql
CREATE ROLE widget_ro LOGIN PASSWORD '<强密码>';
GRANT CONNECT ON DATABASE sub2api TO widget_ro;
GRANT USAGE ON SCHEMA public TO widget_ro;
GRANT SELECT ON groups, account_groups, accounts, api_keys TO widget_ro;

SELECT id, name, platform, status FROM groups
WHERE deleted_at IS NULL ORDER BY id;
```

把分组列表发给用户确认哪些允许展示。顺便确认账号的平台分布：

```sql
SELECT platform, type, count(*) FROM accounts
WHERE deleted_at IS NULL GROUP BY 1, 2 ORDER BY 1, 2;
```

**第 5 步：写 `server/.env`**

```bash
cp server/.env.example server/.env
chmod 600 server/.env
TOKEN=$(openssl rand -hex 24)
echo "$TOKEN"   # 稍后要返回给用户
```

编辑 `server/.env`：

```dotenv
SUB2API_DSN=postgresql://widget_ro:<密码>@<数据库主机>:5432/sub2api
WIDGET_TOKEN=<上面生成的 TOKEN>
WIDGET_ALLOWED_GROUP_IDS=<用户确认的分组 ID，逗号分隔>
SUB2API_BASE=http://127.0.0.1:8080
SUB2API_ADMIN_KEY=
```

`<数据库主机>` 的填法：

- Postgres 端口已映射到宿主机 `127.0.0.1:5432`：用 `host.docker.internal`（`docker-compose.yml` 里已加 `host-gateway` 映射，Linux 可用）；
- Postgres 只在某个 Docker 网络里、没有映射端口：让 `widget-api` 加入那个网络后再用容器名，例如改 `docker-compose.yml`：

```yaml
services:
  widget-api:
    networks:
      - default
      - sub2api
networks:
  sub2api:
    external: true
    name: <用 docker inspect <pg容器> 查到的网络名>
```

然后 DSN 的 host 写 Postgres 容器名。

注意：分组接口不调用 Sub2API 后端，`SUB2API_BASE` 只影响旧版无分组接口的主动刷新；保持 `SUB2API_ADMIN_KEY` 为空即可避免组件刷新触发上游探测。

**第 6 步：启动中间层**

```bash
sudo docker compose up -d --build
sudo docker compose ps
sudo docker compose logs --tail=30 widget-api
curl -sS http://127.0.0.1:8099/healthz   # 期望输出 ok
```

如果改用 Python 方式：

```bash
cd server
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt
set -a; . ./.env; set +a
gunicorn --bind 127.0.0.1:8099 --workers 2 --timeout 30 usage_api:app
```

**第 7 步：加 Nginx 转发**

1. 定位现有站点配置：`sudo nginx -T 2>/dev/null | grep -n 'server_name'`，或查看 `/etc/nginx/conf.d/`、`/etc/nginx/sites-enabled/`。
2. 备份：`sudo cp <站点配置文件> <站点配置文件>.bak-$(date +%s)`。
3. 在该域名的 HTTPS `server { ... }` 里加入 `server/nginx.conf.example` 中的 `location /widget/api/` 段。
4. `sudo nginx -t && sudo systemctl reload nginx`（或 `sudo nginx -s reload`）。

只新增这一段 location，不要改 Sub2API 自己的转发规则。

**第 8 步：接口验证（必须在服务器上跑通）**

```bash
BASE=https://<域名>/widget/api
TOKEN=<WIDGET_TOKEN 实际值>

curl -sS -o /tmp/groups.json -w '%{http_code}\n' "$BASE/groups?token=$TOKEN"
python3 -m json.tool /tmp/groups.json | head -40
curl -sS -o /tmp/accounts.json -w '%{http_code}\n' "$BASE/accounts?group_id=<第一个分组ID>&token=$TOKEN"
python3 -m json.tool /tmp/accounts.json | head -60
```

逐项确认：

- `/groups` 返回 `200`，分组数与白名单一致，每个 `id` 都在白名单里；
- `/accounts?group_id=...` 返回 `200`，`group.id` 等于请求的 `group_id`，`accounts` 里有账号（空数组也可能是合法的）；
- 错误 Token 返回 `401`：

```bash
curl -s -o /dev/null -w '%{http_code}\n' "$BASE/groups?token=wrong"
```

- 白名单外的分组返回 `404`（如果 `1` 在白名单里，换一个不在白名单的 ID）：

```bash
curl -s -o /dev/null -w '%{http_code}\n' "$BASE/accounts?group_id=1&token=$TOKEN"
```

- 响应里不能出现完整 `extra`（把下面脚本存成文件或在服务器上用 `python3 - <<'EOF'` 执行）：

```python
import json
d = json.load(open('/tmp/accounts.json'))
print('group_id', d.get('group', {}).get('id'))
print('accounts', len(d.get('accounts', [])))
print('no_extra', all('extra' not in a for a in d.get('accounts', [])))
print('with_quota', sum(1 for a in d.get('accounts', []) if a.get('quota')))
```

- `ss -ltnp | grep 8099` 只能看到 `127.0.0.1:8099`，不能是 `0.0.0.0`。

**第 9 步：把结果返回给用户**

返回这几项，不要多也不要少：

```text
接口地址：https://<域名>/widget/api/accounts
Widget Token：<TOKEN>
允许分组：<ID 名称（账号数）>...
验证结果：groups 200 / accounts 200（N 个账号）/ 错 Token 401 / 非白名单分组 404 / 响应不含 extra
部署位置与重启命令：...
回滚方式：删除新增的 nginx location 并 reload；docker compose down
```

提醒用户：在 App 里填「接口地址（accounts 地址）」和「Widget Token」，然后长按桌面添加组件并选择分组。

### 10.3 禁止事项

- 不要修改 Sub2API 本体、数据库数据、账号状态或任何与本次无关的服务。
- 不要使用管理员 Key 充当 Widget Token，不要在客户端或仓库里写任何 Token、密码、DSN。
- 不要把 `8099` 暴露到公网；只让 Nginx 通过 `127.0.0.1:8099` 访问。
- 不要调用 `/api/v1/admin/accounts/<id>/usage` 之类会探测上游的接口；保持 `SUB2API_ADMIN_KEY` 为空。
- 不要执行 `git add`、`git commit`、`git push` 修改仓库；`server/.env` 必须保持未跟踪。
- 不要动 Nginx 认证、TLS、反代的其他 location；改前备份，`nginx -t` 通过才 reload。

### 10.4 常见异常处理

| 现象 | 处理 |
| --- | --- |
| `docker compose` 构建时 pip 超时 / 失败 | 重试，或临时使用 PyPI 镜像；确认服务器能访问 `pypi.org` |
| `psycopg2.OperationalError: could not connect` | DSN host 在容器里不可达：按第 5 步改成 `host.docker.internal` 或加入同一 Docker 网络；再检查端口、库名、密码、pg_hba |
| `password authentication failed` | 角色密码写错或角色不存在，重新执行第 4 步 |
| `permission denied for table ...` | 缺 `GRANT SELECT ON ...`，重新授权 |
| `/groups` 返回空数组 | `WIDGET_ALLOWED_GROUP_IDS` 为空，或分组已删除 / 未启用 |
| `/accounts` 返回 404 | 分组不在白名单或不存在 |
| 公网访问 502 / 504 | 中间层没启动、端口不是 8099、Nginx `proxy_pass` 的 `/api/` 被写掉了 |
| 手机显示鉴权失败 | App 里 Token 与服务端 `WIDGET_TOKEN` 不一致，检查空格和换行 |
| 所有账号都是「暂无用量数据」 | 账号类型暂无快照（如 Gemini、API Key），或 `accounts.extra` 字段名不匹配；不是部署错误，把平台分布和样例返回给用户确认 |
| 服务器上 curl 成功、手机失败 | 手机访问不到该域名（内网限制、证书不受信任），改用公网 HTTPS 域名 |
