# 前端组件与架构文档

本文档详细描述了前端项目的组件结构、路由配置及核心业务逻辑。

## 1. 目录结构说明

### `src/components` (公共组件)
- **TopBar.vue**: 顶部导航栏，包含用户信息展示和退出登录功能。
- **MenuLine.vue**: 侧边/顶部菜单组件，用于导航跳转。

### `src/views` (页面视图)
#### `auth/` (认证模块)
- **LoginView.vue**: 用户登录页面。
- **RegisterView.vue**: 用户注册页面。

#### `front/` (前台门户)
- **NewsView.vue**: 新闻列表展示页。
- **AnnounceView.vue**: 系统公告展示页。
- **PersonalCenterView.vue**: 用户个人中心。
- **SearchResults.vue**: 全局搜索结果页。

#### `pages/` (后台管理)
- **MaterialManage.vue**: 物资信息管理（增删改查）。
- **MaterialTypeManage.vue**: 物资分类管理。
- **WarehouseManage.vue**: 仓库信息管理。
- **UserManage.vue**: 用户与权限管理。
- **Inbound/OutboundManage.vue**: 出入库单据管理。

## 2. 路由与权限控制

路由配置文件位于 `src/router/index.js`。

### 路由守卫 (Route Guards)
系统实现了全局前置守卫 `router.beforeEach`，主要逻辑如下：
1. **未登录拦截**: 检查 Pinia 中的用户状态，如果未登录且访问非公开页面，重定向至 `/login`。
2. **权限校验**: 根据用户角色 (Admin/User) 从 `permissionStore` 获取受限路径列表。
3. **拦截访问**: 如果用户试图访问其角色无权访问的路径，提示“权限不足”并拦截。

## 3. 状态管理 (Pinia)

所有 Store 定义在 `src/stores/` 目录下：

- **user.ts**: 管理用户登录状态、Token 及基本信息。
- **permission.ts**: 管理不同角色的路径访问权限。
- **material.ts**: 处理物资数据的获取与缓存。
- **warehouse.ts**: 仓库数据的状态管理。

## 4. 网络请求 (Axios)

封装在 `src/plugins/axios.js` 中：
- **Base URL**: `http://localhost:9999/api`
- **Timeout**: 20000ms
- **Headers**: 默认 `Content-Type: application/json`

建议在组件中直接调用 Store 中的 Action，或导入 `axios` 实例进行请求。
