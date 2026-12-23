# V21 受控本机试用与恢复

## ADR 021　先检查 Compose 实际生效的配置

演示项目和试用项目共用基础文件。覆盖文件按容器目标路径替换种子，已有数据卷不会重新初始化。环境变量也能覆盖文件值。因此预检使用和启动相同的项目名、两份文件和 Compose 渲染器。保留 [演示入口](delivery.md) 和 [邀请码流程](flow-v19.md)，此处只处理非敏感数据的单机试用。

## 首次安装

使用可信来源的全新解压目录、Python 3.10+、本机 Docker 引擎和 Compose v2.24+。核对源码包与可信渠道提供的校验值。切勿复制演示目录的 .env、logs 或卷。先在演示目录停止演示栈。确认 Docker 上下文指向本机，关闭会覆盖密钥的环境变量。以下命令在试用目录逐行执行，任一步失败立即停下。

```sh
docker context show
python ops/deliver.py init
python ops/preflight.py --fresh
docker compose -p flowmind_trial -f compose.yaml -f compose.trial.yaml up -d --build --wait --wait-timeout 360
python ops/preflight.py --ready
```

init 为每项密钥生成独立的 32 字节随机值，已有 .env 会保留。它同时写入演示项目名，试用命令必须保留显式 -p 和两个 -f。不要在试用目录执行演示 up、accept 或裸 docker compose up。只允许部署管理员读取 .env，Windows 另检查文件 ACL。将密钥单独加密托管，避免粘贴 Compose 完整渲染结果、容器环境或数据库初始化日志。

首次发码前检查空库。以下命令使用 POSIX shell，预期仅输出 0。其他输出需停止并调查。已有成员的团队重启时跳过这一步。

```sh
docker compose -p flowmind_trial -f compose.yaml -f compose.trial.yaml exec -T db sh -ec 'export MYSQL_PWD="$MYSQL_PASSWORD"; mysql -umms -BN portfolio -e "SELECT (SELECT COUNT(*) FROM users)+(SELECT COUNT(*) FROM flow_member)+(SELECT COUNT(*) FROM flow_tenant)+(SELECT COUNT(*) FROM flow_resource)"'
python ops/trial_invite.py --hours 24
```

按 [V19](flow-v19.md) 分发一次性邀请码，在 [注册页](http://127.0.0.1:25173/register) 注册。按 [领用验收](flow-v18.md) 验证分批履约和取消余量。Prometheus 使用回环端口 29090，Grafana 使用 23000。本机其他用户也能连接这些端口，请使用可信的专用主机。

## 检查范围

- `--config` 只读取合并配置。核对项目、默认网络、四个数据卷、只读种子来源、注册开关、外部路由、服务健康检查、受限端口、构建目录与基础服务镜像标签。四个核心密钥须各异且为 64 位十六进制串，至少包含十种字符。格式检查不能证明随机性或跨项目唯一性。
- `--fresh` 额外拒绝同名卷、同项目存量容器和回环端口冲突。检查与启动之间没有加锁，勿并发部署。CI 只在独立临时引擎使用 `--project flowmind_ci_trial`。
- `--ready` 要求每个服务有且仅有一个健康容器，输出运行镜像 ID，查询试用标记并拒绝历史租户。保存源码版本和镜像 ID 供比对。此检查不能证明运行容器与当前文件完全一致。镜像标签仍可变，未实施摘要锁定、签名验证或完整供应链审计。

## 故障与回退

配置报错先用 `python ops/preflight.py --config` 排查。首次安装遇到已有卷时核实所有权和备份，禁止直接清卷重试。若启动超时或发现演示账号，停止发码，记录项目、容器状态和脱敏错误，隔离该实例。保留卷并调查初始化中断或迁移缺失。

```sh
docker compose -p flowmind_trial -f compose.yaml -f compose.trial.yaml ps -a
docker compose -p flowmind_trial -f compose.yaml -f compose.trial.yaml stop
```

已知可信的原版本原卷重启可先执行 --config，再使用相同 Compose 前缀执行 start，随后执行 --ready。升级前停止写入及后台任务，保全 MySQL、Redis、向量库、上传卷和匹配的密钥，在隔离引擎恢复验证。参照 [V18](flow-v18.md)、[V19](flow-v19.md)、[V20](flow-v20.md) 逐版核查迁移条件。尚未产生新写入时可恢复同一时点的备份及匹配旧程序。已分批履约、消费邀请或撤权时保留数据并前向修复。恢复旧快照会丢失增量，旧程序也可能忽略撤权。

## 验证证据

运行 `python ops/test_preflight.py` 可离线验证配置负例、旧卷和残留容器拒绝、健康及试用标记失败、错误脱敏。可将 FLOW_COMPOSE_EXE 设为可信独立 Compose 可执行文件的绝对路径，额外验证真实渲染。该测试生成临时环境密钥并注入冲突的 AI 与 MCP 设置，不启动容器。

本机使用独立 Compose v2.39.4 跑通 6 组测试，两个项目各渲染 13 个服务。没有 Docker 引擎实测记录。容器健康、卷冲突、恢复流程及远端验收仍需独立验证。
