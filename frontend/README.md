# AiTicketSystem 前端

在 `frontend/` 目录运行。Node.js 版本要求为 `^20.19.0` 或 `>=22.12.0`。

```sh
npm install
npm run dev
npm run build
npm run lint
```

开发服务器把 `/api` 请求转发至 `http://localhost:8080` 并移除前缀。`npm run lint` 会自动修复可修复的 ESLint 问题。后端和数据库的启动步骤见 [项目 README](../README.md#-快速开始)。
