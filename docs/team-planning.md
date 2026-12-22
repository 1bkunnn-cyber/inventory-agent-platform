# 团队任务规划

在 `/api/flow/studio/{tenant}/teams` 下，GET `/capabilities` 返回工具名、固定依赖和管理员标记。POST 到集合时传入唯一的 `requestKey`、目标说明 `goal` 和可选的 `scenario`。

| scenario | 额外输入 | 复核内容 |
| --- | --- | --- |
| DISCOVERY | 含物资目标时传 resourceId | 按关键词组合库存、领用、在途、审计和工单目标，审计要求管理员，未识别目标拒绝执行 |
| PURCHASE（默认） | resourceId、quantity、unitPriceCents、budgetCents | 净需求、在途、预算和采购制度 |
| INVENTORY_AUDIT | resourceId，限管理员 | 对照流水核验总量和预占，并汇总领用和在途 |
| TICKET_REVIEW | 无 | 当前用户可见的待审批、待分派、已分派和逾期工单，最多列出 20 个逾期编号 |

规划器从场景指定的目标工具逆向遍历依赖，同一证据只生成一次。末端 review 接收全部证据。管理员采购目标提及对账等关键词时，风险节点追加流水依赖。首次采购复核缺少制度且模型未降级时，调度器保留领用和已有流水结果，换查询词检索制度并刷新库存与在途，最多重规划一次。降级或再次缺证转人工复核。

只读任务使用规则计算，结果见最后一个 review 的 result.summary。账实不符或存在逾期工单时返回 NEEDS_REVIEW，否则返回 COMPLETED。只读场景不会生成草稿或接受确认。采购仍需人工确认，并在提交前锁定资源和复核数据。
