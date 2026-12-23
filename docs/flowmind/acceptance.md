# FlowMind 演示和验收

## 启动

沿用仓库 README 中的 JDK 21、Maven、Node、MySQL、Redis 和本地模型准备步骤。Windows 在仓库根目录用 PowerShell 7 执行。若需本地语义排序，先执行以下命令（Python 3.11）。

```powershell
py -3.11 -m venv logs/flowmind/venv
logs/flowmind/venv/Scripts/python.exe -m pip install -r ai/knowledge/requirements.txt
python demo/fetch-embedding.py
./demo/start.ps1 -Monitor -LocalModel
Invoke-RestMethod http://127.0.0.1:18765/health
```

确认 encoder 为 bge-small-zh。无模型可省略 -LocalModel，使用本地规则和哈希向量。启动脚本检查知识服务就绪。Compose 默认使用 pgvector 保存手册哈希向量，租户稿件在 MySQL 中按版本保存，按版本增量同步至租户索引。新建演示卷自动加载至 V18，当前升级流程见[分批履约说明](../flow-v18.md)。以下为历史 V12 环境操作。已存在的演示卷应先备份，在同一业务库按顺序应用 demo/V7__flow.sql、V8__harness.sql、V9__studio.sql、V10__workers.sql、V11__ledger.sql 和 V12__planning.sql。不要在业务数据库使用演示种子。

## 五分钟演示

1. 打开 http://127.0.0.1:15173/flow ，使用 manager 或 staff，演示密码 Demo2026!。选择示范中心，查看组织和资源。以员工身份提交领用，核对冻结量，撤销并刷新。换管理员审批另一张单，演示禁止自审。
2. 管理员进入 /knowledge 发布会议室投影报修指引。员工在 /studio 选择服务支持，描述投影故障，检查引用、模型模式、节点耗时和草稿。取消时没有建单，确认时生成待审工单。
3. 采购流程中输入资源和数量，核对缺口和在途提示。数量由用户指定，缺口仅供参考。回到业务页面审批和完成采购，核对资源总量。分析流程只读。
4. 在原库存助手中查询物资 #2 补货建议。低库存或账差会追加调查。检查流水证据与尝试记录。原库存待审核不冻结，新租户资源提交时冻结。两套政策分开检索。

[工作台截图](flow.png) · [知识库截图](knowledge.png) · [Studio 截图](studio.png)

## 复现

以下操作向隔离数据库写入数据，保留测试租户。先停止展示实例。模型强制验收期间临时调高跨实例每用户限额，默认值为 120。

```powershell
./demo/stop.ps1
$env:MMS_AI_RPM='600'
./demo/start.ps1 -Verify -Monitor -LocalModel
Remove-Item Env:MMS_AI_RPM
$base='http://127.0.0.1:19999/api'
python -m pip install requests
python ops/flow_smoke.py --base $base
python ops/studio_smoke.py --base $base
python ops/harness_smoke.py --base $base
python ops/flow_contention.py
python ops/planning_smoke.py --base $base --require-model
python ai/eval/planning.py --base $base --require-model
python ops/rag_smoke.py
. ./demo/env.ps1
$env:MMS_VERIFY='1'
python ops/worker_smoke.py --base $base --local-db
Remove-Item Env:MMS_VERIFY
node demo/flowmind.cjs
python ai/eval/run.py --base $base --interval 0.03 --require-model --output logs/flowmind/forced.json
python ai/eval/retrieval.py
$env:FLOW_ENCODER="$PWD/logs/flowmind/encoder"
logs/flowmind/venv/Scripts/python.exe ai/eval/retrieval.py
Remove-Item Env:FLOW_ENCODER
```

Harness 指定流水检查需要物资 #2 已有流水。CI 先运行 ops/smoke.py 准备。浏览器脚本使用 Edge，创建制度后生成并取消草稿。GitHub Actions 还会在静态发现和 Nacos 双实例故障恢复后分别运行 Studio 回归。

## 本地观测与限制

- 16 并发对同一资源发出 160 次冻结请求，容量 40，成功 40，冲突 120，实际冻结 40。单轮端到端 P95 为 101.9 ms，含冲突响应和 HTTP 建连。样本仅用于验证竞争下的一致性，不代表生产吞吐。
- 6 次并发确认同一草稿只生成 1 张单据。调离组织后旧记录不可重放。超时扫描的双实例测试使用 H2，旧记录无截止时间时不会被补算。
- 手册评测共 48 条标准查询、12 条口语改写、12 条无答案问题。哈希检索前两组首位命中 48 和 8，无答案返回候选 0。启用 BGE 后分别为 48、12 和 1。口语与无答案集合参与过主题词和约束规则调整，只能用于回归。检索命中不保证回答正确，未验证开放域或独立盲测集。
- Studio 支持按依赖并发执行、检查点与故障接管。模型和业务工具均有明确的授权范围。流程不会执行用户脚本，采购入账未对接供应商或财务。详见 [V12 的迁移与边界](v12.md)。
