package com.zuzuxia.chat.repository;

import com.zuzuxia.mapper.Database;
import org.springframework.stereotype.Repository;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 消息表访问。
 *
 * <p>分页采用游标：以 beforeId 为锚点向前取一页，避免新消息写入时出现重复或漏读。
 */
@Repository
public class ChatMessageRepository {

    private final Database db;

    public ChatMessageRepository(Database db) {
        this.db = db;
    }

    private static final String SELECT_WITH_RECALL = """
            select m.*,
                   r.recalled_by as recalled_by,
                   r.notice_hidden as notice_hidden,
                   coalesce(nullif(ru.nickname, ''), ru.username) as recalled_by_name
              from chat_message m
              left join chat_message_recall r on r.message_id = m.id
              left join user ru on ru.id = r.recalled_by
            """;

    /**
     * 取一页消息（内部多取一条用于判断 hasMore），按时间正序返回。
     * 自动过滤当前用户隐藏（删除）的消息，以及重新编辑后已隐藏提示的撤回消息。
     *
     * @param viewerId 当前查看者 user.id
     * @param beforeId 为 null 时取最新一页
     * @param limit    期望条数
     */
    public List<Map<String, Object>> page(String conversationId, long viewerId, String beforeId, int limit) {
        List<Map<String, Object>> rows;

        if (beforeId == null || beforeId.isBlank()) {
            rows = db.rows(SELECT_WITH_RECALL + """
                    where m.conversation_id=?
                      and not exists (select 1 from chat_message_hidden h where h.user_id=? and h.message_id=m.id)
                      and (r.message_id is null or r.notice_hidden = 0)
                    order by m.created_at desc, m.id desc limit ?
                    """, conversationId, viewerId, limit + 1);
        } else {
            rows = db.rows(SELECT_WITH_RECALL + """
                    where m.conversation_id=?
                      and not exists (select 1 from chat_message_hidden h where h.user_id=? and h.message_id=m.id)
                      and (r.message_id is null or r.notice_hidden = 0)
                      and (m.created_at, m.id) < (select created_at, id from chat_message where id=?)
                    order by m.created_at desc, m.id desc limit ?
                    """, conversationId, viewerId, beforeId, limit + 1);
        }

        Collections.reverse(rows);   // 转为正序，前端直接顺序渲染
        return rows;
    }

    public Map<String, Object> find(String id) {
        return db.one("select * from chat_message where id=?", id);
    }

    /** 客户端幂等：同一 clientMsgId 只落一条 */
    public Map<String, Object> findByClientMsgId(String conversationId, String clientMsgId) {
        if (clientMsgId == null || clientMsgId.isBlank()) {
            return null;
        }
        return db.one("select * from chat_message where conversation_id=? and client_msg_id=?",
                conversationId, clientMsgId);
    }

    public void insert(String id, String conversationId, Long senderId, String type,
                       String text, String payloadJson, String clientMsgId) {
        db.update("""
                        insert into chat_message
                          (id, conversation_id, sender_id, type, text, payload, status, client_msg_id)
                        values (?,?,?,?,?,?,?,?)
                        """,
                id, conversationId, senderId, type, text, payloadJson, "sent", clientMsgId);
    }

    /** 仅对当前用户隐藏（删除）某条消息，chat_message 表不做修改或删除 */
    public void hideForUser(long userId, String conversationId, String messageId) {
        db.update("""
                insert ignore into chat_message_hidden (user_id, message_id, conversation_id)
                values (?, ?, ?)
                """, userId, messageId, conversationId);
    }

    /** 记录撤回状态（不修改 chat_message 原数据） */
    public void markRecalled(String messageId, String conversationId, long recalledBy) {
        db.update("""
                insert into chat_message_recall (message_id, conversation_id, recalled_by, notice_hidden)
                values (?, ?, ?, 0)
                on duplicate key update recalled_at = recalled_at
                """, messageId, conversationId, recalledBy);
    }

    /** 撤回方重新编辑并重新发出消息后，隐藏该条撤回提示小字（仍不修改 chat_message） */
    public int dismissRecallNotice(String messageId, String conversationId, long recalledBy) {
        return db.update("""
                update chat_message_recall
                   set notice_hidden = 1
                 where message_id = ? and conversation_id = ? and recalled_by = ? and notice_hidden = 0
                """, messageId, conversationId, recalledBy);
    }

    /** 会话内对当前用户可见的最后一条消息，用于列表预览 */
    public Map<String, Object> latest(String conversationId, long viewerId) {
        return db.one(SELECT_WITH_RECALL + """
                where m.conversation_id=?
                  and not exists (select 1 from chat_message_hidden h where h.user_id=? and h.message_id=m.id)
                  and (r.message_id is null or r.notice_hidden = 0)
                order by m.created_at desc, m.id desc limit 1
                """, conversationId, viewerId);
    }
}
