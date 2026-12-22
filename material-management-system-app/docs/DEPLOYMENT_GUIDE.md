# 智能库存管理平台部署指南

从仓库根目录执行命令。完整依赖和环境变量见[启动说明](../../README.md)。

## Windows 本地环境

使用 JDK 21、Maven、MySQL 8 和 Node.js 22。首次运行前配置本机 MySQL 账号。执行 `./demo/start.ps1 -Monitor` 启动展示环境，访问 http://127.0.0.1:15173 。网关监听 19999，用户、系统、物资服务分别监听 18081、18082、18083。执行 `./demo/stop.ps1` 停止本次启动的进程。

展示库为 `mms_showcase_v2`。使用 `-Verify` 启动独立验收库 `mms_portfolio_v2`。初始化和迁移由 [db.py](../../demo/db.py) 与 [migrate.py](../../demo/migrate.py) 执行，Hibernate 自动建表已关闭。不要向已有业务库导入演示数据。

## 容器部署

按根目录说明生成四个独立密钥，执行 `docker compose up -d --build --wait`。Web 入口为 http://127.0.0.1:25173 。数据库初始化脚本仅在空卷首次启动时运行。已有卷需先备份并执行相应迁移。

[双实例及故障演练](../../docs/deployment.md)包含 Nacos 注册、流量分配和恢复步骤。演练会停止服务实例，仅在隔离环境中运行。
