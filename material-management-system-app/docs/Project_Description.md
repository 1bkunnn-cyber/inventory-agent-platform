# 智能库存管理平台后端说明

本目录为后端微服务工程，提供物资、用户、系统配置等核心能力，并通过网关统一对外提供接口。

## 功能概览

- 库存业务：物资、类别、领用审批、出入库、对账与告警
- 库存助手：[会话与工具执行](../../docs/agent-runtime.md)、知识检索和人工确认
- 用户与权限：用户、部门、员工、权限
- 系统管理：公告、新闻、仓库、车辆、运输、反馈
- 网关与治理：统一入口、限流与监控

## 技术与组件

- Java 21
- Spring Boot 3.2.5 / Spring Cloud Alibaba 2023.0.1
- MySQL / Redis / Nacos
- Sentinel / Prometheus / Grafana

## 模块说明

- mms-gateway：网关服务（默认 9999）
- mms-user-service：用户与权限（默认 8081）
- mms-material-service：物资管理（默认 8083）
- mms-system-service：系统配置（默认 8082）
- mms-common：公共模型与工具

## 启动与使用

- 启动顺序与配置请查看：docs/DEPLOYMENT_GUIDE.md
- 接口与示例请查看：docs/API_REFERENCE.md
- 数据库设计请查看：docs/DATABASE_DESIGN.md
