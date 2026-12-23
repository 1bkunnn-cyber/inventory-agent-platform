# FlowMind 多服务 MCP 网关

升级前停止旧物资服务写入，依次应用 `demo/V16__mcp.sql` 和 `demo/V17__routes.sql`。V17 把旧开关、熔断状态和审计记录迁到 carrier，重复执行会跳过已存在的记录。新服务默认关闭。

| 服务 | 允许的工具 | 物资服务地址变量 | Bearer 凭证变量 |
|---|---|---|---|
| carrier | shipping_quote | FLOW_MCP_ENDPOINT | FLOW_MCP_TOKEN |
| warehouse | stock_lookup | FLOW_MCP_WAREHOUSE_ENDPOINT | FLOW_MCP_WAREHOUSE_TOKEN |

地址为空时禁止启用。每次请求仅发送目标服务的凭证，凭证为空时省略 Authorization 请求头。远端要求认证时，需配置匹配的凭证。服务列表和审计接口不返回地址或凭证。

运维可通过物资服务的 `FLOW_MCP_ROUTES_JSON` 环境变量注册更多服务，重启物资服务后生效。下例中的 token 仅作示意，实际配置请通过密钥管理系统注入。

```json
[{"service":"tracking","endpoint":"https://tracking.example.org/mcp","tools":["parcel_lookup","parcel_eta"],"token":"example-only"}]
```

服务名须匹配 `[a-z][a-z0-9_-]{0,47}`，工具名须匹配 `[a-zA-Z0-9_.-]{1,128}`。每个服务至少注册一个工具，重复的服务名或工具名会导致启动失败。租户授权按服务名保存，更换服务主体或扩大工具范围时请使用新服务名并重新授权。

运维应只配置受信任的服务并限制出站网络，跨主机通信使用 HTTPS。客户端禁止重定向，租户无法指定目标地址。

所有接口均要求对应租户的 ADMIN 身份，路径前缀为 `/api/flow/studio/{tenant}/mcp`。

| 方法 | 相对路径 | 行为 |
|---|---|---|
| GET | /services | 返回数组，每项包含 service、tools（配置的工具名列表）、configured、enabled、failures、circuitOpen |
| POST | /services/{service}/enable 或 /services/{service}/disable | 设置该租户在指定服务上的开关，重置该服务的熔断计数 |
| POST | /services/{service}/discover | 查询该服务当前公布且通过校验的工具 |
| GET | 根路径 | 查询 carrier 的状态 |
| POST | /enable 或 /disable | 设置 carrier 开关并重置其熔断计数 |
| POST | /discover | 获取 carrier 允许使用的工具列表 |
| POST | /call | 按 name 路由到唯一服务，接收下方任一 JSON 对象，返回 content 文本列表和 isError |
| GET | /audit | 跨服务最近 50 条操作，包含 service（无法路由时为 ?），按 id 倒序 |

```json
{"name":"shipping_quote","arguments":{"query":"华东 3kg"}}
```

```json
{"name":"stock_lookup","arguments":{"query":"A001"}}
```

每次发现和调用都通过 Streamable HTTP POST 发起独立会话，依次发送 initialize、notifications/initialized、tools/list。调用时追加 tools/call。使用 2025-06-18 协议、单页 JSON 响应及 202 通知确认，不消费 SSE。服务端返回的会话标识只在当前操作内复用。每个 JSON 响应最多 64 KiB。

客户端只允许目标服务在运维配置中注册的工具，同时要求服务器声明 readOnlyHint 为 true 并提供字符串 query 字段。即使 internal_status 声明只读，客户端也会过滤它。只读标记无法保证远端实际行为。外发业务数据仅含管理员输入并去除首尾空白的 query，最长 256 个 UTF-16 代码单元。请勿输入敏感信息。响应仅提取文本用于展示。POST 操作记录租户、操作者、操作、结果和时间，省略查询内容和回复。

未授权或禁用返回 403，参数错误返回 400。连接超时为 2 秒，整个会话限时 3 秒。超时返回 504，上游或协议错误返回 502。同一租户在同一服务上连续失败 3 次后熔断 30 秒，期间返回 503。冷却后允许再次访问，成功清零，继续失败则重新熔断。开关切换使旧请求的计数更新失效，已发出的请求可能仍会完成。

单测见 McpClientTest。启动本地演示后可运行 `python ops/external_mcp_smoke.py`，脚本会创建临时演示租户。仅在可中断的 Compose 环境中使用 `--stop-carrier` 验证停机和恢复。
