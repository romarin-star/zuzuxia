# 租租侠租赁平台

**版本：v2.1**

闲置物品租赁平台，包含物品发布与检索、地址管理、租赁订单、超时处理、通知、钱包、信用评价和管理后台。仓库包含 Vue 前端、Spring Boot 后端、MySQL 数据库脚本和界面商品图片。

## 在 Windows 上下载运行

1. 从 GitHub 下载 ZIP 并解压，或克隆本仓库。
2. 安装 JDK 21、Node.js/npm 和 MySQL Server 8.0。MySQL 默认安装路径为 `C:\Program Files\MySQL\MySQL Server 8.0`；若安装在其他位置，需调整启动脚本中的 `MySqlHome`。
3. 双击 `启动租租侠.bat`。首次启动需要联网下载依赖、构建后端并初始化演示数据库。
4. 打开 <http://127.0.0.1:5173>。

停止服务：双击 `停止租租侠.bat`。

首次启动会使用 `docs/db/schema.sql` 和 `docs/db/data.sql` 创建本机独立演示库。数据库文件和日志保存在 `%LOCALAPPDATA%\ZuzuxiaDemo`，不会随 GitHub 下载包自动携带；每台电脑首次运行都会初始化自己的演示数据。

演示账号：`admin / admin123`、`demo01 / 123456`、`demo02 / 123456`。示例用户资料已匿名化，手机号为空。

## 腾讯地图（可选）

地图选点使用包内 `frontend/.env.local` 配置的腾讯位置服务 Key。它是浏览器端 Key，下载者可见；请在腾讯位置服务控制台将允许来源限制为 `http://127.0.0.1:5173` 和 `http://localhost:5173`。如需更换 Key，复制 `frontend/.env.example` 为 `frontend/.env.local` 并填入自己的 `VITE_TMAP_KEY`。

## 环境说明

启动脚本面向 Windows 本地演示环境，服务绑定本机地址，不会自动把网站部署到公网。仓库也可手动启动：后端在 `backend` 使用 `mvnw.cmd spring-boot:run`，前端在 `frontend` 运行 `npm ci` 和 `npm run dev`；手动启动前需自行创建数据库并设置 `MYSQL_USERNAME`、`MYSQL_PASSWORD`、`JWT_SECRET`。

本仓库不包含本地数据库文件、私有密钥、依赖目录和构建产物；商品图片资源位于 `frontend/src/assets/`。
