# FlowMind 外部运费查询

运维先应用 `demo/V16__mcp.sql`，再给物资服务设置 `FLOW_MCP_ENDPOINT`。本机示例为 `http://127.0.0.1:18779/mcp`，Compose 内为 `http://carrier:18779/mcp`。留空时禁止启用。运维应只配置受信任的服务并限制出站网络，跨主机通信使用 HTTPS。客户端禁止重定向，租户无法指定目标地址。

所有接口均要求对应租户的 ADMIN 身份，路径前缀为 `/api/flow/studio/{tenant}/mcp`。

| 方法 | 相对路径 | 行为 |
|---|---|---|
| GET | 根路径 | 查询 configured、enabled、failures、circuitOpen |
| POST | /enable 或 /disable | 设置租户开关并重置熔断计数，默认关闭 |
| POST | /discover | 获取允许使用的工具列表 |
| POST | /call | 接收下方 JSON，返回 content 文本列表和 isError |
| GET | /audit | 最近 50 条操作，按 id 倒序 |

```json
{"name":"shipping_quote","arguments":{"query":"华东 3kg"}}
```

每次发现和调用都通过 Streamable HTTP POST 发起独立会话，依次发送 initialize、notifications/initialized、tools/list。调用时追加 tools/call。使用 2025-06-18 协议、单页 JSON 响应及 202 通知确认，不消费 SSE。服务端返回的会话标识只在当前操作内复用。每个 JSON 响应最多 64 KiB。

客户端只允许 shipping_quote，同时要求服务器声明 readOnlyHint 为 true 并提供字符串 query 字段。即使 internal_status 声明只读，客户端也会过滤它。只读标记无法保证远端实际行为。外发业务数据仅含管理员输入并去除首尾空白的 query，最长 256 个 UTF-16 代码单元。请勿输入敏感信息。响应仅提取文本用于展示。POST 操作记录租户、操作者、操作、结果和时间，省略查询内容和回复。

未授权或禁用返回 403，参数错误返回 400。连接超时为 2 秒，整个会话限时 3 秒。超时返回 504，上游或协议错误返回 502。租户连续失败 3 次后熔断 30 秒，期间返回 503。冷却后允许再次访问，成功清零，继续失败则重新熔断。开关切换使旧请求的计数更新失效，已发出的请求可能仍会完成。

单测见 McpClientTest。启动本地演示后可运行 `python ops/external_mcp_smoke.py`，脚本会创建临时演示租户。仅在可中断的 Compose 环境中使用 `--stop-carrier` 验证停机和恢复。
