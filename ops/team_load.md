# 采购团队离线 HTTP 压测

仅用于已启动的本机临时演示环境。先清空服务端主备及角色模型配置，确保没有外部推理路由。预检通过一次真实任务的返回值判断模式，无法阻止错误配置导致的首次外部调用。每轮使用 manager 演示账号创建独立租户、库存和制度，保留数据供排查，全程不确认订单。

Linux CI 使用 Python 3 和 requests。默认访问 http://127.0.0.1:25173/api，可用 --base 指定其他本机端口。

```sh
python -m pip install requests
timeout 180s python ops/team_load.py
# 单独执行扩容测试
python ops/team_load.py --count 1000 --stages 8,16,32,64 --timeout 900
```

默认 12 个业务请求，先 2 后 4 并发，150 秒后停止发新请求。在途 HTTP 读写可能延后退出，CI 外层 timeout 提供硬限制。最多 1000 个业务请求、64 个并发线程、8 个递增阶段、1800 秒。每阶段至少为每线程分配一次任务，剩余数量均分，余数优先分配给前面阶段。

每个业务请求首次提交后立即用同一键重放一次，运行中每 500 毫秒查询一次。检查重放 ID 相同、不同键 ID 唯一、专家返回 offline、令牌为零、状态为 WAITING_CONFIRMATION、采购资源匹配且缺口为 6。任一错误均阻止进入下一阶段并返回非零退出码。

JSON 中 http_total 包含初始化、单次预检、重放和轮询，各阶段单独统计 HTTP 尝试次数与每秒尝试数。drafts_per_second 只统计有效草稿。submit_ms 统计取得 ID 的首次提交耗时，end_to_end_ms 统计有效任务从提交到观察到终态的耗时，包含重放和轮询等待，均报告 P50、P95、P99。errors 按错误类型计数，DEADLINE 包含到期后未发出的任务。
