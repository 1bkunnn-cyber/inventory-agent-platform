# Docker 与 Nacos 实机验收

环境为私有仓库 GitHub Actions 的 Ubuntu 临时运行器。测试不会接触 本地业务数据库。每个工作流生成自己的数据库密码和 JWT 密钥，服务只绑定运行器的回环地址。结束时关闭环境，不提供长期公网地址。

## 已验证的部署

[容器验收工作流](https://github.com/1bkunnn-cyber/inventory-agent-platform/actions/workflows/verify.yml) 在 Linux 上构建镜像，验证 Chrome 双角色操作、MySQL、Redis、异步告警、pgvector、MCP、Grafana 与 Prometheus。随后关闭静态发现栈，保留数据库卷，用同一批镜像启动 Nacos 和两个物资服务实例。对比容器实际地址、Nacos 健康节点以及每个实例的 Micrometer 请求计数。

|阶段|172.18.0.6:18083|172.18.0.8:18083|网关结果|
|---|---:|---:|---|
|双实例|6|6|12 次连续读取成功|
|正常停止第一实例|已摘除|12|12 次连续读取成功|
|恢复双实例|6|6|12 次连续读取成功|

本轮从发出停止指令至完成单节点 12 次读取共 2.88 秒，含停止、查询和请求间隔，不能解释为中断时长。脚本在重新注册后再次提交、审批和核账。地址仅属于该轮运行。

## 复现

在 Linux Docker 主机按 README 设置四个环境变量。使用独立项目名，不要在生产集群运行。脚本会主动停止和强制终止测试副本，随后恢复两台。

~~~bash
export COMPOSE_PROJECT_NAME=mmsci
docker compose up -d --build --wait --wait-timeout 360
python3 ops/smoke.py
(cd material-management-system-vue && npm ci && npm run test:container)
python3 ops/check_monitors.py
docker compose down
stack=(docker compose -f compose.yaml -f compose.nacos.yaml)
"${stack[@]}" up -d --no-build --scale material=2 --wait --wait-timeout 360 web user system material
python3 ops/failover.py
python3 ops/smoke.py
"${stack[@]}" down
~~~

需要 Docker Compose v2、Python 3、Node.js 22 和 Chrome。默认栈的 Grafana 在 23000，Prometheus 在 29090，前端在 25173。Nacos 模式关闭静态实例列表，注册中心在内部网络，服务故障演练不引入旁路负载均衡器。

## 如何读日志

后续增强版本增加了强制终止另一副本的场景。查看 [工作流](https://github.com/1bkunnn-cyber/inventory-agent-platform/actions/workflows/verify.yml) 的 containers 作业。Crash window HTTP outcomes 为强制终止期间的客户端抽样，Registry observed survivor 为第一次观察到单节点的时间，不能推导零中断。网关仅针对物资 GET 配置一次重试，创建、审批等写操作不在自动重试范围内。演练验证物资服务实例级故障，不覆盖注册中心自身集群容灾、跨机房故障或数据库主从切换。
