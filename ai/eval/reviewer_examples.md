# 审核示例检索

设置 MMS_AI_REVIEWER_FEW_SHOT=true 并重启物料服务即可启用。默认关闭。仅 approve 和 escalate 双选审核追加示例，单选拦截保持原约束。

Java 和 Python 共用 mms-material-service/src/main/resources/reviewer-examples.json。按顺序在问题和材料中匹配关键词，首个命中提供一组正反例，末项兜底。Java 会移除 PlanningLoop 固定结尾，修改其措辞须同步 ReviewerExamples.SUFFIX。数字 0 也可能命中编号或十位数，因此检索结果只作示例，不决定审核结论。

评测使用 aligned 提示词，在系统消息末尾追加 examples_for(goal, answer)。样例为独立合成数据，选择器不接收标签、不加载评测集、不拼入用户文本。改进时仅从开发集归纳错误类型，另造物品、数字和场景，再对比正负类命中数与无效输出。留出集只作最终验证，不回填样例。
