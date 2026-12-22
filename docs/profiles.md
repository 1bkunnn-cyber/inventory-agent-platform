# 角色模型与租户提示词

先执行 `demo/V14__profiles.sql`。运行 `python ops/profile_smoke.py --base http://127.0.0.1:25173/api` 可使用本地演示账号创建两个独立测试租户并检查权限、并发版本与回滚。

## 模型路由

`MMS_AI_SYNTHETIC=true` 启用远端调用，仅用于合成数据。默认关闭，离线返回第一个候选。应用只接受 HTTPS 或本机 HTTP 模型端点。角色名为 planner、reviewer、procurement、inventory、inbound、consumption、policy、risk、review。规划复核使用 reviewer，采购复核使用 review。

每个角色可设置 `MMS_AI_<大写角色>_URL`、`_MODEL`、`_KEY`，备用配置在角色后增加 `BACKUP_`。例如：

```sh
MMS_AI_REVIEWER_URL=http://127.0.0.1:8080/v1/chat/completions
MMS_AI_REVIEWER_MODEL=local-qwen3
MMS_AI_REVIEWER_BACKUP_URL=http://127.0.0.1:8081/v1/chat/completions
MMS_AI_REVIEWER_BACKUP_MODEL=review-backup
```

各字段缺省时分别继承全局主备配置。端点变化时必须单独配置该端点的密钥，防止将全局密钥发送给其他服务。仅覆盖 MODEL 可以在同一端点切换模型。主备共用按用户统计的 MMS_AI_RPM 配额，单次请求超时 11 秒。调用失败或返回未授权候选时尝试备用，全部失败返回 fallback。复核输出只允许“充分”或“不足”，缺证据时只允许“不足”。网关在应用内映射到原有动作名。

## 管理接口

规划运行的 trace 中，模型选择步骤记录 model 和 promptRevision。成功时 model 对应最终选中的主模型或备用模型，失败时记录最后尝试的模型或 quota。离线规则不使用租户提示词，版本号为 0。查询历史时可依据租户、角色和版本号还原当次使用的附加说明。

路径前缀为 `/api/flow/studio/{tenant}/profiles`。每次请求都要求目标租户 ADMIN 身份。配置只公开模型名称。提示词以明文保留历史，禁止填入密钥和敏感业务数据。

| 方法 | 相对路径 | 行为 |
| --- | --- | --- |
| GET | 根路径 | 返回各角色 model、backup、revision、prompt |
| GET | /{role} | 按版本倒序列出 revision、prompt、actor、createdMs |
| POST | /{role} | 提交 prompt 和 expectedRevision，长度上限 800 |
| POST | /{role}/rollback | 提交 revision 和 expectedRevision，将指定版本内容复制为新版本 |

初始版本 0 表示无租户附加说明。写入时必须提供当前版本号，版本不匹配返回 409。回滚到 0 可恢复内置提示词。历史记录按租户和角色分开保存。每次选择读取当前版本，已有运行在两次选择之间可能读到新版本。调用方负责检查成员权限并只传递当前角色所需数据。模型选择不携带其他角色对话，也无法新增工具或改写业务参数。
