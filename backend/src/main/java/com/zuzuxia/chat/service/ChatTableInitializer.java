package com.zuzuxia.chat.service;

import com.zuzuxia.mapper.Database;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;

/**
 * 启动时创建并升级对话系统所需的表结构。
 *
 * <p>升级包括：
 * <ul>
 *   <li>补齐 peer_unread_count，支持双方共用同一条用户级会话；</li>
 *   <li>清理未确认（PENDING）订单的会话绑定与非法自聊记录；</li>
 *   <li>合并同一对用户之间的多条物品会话为唯一会话，并将唯一键改为 (member_id, peer_id)。</li>
 * </ul>
 */
@Component
public class ChatTableInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ChatTableInitializer.class);

    private final DataSource dataSource;
    private final Database db;

    public ChatTableInitializer(DataSource dataSource, Database db) {
        this.dataSource = dataSource;
        this.db = db;
    }

    @Override
    public void run(ApplicationArguments args) {
        try (Connection conn = dataSource.getConnection()) {
            if (!allTablesExist(conn)) {
                ScriptUtils.executeSqlScript(conn, new ClassPathResource("db/chat-schema.sql"));
                log.info("对话系统表结构已创建（chat_conversation / chat_message / chat_follow）");
            }
            upgradeExisting();
        } catch (Exception e) {
            // 数据库账号可能没有 DDL 权限，建表可由 DBA 手动执行脚本；不影响应用启动
            log.warn("对话表初始化/升级跳过：{}", e.getMessage());
        }
    }

    private void upgradeExisting() {
        try {
            Long hasPeerUnread = db.count(
                    "select count(*) from information_schema.columns where table_schema = database() and table_name = 'chat_conversation' and column_name = 'peer_unread_count'");
            if (hasPeerUnread == null || hasPeerUnread == 0) {
                db.update("alter table chat_conversation add column peer_unread_count int not null default 0 comment 'peer_id 的未读数' after unread_count");
            }
        } catch (RuntimeException e) {
            log.warn("补充 peer_unread_count 跳过：{}", e.getMessage());
        }

        // 补充 created_by：空会话（尚无消息）只对发起方可见；存量会话保持 NULL（双方可见）
        try {
            Long hasCreatedBy = db.count(
                    "select count(*) from information_schema.columns where table_schema = database() and table_name = 'chat_conversation' and column_name = 'created_by'");
            if (hasCreatedBy == null || hasCreatedBy == 0) {
                db.update("alter table chat_conversation add column created_by bigint default null comment '发起方用户 id；无消息时仅发起方可见，NULL 表示双方可见' after order_id");
            }
        } catch (RuntimeException e) {
            log.warn("补充 created_by 跳过：{}", e.getMessage());
        }

        // 1. 删除非法的自聊会话
        try {
            db.update("delete m from chat_message m join chat_conversation c on c.id = m.conversation_id where c.member_id = c.peer_id");
            db.update("delete from chat_conversation where member_id = peer_id");
        } catch (RuntimeException e) {
            log.warn("清理自聊会话跳过：{}", e.getMessage());
        }

        // 2. 出租方未确认（PENDING）的订单不进入会话：解除关联并清理无消息的空会话
        try {
            db.update("update chat_conversation c join orders o on o.id = c.order_id set c.order_id = null where o.status = 'PENDING'");
        } catch (RuntimeException e) {
            log.warn("清理未确认订单会话绑定跳过：{}", e.getMessage());
        }

        // 3. 先移除旧的三元唯一键，避免合并/翻转 member_id 与 peer_id 时触发唯一索引冲突
        try {
            Long oldIdx = db.count(
                    "select count(*) from information_schema.statistics where table_schema = database() and table_name = 'chat_conversation' and index_name = 'uk_member_peer_item'");
            if (oldIdx != null && oldIdx > 0) {
                db.update("alter table chat_conversation drop index uk_member_peer_item");
            }
        } catch (RuntimeException e) {
            log.warn("移除旧索引 uk_member_peer_item 跳过：{}", e.getMessage());
        }

        // 4. 按用户对合并重复会话（规范化 member_id < peer_id）
        try {
            List<Map<String, Object>> all = db.rows("select id, member_id, peer_id, unread_count, peer_unread_count from chat_conversation order by updated_at desc, id desc");
            Map<String, String> keeper = new HashMap<>();
            for (Map<String, Object> row : all) {
                String id = String.valueOf(row.get("id"));
                long m = ((Number) row.get("memberId")).longValue();
                long p = ((Number) row.get("peerId")).longValue();
                long low = Math.min(m, p);
                long high = Math.max(m, p);
                String pairKey = low + ":" + high;
                if (!keeper.containsKey(pairKey)) {
                    keeper.put(pairKey, id);
                    if (m > p) {
                        int u1 = row.get("unreadCount") instanceof Number n ? n.intValue() : 0;
                        int u2 = row.get("peerUnreadCount") instanceof Number n ? n.intValue() : 0;
                        db.update("update chat_conversation set member_id=?, peer_id=?, unread_count=?, peer_unread_count=? where id=?",
                                low, high, u2, u1, id);
                    }
                } else {
                    String targetId = keeper.get(pairKey);
                    db.update("update chat_message set conversation_id=? where conversation_id=?", targetId, id);
                    db.update("delete from chat_conversation where id=?", id);
                }
            }
        } catch (RuntimeException e) {
            log.warn("合并重复用户会话跳过：{}", e.getMessage());
        }

        // 5. 建立以用户为单位的唯一键 uk_member_peer (member_id, peer_id) 与非自聊约束
        try {
            Long newIdx = db.count(
                    "select count(*) from information_schema.statistics where table_schema = database() and table_name = 'chat_conversation' and index_name = 'uk_member_peer'");
            if (newIdx == null || newIdx == 0) {
                db.update("alter table chat_conversation add unique key uk_member_peer (member_id, peer_id)");
            }
            Long hasChk = db.count(
                    "select count(*) from information_schema.table_constraints where table_schema = database() and table_name = 'chat_conversation' and constraint_name = 'chk_chat_not_self'");
            if (hasChk == null || hasChk == 0) {
                db.update("alter table chat_conversation add constraint chk_chat_not_self check (member_id <> peer_id)");
            }
        } catch (RuntimeException e) {
            log.warn("升级 chat_conversation 索引跳过：{}", e.getMessage());
        }
        // 6. 补建会话隐藏、个人删除消息、消息撤回记录表（保证 chat_message 原数据只增不改）
        try {
            db.update("""
                    CREATE TABLE IF NOT EXISTS `chat_conversation_hidden` (
                        `user_id`         BIGINT      NOT NULL COMMENT '隐藏该会话的用户 user.id',
                        `conversation_id` VARCHAR(40) NOT NULL COMMENT '被隐藏的会话 ID',
                        `hidden_at`       DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
                        PRIMARY KEY (`user_id`, `conversation_id`),
                        KEY `idx_conv` (`conversation_id`)
                    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户隐藏的会话（不清除聊天记录）'
                    """);
            db.update("""
                    CREATE TABLE IF NOT EXISTS `chat_message_hidden` (
                        `user_id`         BIGINT      NOT NULL COMMENT '删除该消息的用户 user.id',
                        `message_id`      VARCHAR(40) NOT NULL COMMENT '被隐藏的消息 ID',
                        `conversation_id` VARCHAR(40) NOT NULL COMMENT '所属会话 ID',
                        `created_at`      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
                        PRIMARY KEY (`user_id`, `message_id`),
                        KEY `idx_user_conv` (`user_id`, `conversation_id`)
                    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户个人删除的消息（仅本人界面隐藏）'
                    """);
            db.update("""
                    CREATE TABLE IF NOT EXISTS `chat_message_recall` (
                        `message_id`      VARCHAR(40) NOT NULL           COMMENT '被撤回的消息 ID',
                        `conversation_id` VARCHAR(40) NOT NULL           COMMENT '所属会话 ID',
                        `recalled_by`     BIGINT      NOT NULL           COMMENT '撤回人 user.id',
                        `notice_hidden`   TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '重新编辑并重新发送后置 1，隐藏撤回提示',
                        `recalled_at`     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
                        PRIMARY KEY (`message_id`),
                        KEY `idx_conv` (`conversation_id`)
                    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '消息撤回记录（不修改 chat_message 原始记录）'
                    """);
        } catch (RuntimeException e) {
            log.warn("补充会话隐藏/消息删除/消息撤回表跳过：{}", e.getMessage());
        }
    }

    private boolean allTablesExist(Connection conn) throws java.sql.SQLException {
        for (String name : List.of(
                "chat_conversation", "chat_message", "chat_follow",
                "chat_conversation_hidden", "chat_message_hidden", "chat_message_recall")) {
            try (java.sql.ResultSet rs = conn.getMetaData()
                    .getTables(conn.getCatalog(), null, name, null)) {
                if (!rs.next()) {
                    return false;
                }
            }
        }
        return true;
    }
}
