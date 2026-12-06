-- ============================================================
--  租租侠租赁平台 —— 数据库建表脚本
--  数据库：MySQL 8.0
--  字符集：utf8mb4 / utf8mb4_general_ci
--  引擎：InnoDB
--
--  执行方式：
--    mysql -u root -p < docs/db/schema.sql
--
--  注意：本脚本会 DROP 同名数据库，请勿在有数据的库上直接执行。
-- ============================================================

DROP DATABASE IF EXISTS `zuzuxia`;
CREATE DATABASE `zuzuxia`
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_general_ci;
USE `zuzuxia`;


-- ------------------------------------------------------------
-- 1. user 用户表
--    普通用户与管理员同表，靠 role 区分
-- ------------------------------------------------------------
CREATE TABLE `user` (
    `id`             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `username`       VARCHAR(50)   NOT NULL                COMMENT '登录名',
    `password`       VARCHAR(100)  NOT NULL                COMMENT '密码（BCrypt 加密）',
    `nickname`       VARCHAR(50)   DEFAULT NULL            COMMENT '昵称',
    `phone`          VARCHAR(20)   NOT NULL                COMMENT '手机号（必填）',
    `avatar`         VARCHAR(255)  DEFAULT NULL            COMMENT '头像 URL',
    `role`           VARCHAR(20)   NOT NULL DEFAULT 'USER'   COMMENT '角色：USER/ADMIN',
    `status`         VARCHAR(20)   NOT NULL DEFAULT 'NORMAL' COMMENT '状态：NORMAL/BANNED',
    `credit_score`   INT           NOT NULL DEFAULT 80     COMMENT '信用分 0-100，初始 80',
    `real_name`      VARCHAR(30)   DEFAULT NULL            COMMENT '实名姓名',
    `id_card`        VARCHAR(40)   DEFAULT NULL            COMMENT '证件号（接口输出脱敏）',
    `realname_status` VARCHAR(20)  NOT NULL DEFAULT 'NONE'  COMMENT 'NONE/PENDING/APPROVED/REJECTED',
    `realname_reason` VARCHAR(255) DEFAULT NULL            COMMENT '实名驳回理由',
    `realname_at`    DATETIME      DEFAULT NULL            COMMENT '实名审核时间',
    `balance`        DECIMAL(10,2) NOT NULL DEFAULT 0.00   COMMENT '可用余额',
    `frozen_balance` DECIMAL(10,2) NOT NULL DEFAULT 0.00   COMMENT '冻结余额（押金）',
    `created_at`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`),
    KEY `idx_role` (`role`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户';


-- ------------------------------------------------------------
-- 2. category 物品分类表
-- ------------------------------------------------------------
CREATE TABLE `category` (
    `id`     BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `name`   VARCHAR(50)  NOT NULL                COMMENT '分类名称',
    `sort`   INT          NOT NULL DEFAULT 0      COMMENT '排序，越小越靠前',
    `icon`   VARCHAR(255) DEFAULT NULL            COMMENT '图标',
    `status` VARCHAR(20)  NOT NULL DEFAULT 'ENABLED' COMMENT '状态：ENABLED/DISABLED',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_name` (`name`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '物品分类';


-- ------------------------------------------------------------
-- 3. item 物品表
--    注意：物品"当前是否租用中"不存本表，由 orders 动态推导，
--          因为同一物品在不同日期可分别出租给不同的人。
-- ------------------------------------------------------------
CREATE TABLE `item` (
    `id`             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `owner_id`       BIGINT        NOT NULL                COMMENT '出租人 user.id',
    `category_id`    BIGINT        NOT NULL                COMMENT '分类 category.id',
    `title`          VARCHAR(100)  NOT NULL                COMMENT '标题',
    `description`    TEXT                                  COMMENT '详细描述',
    `location`       VARCHAR(100)  DEFAULT NULL            COMMENT '取件地点',
    `city`           VARCHAR(50)   DEFAULT NULL            COMMENT '所属城市（用于同城过滤）',
    `address`        VARCHAR(200)  DEFAULT NULL            COMMENT '取件点详细地址',
    `latitude`       DECIMAL(10,7) DEFAULT NULL            COMMENT '取件点纬度（GCJ-02）',
    `longitude`      DECIMAL(10,7) DEFAULT NULL            COMMENT '取件点经度（GCJ-02）',
    `daily_price`    DECIMAL(10,2) NOT NULL                COMMENT '日租金（元/天）',
    `deposit`        DECIMAL(10,2) NOT NULL DEFAULT 0.00   COMMENT '押金（元）',
    `cover_image`    VARCHAR(255)  DEFAULT NULL            COMMENT '封面图 URL',
    `delivery_type`  VARCHAR(20)   NOT NULL DEFAULT 'LOCAL_ONLY'
                     COMMENT '交付方式：LOCAL_ONLY 同城自提 / EXPRESS 快递邮寄',
    `status`         VARCHAR(20)   NOT NULL DEFAULT 'ON_SHELF'
                     COMMENT '状态：PENDING_REVIEW 待审核 / ON_SHELF 上架 / OFF_SHELF 下架 / REJECTED_APPROVAL 审核驳回 / DELISTED 违规下架',
    `rental_mode`    VARCHAR(20)   NOT NULL DEFAULT 'LONG_TERM'
                     COMMENT '租赁模式：LONG_TERM 长期租赁（归还后恢复待出租）/ ONE_TIME 一次租赁（租用完成后自动下架）',
    `all_time_rentable` TINYINT    NOT NULL DEFAULT 0
                     COMMENT '是否全时段可租：1 全时段可租 / 0 指定可租时段',
    `audit_reason`   VARCHAR(255)  DEFAULT NULL            COMMENT '物品审核驳回理由',
    `audited_at`     DATETIME      DEFAULT NULL            COMMENT '物品审核时间',
    `view_count`     INT           NOT NULL DEFAULT 0      COMMENT '浏览量（热度榜用）',
    `favorite_count` INT           NOT NULL DEFAULT 0      COMMENT '收藏数（热度榜用）',
    `created_at`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_owner`    (`owner_id`),
    KEY `idx_category` (`category_id`),
    KEY `idx_status`   (`status`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '物品';


-- ------------------------------------------------------------
-- 4. item_image 物品图片表
-- ------------------------------------------------------------
CREATE TABLE `item_image` (
    `id`      BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `item_id` BIGINT       NOT NULL                COMMENT '物品 item.id',
    `url`     VARCHAR(255) NOT NULL                COMMENT '图片 URL',
    `sort`    INT          NOT NULL DEFAULT 0      COMMENT '排序',
    PRIMARY KEY (`id`),
    KEY `idx_item` (`item_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '物品图片';


-- ------------------------------------------------------------
-- 5. item_available_period 可租时间段表
--    出租人声明的可被租借的日期区间，可多段
-- ------------------------------------------------------------
CREATE TABLE `item_available_period` (
    `id`         BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    `item_id`    BIGINT NOT NULL                COMMENT '物品 item.id',
    `start_date` DATE   NOT NULL                COMMENT '可租开始日期（含）',
    `end_date`   DATE   NOT NULL                COMMENT '可租结束日期（含）',
    PRIMARY KEY (`id`),
    KEY `idx_item_date` (`item_id`, `start_date`, `end_date`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '可租时间段';


-- ------------------------------------------------------------
-- 6. orders 订单表
--    命名为 orders 而非 order，因为 order 是 MySQL 保留字
-- ------------------------------------------------------------
CREATE TABLE `orders` (
    `id`             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `order_no`       VARCHAR(32)   NOT NULL                COMMENT '业务单号',
    `item_id`        BIGINT        NOT NULL                COMMENT '物品 item.id',
    `owner_id`       BIGINT        NOT NULL                COMMENT '出租人（冗余，避免联表 item）',
    `renter_id`      BIGINT        NOT NULL                COMMENT '租用人 user.id',
    `start_date`     DATE          NOT NULL                COMMENT '租期开始（含）',
    `end_date`       DATE          NOT NULL                COMMENT '租期结束（含）',
    `days`           INT           NOT NULL                COMMENT '租借天数',
    `daily_price`    DECIMAL(10,2) NOT NULL                COMMENT '日租金快照',
    `rent_amount`    DECIMAL(10,2) NOT NULL                COMMENT '租金小计 = daily_price * days',
    `deposit_amount` DECIMAL(10,2) NOT NULL                COMMENT '押金快照',
    `total_amount`   DECIMAL(10,2) NOT NULL                COMMENT '合计 = rent_amount + deposit_amount',
    `status`         VARCHAR(20)   NOT NULL DEFAULT 'RESERVED'
                     COMMENT 'RESERVED/PAID/RENTING/RETURNING/FINISHED/OVERDUE/DISPUTED/CANCELLED',
    `delivery_receiver` VARCHAR(50) DEFAULT NULL           COMMENT '取件联系人姓名（出租方默认地址）',
    `delivery_phone` VARCHAR(20)   DEFAULT NULL            COMMENT '取件联系电话',
    `delivery_region` VARCHAR(100) DEFAULT NULL            COMMENT '取货所在地区',
    `delivery_address` VARCHAR(255) DEFAULT NULL           COMMENT '取货详细地址（出租方默认地址）',
    `delivery_postal_code` VARCHAR(10) DEFAULT NULL        COMMENT '取货邮编',
    `apply_remark`   VARCHAR(255)  DEFAULT NULL            COMMENT '申请留言',
    `reject_reason`  VARCHAR(255)  DEFAULT NULL            COMMENT '拒绝原因',
    `cancel_reason`  VARCHAR(255)  DEFAULT NULL            COMMENT '取消原因',
    `dispute_reason` VARCHAR(255)  DEFAULT NULL            COMMENT '争议/损坏说明',
    `finish_remark`  VARCHAR(255)  DEFAULT NULL            COMMENT '完成说明（自动验收等）',
    `created_at`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交申请时间',
    `confirmed_at`   DATETIME      DEFAULT NULL            COMMENT '出租人同意时间（押金冻结）',
    `paid_at`        DATETIME      DEFAULT NULL            COMMENT '支付时间（进入待送达）',
    `delivered_at`   DATETIME      DEFAULT NULL            COMMENT '出租人确认已送达时间（进入租用中）',
    `actual_start_date` DATE       DEFAULT NULL            COMMENT '实际起租日期（出租人逾期交货时顺延）',
    `delivery_overdue_days` INT    NOT NULL DEFAULT 0      COMMENT '出租人逾期交货天数',
    `delivery_overdue_refund` DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '出租人逾期交货应退/已退租用人费用',
    `delivery_warned_at` DATETIME  DEFAULT NULL            COMMENT '平台发出逾期交货警告时间',
    `returned_at`    DATETIME      DEFAULT NULL            COMMENT '发起归还时间（进入待验收）',
    `return_overdue_days` INT      NOT NULL DEFAULT 0      COMMENT '租用人逾期归还天数',
    `return_overdue_fee` DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '租用人逾期归还追加费用',
    `return_warned_at` DATETIME    DEFAULT NULL            COMMENT '平台发出逾期归还警告时间',
    `dispute_at`     DATETIME      DEFAULT NULL            COMMENT '进入争议时间',
    `overdue_at`     DATETIME      DEFAULT NULL            COMMENT '转为逾期时间',
    `finished_at`    DATETIME      DEFAULT NULL            COMMENT '完成时间',
    `cancelled_at`   DATETIME      DEFAULT NULL            COMMENT '取消/拒绝时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_no` (`order_no`),
    KEY `idx_item_period` (`item_id`, `start_date`, `end_date`, `status`),
    KEY `idx_renter` (`renter_id`),
    KEY `idx_owner`  (`owner_id`),
    KEY `idx_status` (`status`),
    CONSTRAINT `chk_orders_not_self` CHECK (`owner_id` <> `renter_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '订单';


-- ------------------------------------------------------------
-- 7. wallet_transaction 钱包流水表
-- ------------------------------------------------------------
CREATE TABLE `wallet_transaction` (
    `id`            BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`       BIGINT        NOT NULL                COMMENT '用户 user.id',
    `type`          VARCHAR(30)   NOT NULL
                    COMMENT 'RECHARGE/RENT_PAY/RENT_REFUND/RENT_INCOME/DEPOSIT_FREEZE/DEPOSIT_REFUND/DEPOSIT_DEDUCT/OVERDUE_FEE/OVERDUE_INCOME',
    `amount`        DECIMAL(10,2) NOT NULL                COMMENT '变动金额，正数收入、负数支出',
    `balance_after` DECIMAL(10,2) NOT NULL                COMMENT '变动后可用余额',
    `order_id`      BIGINT        DEFAULT NULL            COMMENT '关联订单，充值等无单可空',
    `remark`        VARCHAR(255)  DEFAULT NULL            COMMENT '备注',
    `created_at`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_user_time` (`user_id`, `created_at`),
    KEY `idx_order` (`order_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '钱包流水';


-- ------------------------------------------------------------
-- 8. review 双向评价表
-- ------------------------------------------------------------
CREATE TABLE `review` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `order_id`    BIGINT       NOT NULL                COMMENT '订单 orders.id',
    `reviewer_id` BIGINT       NOT NULL                COMMENT '评价人 user.id',
    `reviewee_id` BIGINT       NOT NULL                COMMENT '被评价人 user.id',
    `role`        VARCHAR(20)  NOT NULL                COMMENT '评价人身份：LENDER/RENTER',
    `score`       TINYINT      NOT NULL                COMMENT '评分 1-5',
    `content`     VARCHAR(500) DEFAULT NULL            COMMENT '评价内容',
    `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_reviewer` (`order_id`, `reviewer_id`),
    KEY `idx_reviewee` (`reviewee_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '双向评价';


-- ------------------------------------------------------------
-- 9. favorite 收藏表
-- ------------------------------------------------------------
CREATE TABLE `favorite` (
    `id`         BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`    BIGINT   NOT NULL                COMMENT '用户 user.id',
    `item_id`    BIGINT   NOT NULL                COMMENT '物品 item.id',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_item` (`user_id`, `item_id`),
    KEY `idx_item` (`item_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '收藏';


-- ------------------------------------------------------------
-- 10. credit_log 信用分变更记录
-- ------------------------------------------------------------
CREATE TABLE `credit_log` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`     BIGINT       NOT NULL,
    `delta`       INT          NOT NULL COMMENT '本次变更分值',
    `before_score` INT         NOT NULL,
    `after_score` INT          NOT NULL,
    `reason`      VARCHAR(255) NOT NULL,
    `ref_type`    VARCHAR(30)  DEFAULT NULL,
    `ref_id`      BIGINT       DEFAULT NULL,
    `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_credit_user_time` (`user_id`, `created_at`),
    KEY `idx_credit_ref` (`ref_type`, `ref_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '信用分变更记录';


-- ------------------------------------------------------------
-- 11. notification 站内通知
-- ------------------------------------------------------------
CREATE TABLE `notification` (
    `id`         BIGINT        NOT NULL AUTO_INCREMENT,
    `user_id`    BIGINT        NOT NULL,
    `type`       VARCHAR(50)   NOT NULL,
    `title`      VARCHAR(100)  NOT NULL,
    `content`    VARCHAR(500)  NOT NULL,
    `ref_type`   VARCHAR(30)   DEFAULT NULL,
    `ref_id`     BIGINT        DEFAULT NULL,
    `created_at` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `read_at`    DATETIME      DEFAULT NULL,
    PRIMARY KEY (`id`),
    KEY `idx_notification_user_read` (`user_id`, `read_at`, `id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '站内通知';


-- 常用取件地址（发布闲置时可直接选，也可存当前选点）
CREATE TABLE IF NOT EXISTS `user_address` (
    `id`             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`        BIGINT        NOT NULL                COMMENT '用户 user.id',
    `label`          VARCHAR(32)   DEFAULT '常用地址'      COMMENT '地址标签',
    `address`        VARCHAR(200)  NOT NULL                COMMENT '详细地址',
    `location`       VARCHAR(100)  DEFAULT NULL            COMMENT '取件地标',
    `latitude`       DECIMAL(10,7) DEFAULT NULL            COMMENT '纬度（GCJ-02）',
    `longitude`      DECIMAL(10,7) DEFAULT NULL            COMMENT '经度（GCJ-02）',
    `receiver_name`  VARCHAR(50)   DEFAULT NULL            COMMENT '联系人姓名',
    `receiver_phone` VARCHAR(20)   DEFAULT NULL            COMMENT '联系电话',
    `region`         VARCHAR(100)  DEFAULT NULL            COMMENT '所在地区',
    `postal_code`    VARCHAR(10)   DEFAULT NULL            COMMENT '邮编',
    `is_default`     TINYINT       NOT NULL DEFAULT 0      COMMENT '是否默认地址',
    `is_top`         TINYINT       NOT NULL DEFAULT 0      COMMENT '是否置顶',
    `created_at`     DATETIME      DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_user` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '常用收货/取件地址';


-- ------------------------------------------------------------
-- 13. 对话与关注模块（6 张表）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `chat_conversation` (
    `id`                VARCHAR(40)  NOT NULL                  COMMENT '会话主键',
    `member_id`         BIGINT       NOT NULL                  COMMENT '会话成员A user.id（较小 ID）',
    `peer_id`           BIGINT       NOT NULL                  COMMENT '会话成员B user.id（较大 ID）',
    `scenario`          VARCHAR(20)  NOT NULL DEFAULT 'preSale' COMMENT 'preSale 租前 / afterSale 租后',
    `biz_status`        VARCHAR(20)  DEFAULT NULL              COMMENT '状态文案，如 咨询中 / 待支付 / 已生效',
    `biz_type`          VARCHAR(20)  DEFAULT NULL              COMMENT '状态颜色：pending / success / closed',
    `unread_count`      INT          NOT NULL DEFAULT 0        COMMENT 'member_id 的未读数',
    `peer_unread_count` INT          NOT NULL DEFAULT 0        COMMENT 'peer_id 的未读数',
    `item_id`           BIGINT       DEFAULT NULL              COMMENT '最近关联 item.id',
    `order_id`          BIGINT       DEFAULT NULL              COMMENT '最近关联订单 orders.id',
    `created_by`        BIGINT       DEFAULT NULL              COMMENT '发起方 user.id',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_member_peer` (`member_id`, `peer_id`),
    KEY `idx_member_updated` (`member_id`, `updated_at`),
    KEY `idx_peer_updated` (`peer_id`, `updated_at`),
    KEY `idx_order` (`order_id`),
    CONSTRAINT `chk_chat_not_self` CHECK (`member_id` <> `peer_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '对话会话';

CREATE TABLE IF NOT EXISTS `chat_message` (
    `id`              VARCHAR(40)   NOT NULL                COMMENT '消息主键',
    `conversation_id` VARCHAR(40)   NOT NULL                COMMENT '所属会话',
    `sender_id`       BIGINT        DEFAULT NULL            COMMENT '发送者 user.id，系统消息为 NULL',
    `type`            VARCHAR(16)   NOT NULL                COMMENT 'text/emoji/image/product/order/contract/system',
    `text`            TEXT          DEFAULT NULL            COMMENT '文本或表情内容',
    `payload`         JSON          DEFAULT NULL            COMMENT '结构化内容（物品卡 / 租借单 / 合同）',
    `status`          VARCHAR(16)   NOT NULL DEFAULT 'sent' COMMENT 'sending/sent/failed',
    `client_msg_id`   VARCHAR(40)   DEFAULT NULL            COMMENT '客户端幂等 ID',
    `created_at`      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    KEY `idx_conv_time` (`conversation_id`, `created_at`),
    KEY `idx_client_msg` (`client_msg_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '对话消息';

CREATE TABLE IF NOT EXISTS `chat_follow` (
    `member_id`  BIGINT   NOT NULL COMMENT '本人 user.id',
    `peer_id`    BIGINT   NOT NULL COMMENT '出租方 user.id',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`member_id`, `peer_id`),
    KEY `idx_peer` (`peer_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '关注出租方';

CREATE TABLE IF NOT EXISTS `chat_conversation_hidden` (
    `user_id`         BIGINT      NOT NULL COMMENT '隐藏该会话的用户 user.id',
    `conversation_id` VARCHAR(40) NOT NULL COMMENT '被隐藏的会话 ID',
    `hidden_at`       DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`user_id`, `conversation_id`),
    KEY `idx_conv` (`conversation_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户隐藏的会话';

CREATE TABLE IF NOT EXISTS `chat_message_hidden` (
    `user_id`         BIGINT      NOT NULL COMMENT '删除该消息的用户 user.id',
    `message_id`      VARCHAR(40) NOT NULL COMMENT '被隐藏的消息 ID',
    `conversation_id` VARCHAR(40) NOT NULL COMMENT '所属会话 ID',
    `created_at`      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`user_id`, `message_id`),
    KEY `idx_user_conv` (`user_id`, `conversation_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户个人删除的消息';

CREATE TABLE IF NOT EXISTS `chat_message_recall` (
    `message_id`      VARCHAR(40) NOT NULL           COMMENT '被撤回的消息 ID',
    `conversation_id` VARCHAR(40) NOT NULL           COMMENT '所属会话 ID',
    `recalled_by`     BIGINT      NOT NULL           COMMENT '撤回人 user.id',
    `notice_hidden`   TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '重新编辑并重新发送后置 1',
    `recalled_at`     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`message_id`),
    KEY `idx_conv` (`conversation_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '消息撤回记录';

-- ============================================================
--  全部 18 张表建表完成
-- ============================================================

