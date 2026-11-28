# 租租侠租赁平台

**版本：v1.1**

闲置物品租赁平台课程项目，提供物品发布与检索、租赁订单、钱包、信用评价和后台管理等功能。项目由 Vue 3 + Vite 前端、Spring Boot 后端和 MySQL 数据库组成。

## 运行环境

- JDK 21
- Node.js 18 或更高版本
- MySQL 8.0

## 本地演示

Windows 用户可双击 `启动租租侠.bat` 启动演示，或运行 `scripts/start-demo.cmd`；停止时运行 `停止租租侠.bat` 或 `scripts/stop-demo.cmd`。首次启动需要网络下载依赖。

访问地址：<http://127.0.0.1:5173>

演示账号：`admin / admin123`、`demo01 / 123456`、`demo02 / 123456`。示例用户资料已匿名化，不包含真实手机号。

## 手动启动

1. 创建 MySQL 数据库并导入 `docs/db/schema.sql` 和 `docs/db/data.sql`。
2. 按需配置 `backend/src/main/resources/application-local.yml`，或使用环境变量 `MYSQL_USERNAME`、`MYSQL_PASSWORD` 和 `JWT_SECRET`。
3. 在 `backend` 目录运行 `mvnw.cmd spring-boot:run`。
4. 在 `frontend` 目录运行 `npm install` 和 `npm run dev`。

## 隐私与本地文件

本仓库忽略本地环境配置、演示数据库、上传文件、日志、依赖目录和构建产物。部署时请自行设置强随机 `JWT_SECRET` 和数据库凭据，不要提交个人数据或本地密钥。
