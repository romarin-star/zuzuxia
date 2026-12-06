package com.zuzuxia.chat.repository;

import com.zuzuxia.mapper.Database;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * 会话表访问（以用户为单位：任意两位用户之间只保留一条规范化会话 member_id < peer_id）。
 *
 * <p>会话只存 item_id / order_id 两个外键，物品首图与租借单信息一律 JOIN 既有表实时获取；
 * 出租方未确认（PENDING）的订单不关联到会话中。
 */
@Repository
public class ChatConversationRepository {

    private static final String ACTIVE_ORDER_STATUSES = "('PENDING','RESERVED','PAID','RENTING','RETURNING','OVERDUE','DISPUTED')";

    /** 会话 + 物品（含首图与分类）+ 已确认租借单的联合视图 */
    private static final String SELECT_WITH_REFS = """
            select c.*,
                   coalesce(c.item_id, o.item_id) as resolved_item_id,
                   i.title          as item_title,
                   i.daily_price    as item_price,
                   i.deposit        as item_deposit,
                   i.category_id    as item_category_id,
                   cat.name         as item_category_name,
                   coalesce(nullif(i.cover_image, ''),
                            (select im.url from item_image im where im.item_id = i.id order by im.sort asc, im.id asc limit 1)) as item_cover,
                   o.order_no       as order_no,
                   o.status         as order_status,
                   o.start_date     as start_date,
                   o.end_date       as end_date,
                   o.days           as days,
                   o.rent_amount    as rent_amount,
                   o.deposit_amount as order_deposit
              from chat_conversation c
              left join orders o on o.id = c.order_id and o.status <> 'PENDING'
              left join item   i on i.id = coalesce(c.item_id, o.item_id)
              left join category cat on cat.id = i.category_id
            """;

    private final Database db;

    public ChatConversationRepository(Database db) {
        this.db = db;
    }

    /**
     * 会话对某用户可见：已有消息，或该用户是发起方，或为双方可见的存量会话（created_by 为 NULL），
     * 且该用户未主动从会话列表中隐藏该会话。
     */
    private static final String VISIBLE_TO_VIEWER =
            " and (c.created_by is null or c.created_by = ? or exists (select 1 from chat_message cm where cm.conversation_id = c.id))"
            + " and not exists (select 1 from chat_conversation_hidden h where h.user_id = ? and h.conversation_id = c.id)";

    /** 本人参与且可见的全部用户级会话，按最近活跃降序 */
    public List<Map<String, Object>> listByMember(long userId) {
        return db.rows(SELECT_WITH_REFS + " where (c.member_id=? or c.peer_id=?) and c.member_id <> c.peer_id"
                        + VISIBLE_TO_VIEWER + " order by c.updated_at desc",
                userId, userId, userId, userId);
    }

    /** 仅对指定用户隐藏会话列表项（不删除会话与历史消息） */
    public void hideForUser(long userId, String conversationId) {
        db.update("""
                insert into chat_conversation_hidden (user_id, conversation_id, hidden_at)
                values (?, ?, current_timestamp(3))
                on duplicate key update hidden_at = current_timestamp(3)
                """, userId, conversationId);
    }

    /** 恢复指定用户对该会话的可见性（例如用户再次发起聊天） */
    public void unhideForUser(long userId, String conversationId) {
        db.update("delete from chat_conversation_hidden where user_id=? and conversation_id=?",
                userId, conversationId);
    }

    /** 恢复会话对双方的可见性（例如有新消息或订单更新） */
    public void unhideForAll(String conversationId) {
        db.update("delete from chat_conversation_hidden where conversation_id=?", conversationId);
    }

    /** 会话是否已有任何消息 */
    public boolean hasMessages(String conversationId) {
        return db.count("select count(*) from chat_message where conversation_id=?", conversationId) > 0;
    }

    /** 另一方也主动打开了该会话：改为双方可见 */
    public void markVisibleToBoth(String conversationId) {
        db.update("update chat_conversation set created_by=null where id=?", conversationId);
    }

    public Map<String, Object> find(String id) {
        return db.one(SELECT_WITH_REFS + " where c.id=?", id);
    }

    /** 两位用户之间只保留一条会话（规范化 member_id < peer_id） */
    public Map<String, Object> findExisting(long userA, long userB) {
        long low = Math.min(userA, userB);
        long high = Math.max(userA, userB);
        return db.one(SELECT_WITH_REFS + " where c.member_id=? and c.peer_id=?", low, high);
    }

    /** 搜索：对方昵称 / 物品标题 / 租借单号 */
    public List<Map<String, Object>> search(long userId, String keyword) {
        String like = "%" + keyword + "%";
        return db.rows(SELECT_WITH_REFS + """
                  join user u on u.id = case when c.member_id=? then c.peer_id else c.member_id end
                 where (c.member_id=? or c.peer_id=?) and c.member_id <> c.peer_id
                   and (u.nickname like ? or u.username like ? or i.title like ? or o.order_no like ?)
                   and (c.created_by is null or c.created_by = ? or exists (select 1 from chat_message cm where cm.conversation_id = c.id))
                   and not exists (select 1 from chat_conversation_hidden h where h.user_id = ? and h.conversation_id = c.id)
                 order by c.updated_at desc
                """, userId, userId, userId, like, like, like, like, userId, userId);
    }

    /**
     * @param createdBy 发起方；为 null 时双方立即可见（如系统因订单创建的会话）
     */
    public void insert(String id, long userA, long userB, String scenario,
                       String bizStatus, String bizType, Long itemId, Long orderId, Long createdBy) {
        long low = Math.min(userA, userB);
        long high = Math.max(userA, userB);
        db.update("""
                        insert into chat_conversation
                          (id, member_id, peer_id, scenario, biz_status, biz_type, unread_count, peer_unread_count, item_id, order_id, created_by)
                        values (?,?,?,?,?,?,?,?,?,?,?)
                        """,
                id, low, high, scenario, bizStatus, bizType, 0, 0, itemId, orderId, createdBy);
    }

    /** 更新上下文物品（当老会话收到新商品咨询时） */
    public void updateItem(String conversationId, Long itemId) {
        if (itemId == null) return;
        db.update("update chat_conversation set item_id=?, updated_at=current_timestamp where id=?", itemId, conversationId);
    }

    /** 收到新消息：更新时间、解除仅发起方可见标记，并仅递增接收方的未读数 */
    public void touch(String conversationId, Long recipientUserId, int unreadDelta) {
        if (unreadDelta <= 0 || recipientUserId == null) {
            db.update("update chat_conversation set created_by=null, updated_at=current_timestamp where id=?", conversationId);
            return;
        }
        db.update("""
                update chat_conversation
                   set created_by = null,
                       updated_at = current_timestamp,
                       unread_count = case when member_id = ? then greatest(unread_count + ?, 0) else unread_count end,
                       peer_unread_count = case when peer_id = ? then greatest(peer_unread_count + ?, 0) else peer_unread_count end
                 where id = ?
                """, recipientUserId, unreadDelta, recipientUserId, unreadDelta, conversationId);
    }

    /** 将指定用户在会话中的未读数清零 */
    public void markRead(String conversationId, long userId) {
        db.update("""
                update chat_conversation
                   set unread_count = case when member_id = ? then 0 else unread_count end,
                       peer_unread_count = case when peer_id = ? then 0 else peer_unread_count end
                 where id = ?
                """, userId, userId, conversationId);
    }

    /**
     * 绑定已确认的租借单并更新会话最新物品与状态文案。
     */
    public void attachOrder(String conversationId, long orderId, Long itemId, String bizStatus, String bizType) {
        db.update("""
                        update chat_conversation
                           set order_id=?, item_id=coalesce(?, item_id), scenario='afterSale', biz_status=?, biz_type=?, created_by=null, updated_at=current_timestamp
                         where id=?
                        """, orderId, itemId, bizStatus, bizType, conversationId);
    }

    /** 订单后续状态变更时同步刷新已绑定会话的状态标签 */
    public void updateStatusByOrder(long orderId, String bizStatus, String bizType) {
        db.update("update chat_conversation set biz_status=?, biz_type=? where order_id=?", bizStatus, bizType, orderId);
    }

    /** 查找绑定了指定订单的会话成员，供定向 SSE 推送 */
    public List<Map<String, Object>> findMembersByOrder(long orderId) {
        return db.rows("select id, member_id, peer_id from chat_conversation where order_id=?", orderId);
    }

    /** 出租方的当前可租物品数，用于资料卡展示 */
    public long onlineItemCount(long peerId) {
        return db.count(
                "select count(*) from item i where i.owner_id=? and i.status='ON_SHELF' and not exists (select 1 from orders o where o.item_id=i.id and o.status in " + ACTIVE_ORDER_STATUSES + ")",
                peerId);
    }
}
