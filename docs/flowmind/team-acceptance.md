# FlowMind 3.0 采购协作验收

[运行时与故障演练](../team-runtime.md) · [专家规则与接口](procurement-agents.md) · [模型路由与版本](../profiles.md)

## 复现

Windows 在原本地环境执行以下命令。沿用现有 MySQL 配置，启动时迁移 V13、V14。已有 Compose 数据卷需要按顺序手动执行两个 SQL。角色覆盖可写入本地 logs/flowmind/models.env，只传给 material 容器。

```powershell
python demo/fetch-model.py
python demo/fetch-reviewer.py
./demo/start.ps1 -Verify -Monitor -LocalModel -IndependentReviewer
node demo/team.cjs
python ops/team_bench.py --base http://127.0.0.1:19999/api
./demo/stop.ps1
python ai/eval/reviewer_compare.py
python ai/eval/reviewer_compare.py --large
```

单独运行对照实验，避免同时加载三份模型。比较 15 条固定样例的旧提示、对齐提示、当前复核提示，分别记录正确放行、误放和无效响应。原始结果在 logs/llm/reviewer-*.json。这里独立测量模型判断，端到端另用 ai/eval/planning.py 验证证据、权限与复查逻辑。

## 演示与边界

管理员进入知识库，发布《采购制度》，正文为“采购申请须经主管审批，填写数量和预算”。在资源台账新增库存 4 件，进入 Studio 的采购协作，需求 10 件、单价 1 元、预算 6 元。无预占和在途时，应只生成 6 件草稿。将预算降到 5.99 元应要求人工核实。展开节点看模型、版本和消息，确认后仍需走采购审批。不要在共享库做故障注入。

本机 Qwen3 1.7B 负责调查与专家核验，4B Instruct 负责最终复核。4 个请求、并发 2 的单批合成数据中，通用动作提示导致全部转人工。改为局部事实一致性核验、中文枚举映射和独立规则拦截后，4 份草稿数量均正确，9.592 秒完成，记录 3688 tokens。提交 P95 46.8 ms，观察到草稿 P95 5483.8 ms，含轮询。样本很小，不能外推生产吞吐量或云端成本。

面试演示重点是区分三个保证。模型只选有限动作，服务端计算净量。租约过期可能重复推理，只有当前持有者能提交结果。确认阶段重新检查业务数据，避免重复生成单据。当前采购图按模板分支扩展，制度匹配依赖关键词，报价与预算来自输入，仍需人工核对制度与资金。
