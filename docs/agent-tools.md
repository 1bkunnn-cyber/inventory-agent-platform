# 库存助手工具与验收

[InventoryTools](../material-management-system-app/mms-material-service/src/main/java/org/mms/ai/InventoryTools.java) 通过 AgentTools 接收可信登录主体。所有工具在只读事务运行，使用固定 SQL 和绑定参数。工具执行前再次检查角色和参数白名单。用户和模型均不能传入申请人、审批人、库存增量或 SQL。

| 示例 | 工具 | 权限与结果 |
| --- | --- | --- |
| 物资 #5 库存多少 | lookup | 登录用户可查单品库存、物资 ID 和预警线 |
| 调查工业路由器库存异常 | investigate | 主管可查账差、流水、关联单据、消息回执及告警 |
| 工业路由器补货建议 | replenish | 主管可查近 30 天出库统计及恢复至预警线以上的缺口 |
| 帮我申请 2 个温湿度传感器，用于实验室升级 | draft | 仅返回本人草稿，确认前无业务写入 |

## 如何核对证据

- material 的 id 指向 materials.id。离线规划按名称、编号或显式 ID 匹配单品。名称有歧义时请改用 #5 等明确 ID。上轮已选定单品后可追问“那需要补货吗？”。未识别的名称、无效数量和库存不足均不会生成可提交草稿。
- reconciliation 的 id 为物资 ID，expected 使用 stock_reconciliation 视图中的期初加流水，difference 等于当前系统库存减 expected。负值表示系统库存低于应存。只有实地盘点才能核实实物数量。
- movement 的 id 为流水 ID。按 ID 倒序最多列 5 条，sourceType 和 sourceId 指向入库或出库单，applicationId 指向关联领用申请。sourceMatches 检查同物资、来源和数量方向。stock_delivery.consumed_at 代表消息消费完成，未登记、待消费均可能是异步延迟。stock_alert 以相同流水 ID 记录告警快照，缺少告警不能直接判定消息丢失。
- missingMovement 的 id 为已通过的来源单据 ID。最多列 5 项。缺少迁移切换时间时，历史单据可能已经计入期初，不能直接补记。上述样本无法排除全部历史问题。
- replenishment 的 id 为物资 ID。数据库当前时间向前 30 天内，按负向 OUTBOUND 流水计算出库笔数、总件数和有出库的自然日数。库存不超过 50 时触发预警，thresholdGap 为 max(0, 51 − 当前库存)。期望余额与现存不一致时先盘点。缺交货周期、在途和完整历史需求，缺口不能直接用作采购订单数量。

## 申请提交边界

草稿仅包含 materialId、quantity、applyReason 和 urgency。数量为正整数，理由至多 500 字符，紧急程度限普通或紧急。Harness 负责验证确认人和草稿归属并展示内容，人工确认后才调用 ApplicationSubmission.submit，绑定登录主体和同一草稿的稳定请求键。重试使用原键，变更内容应另建草稿。提交时由原业务服务重新检查库存。申请待审期间不预占库存，只有通过审批才扣减。工具本身没有提交、审批和调账能力。

## 隔离验证

在 material-management-system-app 目录执行以下命令。

```powershell
mvn -pl mms-material-service -am "-Dtest=InventoryToolsTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

[五项 H2 测试](../material-management-system-app/mms-material-service/src/test/java/org/mms/ai/InventoryToolsTest.java) 覆盖示例语句、非法输入、身份越权、追问歧义、缺流水、回执、账差和 30 天统计窗口。确认授权、网络模型和实际投递链路需另外做集成验证。
