# FlowMind 源码交付与验收

## 收件人准备

适用于独立笔记本或测试机，要求 Python 3.10+、Docker Compose 2.24+ 和可联网拉取镜像及构建依赖的环境。使用演示账号和模拟供应商，端口只绑定本机。不要在生产数据库或公网运行。首次运行不加载模型，保留离线规划。仓库中的本机启动脚本和此处 Compose 部署二选一。

在对应提交的 GitHub Actions 成功运行页面下载 flowmind-source 开头的产物。解开外层产物后得到源码 ZIP 和 .sha256 文件。Linux 用 `sha256sum -c *.sha256`，Windows PowerShell 使用以下命令。校验用于检查文件一致性，另需从可信仓库核对运行提交。

```powershell
$zip = Get-Item ./flowmind-*.zip
$expected = (Get-Content "$($zip.FullName).sha256").Split(' ')[0]
if ((Get-FileHash $zip.FullName -Algorithm SHA256).Hash -ne $expected) { throw "摘要不匹配" }
Expand-Archive $zip.FullName -DestinationPath ./flowmind
Set-Location ./flowmind
```

## 首次上线

```sh
python ops/deliver.py up
python ops/deliver.py status
python ops/deliver.py accept
```

- up 在缺少配置时自动生成 .env，独立项目名为 flowmind_demo。也可先运行 init。重复初始化保留原文件。请在私有目录保存，限制访问。系统环境变量优先于 .env，运行前确认没有其他项目留下的同名变量。
- status 列出容器状态并检查登录页和网关接口。完整服务诊断请看[告警处理](service-health.md)。Grafana 在 http://127.0.0.1:23000，账号 admin，密码见私有配置 GRAFANA_PASSWORD。Prometheus 在 http://127.0.0.1:29090。
- accept 会创建独立演示租户，核对领用、补货、权限、重复请求与库存流水。[操作指南](business-demo.md)列出两种身份。验收证据为末行 JSON 中的 PASS、租户、单据和期末库存。每次验收都会保留测试数据。
- 遇到失败先执行 `docker compose ps -a` 和 `docker compose logs --tail 80 material gateway web`。分享日志前去除凭证和业务内容。端口占用时检查 25173、23000、29090，不要盲目停止已有实例。

## 停服、恢复与版本回退

执行 `python ops/deliver.py stop` 保留容器和卷，再执行 up 恢复。不要删除卷或重新生成已有数据库使用的密码。若已有旧版库，初始化目录不会自动重放，先核对 README 的迁移要求。升级前记录版本、镜像和项目名，停写后备份私有配置以及 db、vector、redis、uploads 卷，先在隔离环境演练恢复。

本轮沿用 V17 表结构，回退时停止当前服务，在上一版本目录恢复相同的私有配置及项目名，执行 `docker compose up -d --build --wait` 并重新核对库存、单据和监控。跨版本存在不兼容迁移时先恢复匹配快照，回退前处理快照之后的写入。此流程尚未在真实生产数据上演练。

## 维护者重新打包

运行 `python ops/package.py release` 从 Git HEAD 提取已提交文件，不会打包工作区改动。CI 从解压目录构建服务，运行单副本验收、告警规则测试及 Nacos 双副本切换，然后上传保留 14 天的源码产物。另行确认同一提交的前端和后端检查通过。该包需要在线构建，不含预构建镜像、模型、私有配置和运行数据。
