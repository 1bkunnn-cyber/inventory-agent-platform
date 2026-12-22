# 智能库存管理平台 · Web 工作台

Vue 3、Vite、Pinia 和 Element Plus 实现工作台、库存台账、领用审批、信息门户和物资助手。助手通过 SSE 展示任务进度及证据，草稿由用户确认后提交。

## 本地运行

完整环境按[根目录说明](../README.md)启动。单独开发前端时，在当前目录使用 Node.js 22 执行以下命令。

~~~powershell
npm ci
$env:VITE_API_BASE_URL='http://127.0.0.1:19999/api'
npm run dev
~~~

使用 Vite 输出的地址访问。容器构建使用同源路径 `/api`，由 Nginx 转发至网关。

## 验证

- `npm run build` 构建生产静态文件。
- `npm test` 使用浏览器和模拟接口检查工作台。
- `npm run test:container` 对隔离的 Compose 环境运行双角色业务测试，会创建业务数据。
