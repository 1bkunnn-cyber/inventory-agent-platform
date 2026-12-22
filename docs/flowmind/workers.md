# Studio 异步执行与接管

应用 MySQL 8 的 `demo/V9__*.sql` 和 `demo/V10__workers.sql` 后，每个 material 实例自动轮询队列。每个实例最多同时执行两个异步任务，默认每 500 毫秒尝试领取一次，配置项为 `studio.worker.poll-ms`。

向 `/api/flow/studio/{tenant}/runs?async=true` 发送 POST，沿用同步请求体。例如：

```json
{"requestKey":"analysis-001","workflowId":"analysis","message":"查看运营概况"}
```

首次响应为 HTTP 200，包含任务 id、QUEUED、attempt 0 和空 steps。通过 GET `/api/flow/studio/{tenant}/runs/{id}` 查看进度。领取后状态为 RUNNING，worker 标识进程，attempt 是领取次数。每步记录所属批次 wave、attempt 和耗时。任务可进入 COMPLETED、FAILED、NEEDS_REVIEW 或 WAITING_CONFIRMATION。每个流程最多配置一个 investigate 节点，使用四步调查预算。未通过复核时停止后续批次，不生成草稿。只有提交人可用原确认或取消接口处理草稿。省略 async 沿用同步执行。两种模式共享请求键，同一键和相同输入返回已保存的记录。

提交时固定流程版本和节点。执行时按依赖分批，同批节点读取相同的上批结果，使用 Java 21 虚拟线程并发运行，整批成功后按拓扑顺序合并。诊断所需的资源、单据节点应明确列为依赖。草稿始终最后生成。业务数据在节点执行时读取，各批次之间可能变化。任何租户知识库修订、角色或组织变化都会使旧权限范围失效，历史记录、重放、确认和恢复均受此限制。升级前缺少版本摘要的旧任务也不可继续使用。

领取使用 MySQL 行锁和 SKIP LOCKED，租约为 45 秒，每次提交批次时续期。执行中每 15 秒续约一次，独立心跳最多续约十次。保存必须同时匹配任务、实例、领取序号和未过期租约。进度和检查点在同一事务写入，结束时删除队列行。过期后其他实例可接手，未提交的节点可能重复执行，包括模型调用。勿将直接写单等有副作用的操作放入节点。临时失败分别等待两秒、四秒再试，最多执行三次，HTTP 4xx 直接失败。120 秒单次领取预算在批次开始时检查，无法强制中断运行中的调用。超过租期的整批结果会丢弃。

## 验证

仅在隔离演示环境运行。以下命令会创建合成租户和测试任务。

- 单副本 Compose 使用 `python ops/worker_smoke.py`。脚本注入已过期的检查点，检查重领、幂等、错误状态和队列清理。
- 本机演示库增加 `--local-db`，使用 demo/db.py 的数据库选择与凭据。可通过 `--base` 指定本机 API 地址。
- 两个 material 副本均健康的 Nacos Compose 环境使用 `python ops/worker_smoke.py --pause-replica`。该模式会独占锁定 flow_resource 表并暂停容器，先让首个副本完成第一批，再暂停它并释放表锁。备用副本在租约到期后接手，检查两步的 attempt 分别为 1 和 2。恢复原副本后再次比对最终记录。请勿与其他演示或压测并行运行。

提交人可以对 QUEUED、RUNNING 或 WAITING_CONFIRMATION 调用 POST /api/flow/studio/{tenant}/runs/{id}/cancel。服务按队列表、执行表顺序加锁，在同一事务中撤销租约和保存 CANCELLED。重复取消返回同一结果。已开始的模型调用可能继续运行并消耗额度，迟到的结果无法覆盖取消状态。lastFailure 包含分类、尝试次数和重试间隔，恢复后保留最近一次故障。
