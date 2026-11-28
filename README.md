# 租租侠租赁平台

**版本：v2.0**

闲置物品租赁平台，包含物品发布与检索、租赁订单、钱包、信用评价和管理后台。前端采用 Vue 3 + Vite，后端采用 Spring Boot，数据存储使用 MySQL。

## 环境要求

- JDK 21
- Node.js 18 或更高版本
- MySQL 8.0

## 本地演示

Windows 用户可双击 `启动租租侠.bat` 启动；也可运行 `scripts/start-demo.cmd`。停止服务请运行 `停止租租侠.bat` 或 `scripts/stop-demo.cmd`。首次启动需要网络下载依赖。

访问地址：<http://127.0.0.1:5173>

演示账号：`admin / admin123`、`demo01 / 123456`、`demo02 / 123456`。示例资料已匿名化，手机号为空。

## 手动启动

1. 创建 MySQL 数据库并导入 `docs/db/schema.sql` 与 `docs/db/data.sql`。
2. 按需设置环境变量 `MYSQL_USERNAME`、`MYSQL_PASSWORD` 和 `JWT_SECRET`，或使用 `backend/src/main/resources/application-local.yml.example` 创建本地配置。
3. 在 `backend` 目录运行 `mvnw.cmd spring-boot:run`。
4. 在 `frontend` 目录运行 `npm install` 和 `npm run dev`。

## 隐私与配置

仓库忽略本地数据库、环境配置、上传文件、日志、依赖、构建产物和设计调试资料。部署时请使用独立的数据库凭据和强随机 JWT 密钥，不要提交个人数据或本地密钥。
