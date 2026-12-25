# 安全策略

## 报告问题

发现安全问题时请**不要**在公开 Issue 里贴出 Token、域名、服务器地址或复现用的真实账号数据。请通过 GitHub 的私密漏洞报告（Security → Advisories → Report a vulnerability）联系维护者。

## 设计约束

- 客户端只与自建中间层通信，不内置任何服务器地址、Token 或管理员 Key。
- 客户端拒绝明文 HTTP，不跟随重定向。
- Token 保存在应用私有 SharedPreferences，`allowBackup=false`，不进入系统备份。
- 服务端使用独立的只读 Widget Token，并只允许查询白名单分组；数据库连接设置为只读。
- 服务端适配器只读取 `accounts.extra` 白名单字段，不返回完整 `extra`。
- 额度刷新不主动探测上游平台；只有旧版无分组接口保留既有主动刷新逻辑，迁移后不再触发。

## 部署建议

- 使用 HTTPS，并在反向代理上限制请求速率与来源。
- 定期轮换 Widget Token；不要复用管理员 Key 或数据库密码。
- 不要把 `.env`、`keystore.properties`、签名文件或包含真实数据的日志提交到仓库。
