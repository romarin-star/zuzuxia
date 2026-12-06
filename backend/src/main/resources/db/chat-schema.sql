-- ============================================================================
--  对话系统表结构（增量脚本）
--
--  仅新增三张与聊天相关的表，不改动 user / item / orders / wallet_transaction
--  等任何既有表，也不修改既有数据。
--
--  设计原则：不冗余存储业务数据。
--  会话表只保存 item_id 与 order_id 两个外键，物品标题/日租金/押金、
--  租期/租金/订单状态等一律查询时 JOIN item、orders 实时获取。
--
--  幂等：全部使用 CREATE TABLE IF NOT EXISTS，可重复执行。
-- ============================================================================

-- 会话：一行表示「两位用户之间」的唯一会话（以用户为单位，member_id < peer_id）
CREATE TABLE IF NOT EXISTS `chat_conversation` (
    `id`                VARCHAR(40)  NOT NULL                  COMMENT '会话主键',
    `member_id`         BIGINT       NOT NULL                  COMMENT '会话成员A user.id（较小 ID）',
    `peer_id`           BIGINT       NOT NULL                  COMMENT '会话成员B user.id（较大 ID）',
    `scenario`          VARCHAR(20)  NOT NULL DEFAULT 'preSale' COMMENT 'preSale 租前 / afterSale 租后',
    `biz_status`        VARCHAR(20)  DEFAULT NULL              COMMENT '状态文案，如 咨询中 / 待支付 / 已生效',
    `biz_type`          VARCHAR(20)  DEFAULT NULL              COMMENT '状态颜色：pending / success / closed',
    `unread_count`      INT          NOT NULL DEFAULT 0        COMMENT 'member_id 的未读数',
    `peer_unread_count` INT          NOT NULL DEFAULT 0        COMMENT 'peer_id 的未读数',
    `item_id`           BIGINT       DEFAULT NULL              COMMENT '最近关联 item.id；物品信息取自 item 表',
    `order_id`          BIGINT       DEFAULT NULL              COMMENT '最近已确认订单 orders.id；未确认订单不入会话',
    `created_by`        BIGINT       DEFAULT NULL              COMMENT '发起方用户 id；无消息时仅发起方可见，NULL 表示双方可见',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_member_peer` (`member_id`, `peer_id`),
    KEY `idx_member_updated` (`member_id`, `updated_at`),
    KEY `idx_peer_updated` (`peer_id`, `updated_at`),
    KEY `idx_order` (`order_id`),
    CONSTRAINT `chk_chat_not_self` CHECK (`member_id` <> `peer_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '对话会话';

-- 消息：text / emoji / product / order / contract / system 六类共用一张表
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

-- 关注：本人 ↔ 出租方 的多对多关系
CREATE TABLE IF NOT EXISTS `chat_follow` (
    `member_id`  BIGINT   NOT NULL COMMENT '本人 user.id',
    `peer_id`    BIGINT   NOT NULL COMMENT '出租方 user.id',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`member_id`, `peer_id`),
    KEY `idx_peer` (`peer_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '关注出租方';

-- 会话隐藏：用户从消息列表删除会话后仅隐藏列表项，不清除历史对话记录
CREATE TABLE IF NOT EXISTS `chat_conversation_hidden` (
    `user_id`         BIGINT      NOT NULL COMMENT '隐藏该会话的用户 user.id',
    `conversation_id` VARCHAR(40) NOT NULL COMMENT '被隐藏的会话 ID',
    `hidden_at`       DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`user_id`, `conversation_id`),
    KEY `idx_conv` (`conversation_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户隐藏的会话（不清除聊天记录）';

-- 消息隐藏：用户删除自己发出的消息后仅本人界面不显示，原表 chat_message 保留
CREATE TABLE IF NOT EXISTS `chat_message_hidden` (
    `user_id`         BIGINT      NOT NULL COMMENT '删除该消息的用户 user.id',
    `message_id`      VARCHAR(40) NOT NULL COMMENT '被隐藏的消息 ID',
    `conversation_id` VARCHAR(40) NOT NULL COMMENT '所属会话 ID',
    `created_at`      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`user_id`, `message_id`),
    KEY `idx_user_conv` (`user_id`, `conversation_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户个人删除的消息（仅本人界面隐藏）';

-- 消息撤回记录：不修改 chat_message 原始数据；重新编辑发出后隐藏撤回提示
CREATE TABLE IF NOT EXISTS `chat_message_recall` (
    `message_id`      VARCHAR(40) NOT NULL           COMMENT '被撤回的消息 ID',
    `conversation_id` VARCHAR(40) NOT NULL           COMMENT '所属会话 ID',
    `recalled_by`     BIGINT      NOT NULL           COMMENT '撤回人 user.id',
    `notice_hidden`   TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '重新编辑并重新发送后置 1，隐藏撤回提示',
    `recalled_at`     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`message_id`),
    KEY `idx_conv` (`conversation_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '消息撤回记录（不修改 chat_message 原始记录）';
