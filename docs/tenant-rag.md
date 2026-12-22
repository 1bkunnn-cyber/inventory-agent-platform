# FlowMind 租户知识检索

业务库 fm_definition 保存文档历史。每次检索前，应用校验成员身份，向内部知识服务提交租户、管理员标志、查询及最新 ID 和版本清单。服务返回缺少的版本后，应用才读取相应正文。第一次检索需建立索引，耗时随文档量增长。后续请求的清单大小仍随文档数增长。

每次修改权限也要增加版本。删除会发布带 deleted 标志的新版本。下次检索同步时，索引在单个事务内移除旧分块、记录删除版本，拒绝旧版本覆盖。历史正文仍在业务库。版本校验和召回使用同一数据库快照，版本不匹配时不会提供旧结果。知识服务信任业务端提交的身份信息，只能部署在可信内网，禁止对外发布 18765。

本地执行 `python ai/knowledge/search.py`，默认 SQLite 文件位于用户目录下的 `.flowmind/knowledge.sqlite3`，可以用 FLOW_INDEX_PATH 指定文件。不同业务数据库使用独立索引。恢复旧备份或清空业务库后需用新的空索引重建。SQLite 逐个扫描可见向量，适合小规模演示。

Compose 使用 KNOWLEDGE_DSN 和 PGPASSWORD 连接 pgvector。在 SQL 中按租户和权限筛选，再按余弦距离精确检索前 64 个分块。两种后端都用候选集词频、标题匹配和向量相似度重排，最多返回 5 条。默认使用 384 维哈希向量。可选安装 `pip install -r ai/knowledge/requirements.txt` 并把 FLOW_ENCODER 设为包含 tokenizer.json 和 model_quantized.onnx 的 BGE 中文模型目录。模型文件变化会触发按租户重新索引。所有副本应使用相同模型。

## 大租户索引

在知识服务环境中设置 `FLOW_HNSW_MIN_DOCS=1000` 可在启动时建立 pgvector HNSW 余弦索引。默认值 0 关闭近似检索。首次建索引期间会阻塞写入，建议在维护窗口启用。维度超过 2000 时仍用精确检索。阈值按租户版本清单中的文档数计算，包含删除标记。达到阈值后使用允许 HNSW 的查询，实际执行计划由 PostgreSQL 选择。

不同租户共用同维度的图索引，SQL 同时约束租户和角色。近似候选可能被权限过滤，因此可见候选不足 64 条时，会在同一快照中重新执行带相同权限条件的精确查询。候选充足时仍可能漏掉部分近邻。内部响应 retrieval 字段区分 ann、fallback、exact 及 sqlite，其中 ann 表示启用了近似查询路径。

## 验证

在仓库根目录运行 `python ops/rag_smoke.py`，未设置 KNOWLEDGE_DSN 时使用临时 SQLite 文件。脚本启动两个先后运行的进程，验证重启恢复、跨租户和角色隔离、更新、旧版本重放与删除，并报告 100 篇单分块文档的 25 次 HTTP 查询延迟。这个数字不包含 Java 和业务库耗时。

使用独立的 CI Compose 环境验证 PostgreSQL。脚本会初始化手册表、创建 HNSW 索引、在测试进程中调整查询规划参数以验证小样本执行计划，并在退出时清理随机测试租户。该模式下的耗时仅供 CI 回归参考。

```sh
docker compose up -d --build --wait knowledge
docker compose cp ops/rag_smoke.py knowledge:/tmp/rag_smoke.py
docker compose exec -T knowledge python -B /tmp/rag_smoke.py
```

## 关键词补充召回

索引增加 fm_kb_term 倒排表。版本标识更新后，各租户首次查询会按版本清单重新同步。每个分块的词项与向量、版本在同一事务更新或删除。检索在同一读快照中独立取向量候选 64 条与词项匹配候选 32 条，合并去重后再排序。为限制 SQL 参数数量，仅使用去重排序后的前 128 个查询词项。两路都先限制租户和可见性。ops/rag_smoke.py 覆盖编号检索、权限收紧、撤下以及向量前 64 名遗漏时的词项补召回。
