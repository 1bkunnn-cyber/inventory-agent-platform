# FlowMind 5 · 反馈规划与插件运行时

## 演示路径

在 Studio 调查里选择仅一步的预算。离线环境中新建没有制度文档的租户，添加库存，连续两次查询“查询库存和差旅制度”。首次选制度，返回空。第二次规划利用同类目标的首次取证历史，把有限步数给库存。轨迹显示推荐依据。两次均应转人工，因为制度仍然缺失。发布新制度会改变权限摘要，原统计不再参与。真实模型在冷启动时有权选择不同工具。

[反馈规划算法与消融](../../material-management-system-app/docs/planning-feedback.md) · [插件接口与权限](../../material-management-system-app/docs/agent-runtime.md)

公共模块只接收能力、依赖、授权和处理器。库存与工单共用编译器。可在智能体协作选择按目标组合查询，输入“核查库存和工单积压”，查看跨插件依赖。插件是受信任 Java 代码，注册需要部署，执行结果隔离和持久化仍由业务宿主承担。

## 复核实验

在 Windows 仓库根目录，先停止演示再运行实验。复用本地 1.7B Q4，每次只启动一个推理槽，两个 CPU 线程。

```powershell
./demo/stop.ps1
python ai/eval/reviewer_compare.py --retrieval
./demo/start.ps1 -Verify -LocalModel
python ops/planning_smoke.py --base http://127.0.0.1:19999/api --require-model
python ai/eval/planning.py --base http://127.0.0.1:19999/api --require-model
./demo/stop.ps1
```

24 条合成挑战样例各有 12 条正反例，同一条问题配完整和缺失或错误材料。短提示在观察前两组结果后追加，属探索性比较。模型独立判定如下。

| 方法 | 正例放行 | 误放 | 总 tokens |
|---|---:|---:|---:|
| 对齐提示 | 4 | 3 | 3237 |
| 动态检索示例 | 4 | 1 | 3870 |
| 短提示 | 10 | 6 | 2234 |

短提示只用于 Java 已核实的事实，模型反对时保留二次读取。事实不足直接交人工，不消耗复核推理。其余需模型判断的材料使用对齐提示，可选择[动态示例](../../ai/eval/reviewer_examples.md)。动态示例默认关闭，额外开销和较低正例放行率限制了适用范围。

端到端 11 例在独立测试租户验证。上一版 6/7 正例放行、0/4 误放、36 次调用、5339 tokens。本次 7/7 正例放行、0/4 误放、32 次调用、4597 tokens，其中 3 次由守卫复查通过。包含提示词、规划排序和调用跳过的共同影响。数据来自单轮小样本，不代表真实线上准确率。

## 参考

- [DSPy](https://github.com/stanfordnlp/dspy) 的指令与示例优化启发了本地对照实验。
- [LangGraph](https://github.com/langchain-ai/langgraph) 的持久化执行用于对照恢复边界。
- [Semantic Kernel](https://github.com/microsoft/semantic-kernel) 的插件和工具组织方式用于对照公共运行时设计。

本轮没有引入上述框架依赖或训练权重。
