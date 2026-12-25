# AGENTS.md

给 AI Agent 的入口说明。

如果你被要求部署「Sub2API 限额小组件」的服务端：

1. 先读 [`docs/DEPLOY.md`](docs/DEPLOY.md) 第 10 节「服务器 Agent 执行手册」，按里面的顺序执行；
2. 接口字段有疑问查 [`docs/API.md`](docs/API.md)，服务端细节查 [`server/README.md`](server/README.md)；
3. 客户端是 Android 工程，部署服务端不需要构建它；
4. 缺少只有用户才知道的信息（数据库凭据、对外域名、允许的分组 ID）时先问用户，不要猜；
5. 不要修改 Sub2API 本体或数据库数据，不要复用管理员 Key，不要把任何 Token、密码写进仓库、日志或 Issue；
6. 不要把 `8099` 暴露到公网，不要调用会探测上游的接口。

完成后按 `docs/DEPLOY.md` 第 10.2 节第 9 步返回：接口地址、Widget Token、允许的分组与账号数、验证结果、部署位置和回滚方式。
