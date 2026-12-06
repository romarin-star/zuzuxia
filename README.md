<div align="center">

<img src="docs/screenshots/banner.jpg" alt="租租侠 Zuzuxia v3.0 Banner" width="100%" />

# 租租侠 · Zuzuxia

**想用的好物，按天租，不必买 —— 同城闲置物品按天灵活租赁平台**

[![Version](https://img.shields.io/badge/version-v3.0-fe1251?style=flat-square)](#)
[![Frontend](https://img.shields.io/badge/Vue-3.5%20%2B%20Vite%20%2B%20Element%20Plus-42b883?style=flat-square)](#技术栈)
[![Backend](https://img.shields.io/badge/Spring%20Boot-3.5.3%20%2B%20Java%2021-6db33f?style=flat-square)](#技术栈)
[![Database](https://img.shields.io/badge/MySQL-8.0%20%C2%B7%2018%20Tables-4479a1?style=flat-square)](#数据库初始化)
[![Realtime](https://img.shields.io/badge/Realtime-SSE%20Push-ff6b8b?style=flat-square)](#核心功能与-v30-亮点)

[界面预览](#界面预览) · [核心功能](#核心功能与-v30-亮点) · [技术栈](#技术栈) · [快速开始](#快速开始windows-一键启动) · [数据库初始化](#数据库初始化) · [演示账号](#演示账号) · [测试与构建](#测试与构建)

</div>

---

## 项目简介

**租租侠（Zuzuxia）v3.0** 是一套完整的前后端分离闲置物品按天租赁平台，覆盖 **发现逛店 → 地图取件选点 → 按天预约下单 → 押金托管支付 → 电子租赁合同自动签发 → 交付归还验收 → 双向评价与信用分体系 → 实时聊天与通知 → 平台审核与争议裁决后台** 的全链路业务闭环。

仓库内置 **完整 18 张表数据库初始化脚本（`docs/db/schema.sql` + `docs/db/data.sql`）**、**50 件全品类实拍商品图（`backend/uploads/items/`）** 与 **Windows 一键启停脚本**，拉取代码后即可快速启动体验。

---

## 界面预览

<table>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/home.png" alt="首页发现页" />
      <br />
      <sub><b>前台发现页</b> · 品类精选、场景活动卡与热门好物</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/login.png" alt="左右分屏登录注册页" />
      <br />
      <sub><b>独立分屏登录 / 注册页</b> · 品牌视觉展示 + 手机号必填校验</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/item-detail.png" alt="物品详情与下单页" />
      <br />
      <sub><b>物品详情页</b> · 实拍画廊、档期日历、地图取件点与一键下单</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/orders.png" alt="订单中心" />
      <br />
      <sub><b>订单中心</b> · 我租到的 / 我出租的、待出租管理与全流程状态追踪</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/messages.png" alt="实时消息与电子合同" />
      <br />
      <sub><b>消息中心</b> · SSE 实时对话、商品卡 / 租借单与电子租赁合同</sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/admin.png" alt="管理后台" />
      <br />
      <sub><b>管理后台</b> · 可收起手风琴侧边栏、滑动指示器与全平台运营管理</sub>
    </td>
  </tr>
</table>

---

## 核心功能与 v3.0 亮点

- **品牌级交互与视觉升级（v3.0）**
  - 全新左右分屏独立登录 / 注册页（`/login`），支持滑动切换登录与注册，手机号设为前后端及数据库 `NOT NULL` 强约束必填项。
  - 全站统一弹簧微动效与路由过渡动效；重构下单、支付、交付、归还、争议等全流程自定义确认弹窗（`OrderActionDialog`），清晰提示「提前归还不退剩余租金」等履约规则。
  - 后台管理系统配备滑动选中指示器与多组独立可展开/收起的手风琴侧边栏。
- **全品类发现与智能检索**
  - 覆盖摄影器材、影音设备、户外露营、电动工具、家用电器、数码配件、乐器、运动健身 8 大品类，内置 50 件实拍演示好物。
  - 顶栏智能搜索支持防抖联想、分类直达、搜索历史与同城/价格/排序多维筛选。
- **租赁订单状态机与资金风控**
  - 完整状态流转：`RESERVED（待支付）→ PAID（待送达）→ RENTING（租用中）→ RETURNING（待验收）→ FINISHED（已完成）`，支持取消、逾期自动告警/扣费及损坏争议裁决（仅出租方可发起损坏登记）。
  - 钱包支持余额充值、押金冻结/解冻、租金结算与明细流水；支持「长期租赁」与「一次租赁（归还后自动下架）」双模式。
- **电子租赁合同与实时通信（SSE）**
  - 租客支付成功后自动在会话中签发电子租赁合同卡片，写明租期、押金、逾期交货/归还及提前归还规则。
  - 基于 Server-Sent Events（SSE）实现聊天消息、订单状态变更与站内通知实时送达，支持消息撤回、重新编辑与个人隐藏。
- **地图选点与智能地址识别**
  - 集成腾讯地图选点与导航，内置「智能识别地址」粘贴栏，支持淘宝/京东风格地址一键解析姓名、手机号、省市区与详细地址并自动地图定位。
- **信用体系与用户主页**
  - 实名认证审核（证件号脱敏展示）、订单双向互评、信用分变动日志（`credit_log`）及公开个人主页（展示信用评级、正在出租好物与历史评价）。

### 订单状态流转

```mermaid
stateDiagram-v2
    [*] --> RESERVED: 下单租用（冻结押金）
    RESERVED --> PAID: 2 小时内支付租金（签发电子合同）
    RESERVED --> CANCELLED: 主动取消 / 超时自动取消（解冻押金）
    PAID --> RENTING: 出租人确认已送达（逾期交货自动顺延并告警）
    RENTING --> RETURNING: 租用人确认归还（提前归还不退剩余租金）
    RENTING --> OVERDUE: 超期未还（自动告警并计逾期费）
    OVERDUE --> RETURNING: 租用人补还
    RETURNING --> FINISHED: 出租人验收完好 / 超时自动验收（退押金+结租金）
    RETURNING --> DISPUTED: 出租人登记损坏争议
    DISPUTED --> FINISHED: 管理员后台裁决结算
```

---

## 技术栈

| 层级 | 技术选型 |
| --- | --- |
| **前端框架** | Vue 3 (`<script setup>`) · Vite 8 · Vue Router 4 · Pinia |
| **UI 与地图** | Element Plus · 原生 CSS 主题系统 · 腾讯地图 JS API（`tmap.js`） |
| **后端服务** | Java 21 · Spring Boot 3.5.3 · Spring Web / JDBC (`JdbcTemplate`) · Knife4j OpenAPI 3 |
| **安全与实时** | JWT (`jjwt 0.12`) · BCrypt 密码加密 · SSE (`SseEmitter`) 实时推送 |
| **数据存储** | MySQL 8.0（InnoDB / `utf8mb4`，共 18 张表）· 启动自动结构增量检查（`SchemaUpgrade`） |
| **测试体系** | JUnit 5 + Mockito（后端 38 项单测）· Node 原生 Test Runner（前端 7 套单测） |

---

## 快速开始（Windows 一键启动）

### 前置依赖

- **JDK 21**（已配置 `JAVA_HOME`）
- **Node.js 20+** 与 `npm`
- **MySQL Server 8.0**（默认路径 `C:\Program Files\MySQL\MySQL Server 8.0`，如安装在其他目录，可调整 `scripts/start-demo.ps1` 中的 `-MySqlHome` 参数）

### 一键运行

1. 克隆仓库或下载 Release 压缩包并解压：
   ```bash
   git clone https://github.com/romarin-star/zuzuxia.git
   cd zuzuxia
   ```
2. 双击根目录 **`启动租租侠.bat`**（或执行 `scripts\start-demo.cmd`）。
   - 首次启动会自动初始化本机独立 MySQL 演示库（端口 `3308`，数据保存在 `%LOCALAPPDATA%\ZuzuxiaDemo`，不影响你本机已有的 MySQL 服务）、导入全量表结构与 50 件实拍商品数据、构建后端 JAR 并启动前后端服务。
3. 浏览器访问：**<http://127.0.0.1:5173>**
4. 停止全部服务：双击根目录 **`停止租租侠.bat`**。

---

## 数据库初始化

如果你希望在**自己的 MySQL 8.0 实例**中手动部署，只需按顺序执行以下两份 SQL 脚本（已在全新 MySQL 8.0 实例上实测通过）：

```bash
# 1. 创建数据库 zuzuxia 及全部 18 张表（含核心业务表、信用/通知表、常用地址表与聊天关注表）
mysql -u root -p --default-character-set=utf8mb4 < docs/db/schema.sql

# 2. 导入演示数据（8 位用户、8 大分类、50 件实拍商品、13 笔全状态订单、评价/收藏/流水/通知/对话与电子合同）
mysql -u root -p --default-character-set=utf8mb4 < docs/db/data.sql
```

### 手动启动前后端

```bash
# 后端（默认监听 8080，Swagger/Knife4j 文档：http://127.0.0.1:8080/doc.html）
cd backend
# Windows PowerShell 示例：
$env:MYSQL_USERNAME="root"; $env:MYSQL_PASSWORD="你的密码"; $env:JWT_SECRET="your-secret-key-at-least-32-chars"
.\mvnw.cmd spring-boot:run

# 前端（默认监听 5173，已配置 /api 与 /uploads 代理至 8080）
cd frontend
npm ci
npm run dev
```

> **提示**：后端启动时会通过 `SchemaUpgrade` 与 `ChatTableInitializer` 做幂等结构检查，兼容历史旧库平滑升级至 v3.0（包括 `user.phone NOT NULL` 约束）。

---

## 演示账号

| 角色 | 用户名 | 密码 | 昵称 | 说明 |
| --- | --- | --- | --- | --- |
| 管理员 | `admin` | `admin123` | 平台管理员 | 可登录 `/admin` 审核物品/实名、裁决争议订单、查看经营看板 |
| 普通用户 | `demo01` | `123456` | 林远航 | 已实名，含多笔租入/租出订单、聊天与电子合同记录 |
| 普通用户 | `demo02` | `123456` | 苏清晏 | 已实名，同城多品类出租人 |
| 普通用户 | `demo03` ~ `demo05` | `123456` | 周明哲 / 许知微 / 顾星辰 | 已实名，覆盖争议订单、待验收、租赁中等演示场景 |
| 普通用户 | `demo06` | `123456` | 沈念安 | 成都市同城演示账号（可用于体验同城过滤与跨城拦截） |
| 普通用户 | `demo07` | `123456` | 陆景行 | 实名待审核演示账号 |

---

## 腾讯地图配置（可选）

地图选点与定位功能使用 `frontend/.env.local` 中的腾讯位置服务浏览器端 Key（`VITE_TMAP_KEY`）。如需替换为自己的 Key：

```bash
cp frontend/.env.example frontend/.env.local
# 编辑 frontend/.env.local 填入你自己的 VITE_TMAP_KEY
```

请在腾讯位置服务控制台为浏览器端 Key 配置允许来源（如 `http://127.0.0.1:5173` 与 `http://localhost:5173`）。

---

## 目录结构

```text
zuzuxia/
├── backend/                     # Spring Boot 3.5 + Java 21 后端服务
│   ├── src/main/java/com/zuzuxia/
│   │   ├── chat/                # 即时通讯、电子合同、关注与 SSE 推送模块
│   │   ├── common/              # 统一响应、错误码与全局异常处理
│   │   ├── config/              # MVC 静态映射与启动自动结构升级
│   │   ├── controller/          # 用户、物品、交易、地址、通知与管理端接口
│   │   ├── mapper/              # 参数化 SQL 数据访问网关（Database）
│   │   ├── security/            # JWT 鉴权、管理员拦截器与用户上下文
│   │   └── service/             # 核心业务逻辑与订单超时调度任务
│   ├── src/main/resources/      # 应用配置与聊天增量建表 SQL
│   ├── src/test/java/           # 38 项 JUnit 5 + Mockito 单元测试
│   └── uploads/items/           # 50 件演示商品实拍图（item-01..050.jpg）
├── frontend/                    # Vue 3 + Vite + Element Plus 前端工程
│   ├── public/                  # 品牌 Logo 与 Favicon 资源
│   ├── src/
│   │   ├── api/                 # Axios 拦截器、SSE 流与接口封装
│   │   ├── assets/              # 品类去底图、活动封面与字体资源
│   │   ├── components/          # 物品卡、智能搜索、地图选点、对话卡片、交易确认弹窗等
│   │   ├── composables/         # 对话状态、横向滑轨、搜索历史组合式函数
│   │   ├── layouts/             # 前台布局（UserLayout）与后台布局（AdminLayout）
│   │   ├── router/              # 路由定义与登录鉴权守卫
│   │   ├── stores/              # Pinia 状态（用户、收藏、关注、登录跳转）
│   │   ├── utils/               # 租期计价、智能地址解析、坐标转换、帮助文档内容等
│   │   └── views/               # 前台各业务页、独立分屏登录页与管理后台页
│   └── tests/                   # 7 套前端核心逻辑单元测试
├── docs/
│   ├── db/                      # 数据库完整初始化脚本（schema.sql / data.sql）
│   ├── screenshots/             # README 展示用封面图与实机截图
│   ├── DESIGN.md                # 前台设计规范
│   └── 规格要求.md               # 系统需求规格说明
├── scripts/                     # Windows 一键启动 / 停止 PowerShell 与 CMD 脚本
├── 启动租租侠.bat                # Windows 桌面一键启动入口
├── 停止租租侠.bat                # Windows 桌面一键停止入口
└── 运行说明.txt                  # 本地演示快速说明
```

---

## 测试与构建

```bash
# 后端单元测试（38/38）
cd backend
.\mvnw.cmd test "-Dtest=!ZuzuxiaApplicationTests,!CourseDemoTest"

# 后端生产打包（输出 backend/target/zuzuxia-backend-1.0.0.jar）
.\mvnw.cmd package -DskipTests

# 前端单元测试（7 套）与生产构建（输出 frontend/dist/）
cd frontend
node --test tests/*.test.js
npm run build
```
