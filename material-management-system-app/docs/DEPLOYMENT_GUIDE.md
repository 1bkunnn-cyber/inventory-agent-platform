# 部署指南

## 1. 环境要求

- **JDK**: 21 (强制要求，本项目基于 Java 21 开发)
- **Maven**: 3.8+
- **MySQL**: 8.0+
- **Redis**: 6.0+ (用户服务依赖)
- **Nacos**: 2.x (作为注册中心，运行在 8848 端口)
- **Sentinel**: Dashboard (可选，用于流量监控)

## 2. 配置步骤

### 2.1 数据库设置
1. 创建一个名为 `material_management_system_jpa` 的 MySQL 数据库。
   ```sql
   CREATE DATABASE material_management_system_jpa DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   ```
2. 系统启动时，Hibernate 会自动创建表结构 (`ddl-auto=update`)，无需手动建表。

### 2.2 中间件配置
1. **Nacos**:
   - 确保 Nacos 服务已启动: `startup.cmd -m standalone`
   - 服务默认注册到 `127.0.0.1:8848`。
2. **Redis**:
   - 确保 Redis 服务在 `localhost:6379` 运行且无密码（默认配置）。
   - 如有密码，请修改 `mms-user-service/src/main/resources/application.properties`。

### 2.3 服务配置检查
启动前请检查各服务的 `application.properties` 文件，确保数据库账号密码正确：

```properties
spring.datasource.username=root
spring.datasource.password=123456
```

若端口冲突，请修改对应服务的 `server.port`：
- **mms-gateway**: 9999
- **mms-user-service**: 8081
- **mms-system-service**: 8082
- **mms-material-service**: 8083

## 3. 启动顺序

建议按照以下顺序启动服务，以避免依赖错误：

1. **Nacos Server** (等待完全启动)
2. **Redis Server**
3. **mms-gateway** (网关服务，端口 9999)
4. **mms-user-service** (用户服务，端口 8081)
5. **mms-material-service** (物资服务，端口 8083)
6. **mms-system-service** (系统服务，端口 8082)

## 4. 验证部署

- **健康检查**: 访问 `http://localhost:9999/actuator/health` 确认网关状态。
- **Nacos 控制台**: 访问 `http://localhost:8848/nacos` 查看服务是否都已成功注册。
- **API 测试**:
    - 获取 Token: `POST http://localhost:9999/api/users/login`
    - 获取用户列表: `GET http://localhost:9999/api/users` (需携带 Token)

## 5. 常见问题排查

- **连接被拒绝 (Connection Refused)**:
    - 检查 Nacos (8848) 或 Redis (6379) 是否已启动。
    - 检查各微服务端口 (8081, 8082, 8083) 是否被占用。
- **权限不足 (Access Denied)**:
    - 确保请求头需携带 `Authorization: <token>` (注意: 前端代码或 Postman 测试时请确认 Token 格式，通常直接作为值或携带 Bearer 前缀，具体视 Filter 实现而定)。
- **Java 版本错误**:
    - 项目明确指定 `<java.version>17</java.version>` 和 `<maven.compiler.source>21</maven.compiler.source>`，请确保运行环境安装了 JDK 21。
- **Sentinel 连接失败**:
    - 如果未启动 Sentinel Dashboard，控制台可能会有连接报错，这不影响主业务运行，可忽略或在配置中关闭 Sentinel。
