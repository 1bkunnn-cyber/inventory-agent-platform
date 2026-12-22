# 物资管理系统 - 前端项目 (MMS Frontend)

这是物资管理系统的 Vue.js 前端项目，提供了用户友好的界面来管理物资、仓库、用户和系统设置。

## 🛠 技术栈

- **框架**: [Vue 3](https://vuejs.org/) (Composition API)
- **构建工具**: [Vite](https://vitejs.dev/)
- **状态管理**: [Pinia](https://pinia.vuejs.org/)
- **路由管理**: [Vue Router 4](https://router.vuejs.org/)
- **UI 组件库**: [Element Plus](https://element-plus.org/)
- **HTTP 客户端**: [Axios](https://axios-http.com/)

## 📂 项目结构

```
src/
├── assets/          # 静态资源 (CSS, 图片)
├── components/      # 公共组件 (TopBar, MenuLine)
├── plugins/         # 插件配置 (Axios)
├── router/          # 路由配置
├── stores/          # Pinia 状态管理
├── views/           # 页面视图
│   ├── auth/        # 认证页面 (登录/注册)
│   ├── front/       # 前台页面 (新闻, 公告, 个人中心)
│   ├── pages/       # 后台管理页面 (物资管理, 用户管理等)
│   ├── AdminFrame.vue # 后台主框架
│   └── FrontFrame.vue # 前台主框架
└── App.vue          # 根组件
```

## 🚀 快速开始

### 环境要求
- Node.js 16+
- npm 或 yarn

### 安装依赖

```bash
npm install
```

### 启动开发服务器

```bash
npm run dev
```

默认访问地址: `http://localhost:5173`

### 构建生产版本

```bash
npm run build
```

## ⚙️ 配置说明

API 基础地址在 `src/plugins/axios.js` 中配置：

```javascript
baseURL: 'http://localhost:9999/api'
```

如果您的后端网关地址不同，请修改此配置。
