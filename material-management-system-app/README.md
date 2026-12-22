# 物资管理系统 (MMS)

这是一个基于微服务架构的企业级物资管理系统，旨在提供全面的物资进销存管理、用户权限控制及系统配置功能。

## 🚀 功能特性

- **物资管理**: 提供物资、物资类型及库存的增删改查功能。
- **出入库管理**: 管理物资的入库和出库流程，支持审批工作流。
- **用户与权限**: 基于角色的访问控制 (RBAC)，确保数据安全。
- **系统管理**: 管理仓库、公告、新闻及用户反馈。
- **微服务架构**: 基于 Spring Cloud Alibaba 构建，具备高可用性和扩展性。

## 🛠 技术栈

- **Java**: 21
- **框架**: Spring Boot 3.2.5, Spring Cloud Alibaba 2023.0.1
- **数据库**: MySQL, Redis
- **ORM**: MyBatis Plus / JPA
- **服务发现与配置**: Nacos
- **流量防护**: Sentinel
- **网关**: Spring Cloud Gateway

## 📂 模块结构

- **mms-common**: 公共实体、DTO、工具类及异常处理。
- **mms-gateway**: API 网关 (端口 9999)，负责路由转发和限流。
- **mms-material-service**: 物资管理核心业务逻辑。
- **mms-user-service**: 用户、部门及员工管理。
- **mms-system-service**: 系统设置、新闻公告及仓库管理。

## 🏁 快速开始

请参阅 [docs/DEPLOYMENT_GUIDE.md](docs/DEPLOYMENT_GUIDE.md) 获取详细的安装和启动指南。

## 📖 文档索引

- [API 接口文档](docs/API_REFERENCE.md)
- [数据库设计文档](docs/DATABASE_DESIGN.md)
- [部署指南](docs/DEPLOYMENT_GUIDE.md)
