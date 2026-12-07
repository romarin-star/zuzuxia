package com.zuzuxia.chat.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zuzuxia.chat.domain.BizStatus;
import com.zuzuxia.chat.domain.ChatMessage;
import com.zuzuxia.chat.domain.ChatUser;
import com.zuzuxia.chat.domain.Conversation;
import com.zuzuxia.chat.domain.MessageType;
import com.zuzuxia.chat.repository.ChatConversationRepository;
import com.zuzuxia.chat.repository.ChatFollowRepository;
import com.zuzuxia.chat.repository.ChatMessageRepository;
import com.zuzuxia.common.BizException;
import com.zuzuxia.mapper.Database;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.zuzuxia.common.ResultCode.CONVERSATION_NOT_FOUND;
import static com.zuzuxia.common.ResultCode.FORBIDDEN;
import static com.zuzuxia.common.ResultCode.MESSAGE_NOT_FOUND;
import static com.zuzuxia.common.ResultCode.NOT_CONVERSATION_MEMBER;
import static com.zuzuxia.common.ResultCode.NOT_FOUND;
import static com.zuzuxia.common.ResultCode.PARAM_ERROR;

/**
 * 对话核心业务（以用户为单位，两位用户共用唯一会话）。
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final Database db;
    private final ChatConversationRepository conversations;
    private final ChatMessageRepository messages;
    private final ChatFollowRepository follows;
    private final PushService push;
    private final ObjectMapper json;

    public ChatService(Database db, ChatConversationRepository conversations,
                       ChatMessageRepository messages, ChatFollowRepository follows,
                       PushService push, ObjectMapper json) {
        this.db = db;
        this.conversations = conversations;
        this.messages = messages;
        this.follows = follows;
        this.push = push;
        this.json = json;
    }

    /* ------------------------------ 读 ------------------------------ */

    public List<Conversation> listConversations(long viewerId) {
        return conversations.listByMember(viewerId).stream().map(row -> toConversation(row, viewerId)).toList();
    }

    public Conversation getConversation(String id, long viewerId) {
        return toConversation(requireOwned(id, viewerId), viewerId);
    }

    public Map<String, Object> getMessages(String conversationId, long viewerId, String before, int limit) {
        requireOwned(conversationId, viewerId);
        int size = Math.min(Math.max(limit, 1), 100);

        List<Map<String, Object>> rows = messages.page(conversationId, viewerId, before, size);
        boolean hasMore = rows.size() > size;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(rows.size() - size, rows.size()));
        }

        List<ChatMessage> list = rows.stream().map(row -> toMessage(row, viewerId)).toList();
        list = enrichOrderMessages(list, viewerId);
        return Map.of("messages", list, "hasMore", hasMore, "viewerId", viewerId);
    }

    private static final Set<String> PAID_ORDER_STATUSES = Set.of(
            "PAID", "RENTING", "RETURNING", "OVERDUE", "DISPUTED", "FINISHED");

    /**
     * 以数据库 orders 表为唯一数据源，实时刷新聊天内所有订单/合同卡片的状态，
     * 保证与订单中心、会话列表、顶部上下文条显示完全一致。
     */
    private List<ChatMessage> enrichOrderMessages(List<ChatMessage> list, long viewerId) {
        Set<Long> dbIds = new LinkedHashSet<>();
        Set<String> orderNos = new LinkedHashSet<>();
        for (ChatMessage m : list) {
            if (m.recalled() || (m.type() != MessageType.ORDER && m.type() != MessageType.CONTRACT) || m.payload() == null) continue;
            Object dbId = m.payload().get("orderDbId");
            if (dbId instanceof Number n) {
                dbIds.add(n.longValue());
            } else if (dbId != null && String.valueOf(dbId).matches("\\d+")) {
                dbIds.add(Long.parseLong(String.valueOf(dbId)));
            }
            Object no = m.type() == MessageType.CONTRACT ? m.payload().get("contractId") : m.payload().get("orderId");
            if (no != null && !String.valueOf(no).isBlank()) {
                orderNos.add(String.valueOf(no));
            }
        }
        if (dbIds.isEmpty() && orderNos.isEmpty()) {
            return list;
        }

        List<String> clauses = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (!dbIds.isEmpty()) {
            clauses.add("id in (" + dbIds.stream().map(x -> "?").collect(Collectors.joining(",")) + ")");
            args.addAll(dbIds);
        }
        if (!orderNos.isEmpty()) {
            clauses.add("order_no in (" + orderNos.stream().map(x -> "?").collect(Collectors.joining(",")) + ")");
            args.addAll(orderNos);
        }
        List<Map<String, Object>> orders = db.rows(
                "select id, order_no, owner_id, renter_id, status, start_date, end_date, paid_at from orders where "
                        + String.join(" or ", clauses),
                args.toArray());
        if (orders.isEmpty()) {
            return list;
        }

        Map<Long, Map<String, Object>> orderById = new HashMap<>();
        Map<String, Map<String, Object>> orderByNo = new HashMap<>();
        for (Map<String, Object> o : orders) {
            if (o.get("id") instanceof Number n) orderById.put(n.longValue(), o);
            if (o.get("orderNo") != null) orderByNo.put(String.valueOf(o.get("orderNo")), o);
        }

        List<ChatMessage> enriched = new ArrayList<>(list.size());
        for (ChatMessage m : list) {
            if (m.recalled() || (m.type() != MessageType.ORDER && m.type() != MessageType.CONTRACT) || m.payload() == null) {
                enriched.add(m);
                continue;
            }
            Map<String, Object> order = null;
            Object dbId = m.payload().get("orderDbId");
            if (dbId instanceof Number n) {
                order = orderById.get(n.longValue());
            } else if (dbId != null && String.valueOf(dbId).matches("\\d+")) {
                order = orderById.get(Long.parseLong(String.valueOf(dbId)));
            }
            if (order == null) {
                Object no = m.type() == MessageType.CONTRACT ? m.payload().get("contractId") : m.payload().get("orderId");
                if (no != null) order = orderByNo.get(String.valueOf(no));
            }
            if (order == null || order.get("status") == null) {
                enriched.add(m);
                continue;
            }

            String liveCode = String.valueOf(order.get("status"));
            long ownerId = number(order.get("ownerId"));
            long renterId = number(order.get("renterId"));
            Map<String, Object> nextPayload = new LinkedHashMap<>(m.payload());
            nextPayload.put("orderDbId", number(order.get("id")));
            if (ownerId > 0) nextPayload.put("ownerId", ownerId);
            if (renterId > 0) nextPayload.put("renterId", renterId);
            nextPayload.put("orderStatusCode", liveCode);
            nextPayload.put("status", statusText(liveCode));
            nextPayload.put("paid", PAID_ORDER_STATUSES.contains(liveCode));
            if (order.get("startDate") != null) nextPayload.put("rawStartDate", String.valueOf(order.get("startDate")));
            if (order.get("endDate") != null) nextPayload.put("rawEndDate", String.valueOf(order.get("endDate")));
            boolean hidePayAction = !"RESERVED".equals(liveCode) || (renterId > 0 && viewerId != renterId);
            if (m.type() == MessageType.ORDER && hidePayAction && nextPayload.get("actions") instanceof List<?> rawActions) {
                List<Object> filtered = new ArrayList<>();
                for (Object a : rawActions) {
                    if (a instanceof Map<?, ?> am && "pay".equals(String.valueOf(am.get("key")))) continue;
                    filtered.add(a);
                }
                nextPayload.put("actions", filtered);
            }
            enriched.add(new ChatMessage(
                    m.id(), m.conversationId(), m.senderId(), m.type(),
                    m.text(), nextPayload, m.createdAt(), m.status(), m.clientMsgId()));
        }
        return enriched;
    }

    public List<Conversation> search(long viewerId, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return listConversations(viewerId);
        }
        return conversations.search(viewerId, keyword.trim()).stream()
                .map(row -> toConversation(row, viewerId)).toList();
    }

    /* ------------------------------ 写 ------------------------------ */

    private static final Set<MessageType> PROTECTED_TYPES = Set.of(
            MessageType.SYSTEM, MessageType.ORDER, MessageType.CONTRACT);
    /** 允许撤回的时间窗口：2 分钟 */
    private static final long RECALL_WINDOW_MILLIS = 2L * 60 * 1000;

    @Transactional
    public ChatMessage send(String conversationId, long senderId, SendMessageCommand cmd) {
        Map<String, Object> conv = requireOwned(conversationId, senderId);

        Map<String, Object> exist = messages.findByClientMsgId(conversationId, cmd.clientMsgId());
        if (exist != null) {
            return toMessage(exist, senderId);
        }

        long recipientId = otherUser(conv, senderId);
        MessageType type = cmd.type() == null ? MessageType.TEXT : cmd.type();
        ChatMessage saved = appendForRecipient(conversationId, senderId, recipientId, type, cmd.text(), cmd.payload(), cmd.clientMsgId(), 1);

        // 若本次发送源自某条撤回消息的「重新编辑」，则隐藏该条撤回提示（不修改 chat_message 原数据）
        String reeditId = cmd.reeditMessageId();
        if (reeditId != null && !reeditId.isBlank()) {
            int updated = messages.dismissRecallNotice(reeditId.trim(), conversationId, senderId);
            if (updated > 0) {
                publishAfterCommit("recall_dismiss",
                        Map.of("conversationId", conversationId, "messageId", reeditId.trim()),
                        number(conv.get("memberId")), number(conv.get("peerId")));
            }
        }
        return saved;
    }

    /**
     * 追加一条消息并在事务提交后定向推送给会话双方，仅对接收方增加未读数。
     */
    @Transactional
    public ChatMessage appendForRecipient(String conversationId, Long senderId, Long recipientUserId,
                                          MessageType type, String text, Map<String, Object> payload,
                                          String clientMsgId, int unreadDelta) {
        String id = "m_" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        String payloadJson = payload == null ? null : writeJson(payload);

        messages.insert(id, conversationId, senderId, type.toJson(), text, payloadJson, clientMsgId);
        conversations.unhideForAll(conversationId);
        conversations.touch(conversationId, recipientUserId, unreadDelta);

        ChatMessage message = toMessage(messages.find(id), senderId);
        Map<String, Object> conv = conversations.find(conversationId);
        if (conv != null) {
            publishAfterCommit("message", message, number(conv.get("memberId")), number(conv.get("peerId")));
        } else {
            publishAfterCommit("message", message, senderId, recipientUserId);
        }
        return message;
    }

    public void markRead(String conversationId, long viewerId) {
        requireOwned(conversationId, viewerId);
        conversations.markRead(conversationId, viewerId);
        publishAfterCommit("read", Map.of("conversationId", conversationId, "userId", viewerId), viewerId);
    }

    /**
     * 从当前用户的消息列表中删除（隐藏）会话：不清除历史聊天记录，也不影响对方。
     */
    @Transactional
    public void deleteConversation(String conversationId, long viewerId) {
        requireOwned(conversationId, viewerId);
        conversations.hideForUser(viewerId, conversationId);
        conversations.markRead(conversationId, viewerId);
        publishAfterCommit("conversation_hidden",
                Map.of("conversationId", conversationId, "userId", viewerId), viewerId);
    }

    /**
     * 删除自己发出的消息：仅在本人聊天界面隐藏，chat_message 数据库记录不做任何修改或删除。
     * 租赁信息（ORDER）、租赁合同（CONTRACT）及系统消息（SYSTEM）不可删除。
     */
    @Transactional
    public void deleteMessageForSelf(String conversationId, long viewerId, String messageId) {
        requireOwned(conversationId, viewerId);
        Map<String, Object> message = messages.find(messageId);
        if (message == null || !conversationId.equals(message.get("conversationId"))) {
            throw BizException.of(MESSAGE_NOT_FOUND);
        }
        Object sender = message.get("senderId");
        if (sender == null || number(sender) != viewerId) {
            throw BizException.of(FORBIDDEN, "只能删除自己发出的消息");
        }
        MessageType type = MessageType.fromJson(String.valueOf(message.get("type")));
        if (PROTECTED_TYPES.contains(type)) {
            throw BizException.of(PARAM_ERROR, "租赁信息、租赁合同及系统消息不可删除");
        }
        messages.hideForUser(viewerId, conversationId, messageId);
        publishAfterCommit("message_deleted",
                Map.of("conversationId", conversationId, "messageId", messageId, "userId", viewerId), viewerId);
    }

    /**
     * 撤回自己发出的消息：不修改 chat_message 原始数据，仅写入撤回记录表；
     * 双方在原消息位置看到撤回提示小字，撤回方可点击「重新编辑」。
     * 租赁信息（ORDER）、租赁合同（CONTRACT）及系统消息（SYSTEM）不可撤回。
     */
    @Transactional
    public Map<String, Object> recall(String conversationId, long viewerId, String messageId) {
        Map<String, Object> conv = requireOwned(conversationId, viewerId);
        Map<String, Object> message = messages.find(messageId);
        if (message == null || !conversationId.equals(message.get("conversationId"))) {
            throw BizException.of(MESSAGE_NOT_FOUND);
        }
        Object sender = message.get("senderId");
        if (sender == null || number(sender) != viewerId) {
            throw BizException.of(FORBIDDEN, "只能撤回自己发出的消息");
        }
        MessageType type = MessageType.fromJson(String.valueOf(message.get("type")));
        if (PROTECTED_TYPES.contains(type)) {
            throw BizException.of(PARAM_ERROR, "租赁信息、租赁合同及系统消息不可撤回");
        }
        long sentAt = millis(message.get("createdAt"));
        if (System.currentTimeMillis() - sentAt > RECALL_WINDOW_MILLIS) {
            throw BizException.of(PARAM_ERROR, "发送超过 2 分钟的消息不可撤回");
        }
        messages.markRecalled(messageId, conversationId, viewerId);

        String recalledByName = displayNameOf(viewerId);
        String originalText = message.get("text") == null ? null : String.valueOf(message.get("text"));
        String reeditText = (type == MessageType.TEXT || type == MessageType.EMOJI) ? originalText : null;

        Map<String, Object> selfEvent = new LinkedHashMap<>();
        selfEvent.put("conversationId", conversationId);
        selfEvent.put("messageId", messageId);
        selfEvent.put("recalledBy", viewerId);
        selfEvent.put("recalledByName", recalledByName);
        if (reeditText != null) {
            selfEvent.put("reeditText", reeditText);
        }

        Map<String, Object> peerEvent = new LinkedHashMap<>();
        peerEvent.put("conversationId", conversationId);
        peerEvent.put("messageId", messageId);
        peerEvent.put("recalledBy", viewerId);
        peerEvent.put("recalledByName", recalledByName);

        long peerId = otherUser(conv, viewerId);
        publishAfterCommit("recall", selfEvent, viewerId);
        publishAfterCommit("recall", peerEvent, peerId);
        return selfEvent;
    }

    /* ---------------------------- 会话维护 ---------------------------- */

    /**
     * 打开或新建用户级会话。同一对用户无论涉及多少物品或订单，只保留唯一一条会话。
     */
    public Map<String, Object> openOrCreate(long userA, long userB, Long itemId, String scenario) {
        if (userA == userB) {
            throw BizException.of(PARAM_ERROR, "不能与自己发起会话");
        }
        Map<String, Object> exist = conversations.findExisting(userA, userB);
        if (exist != null) {
            String existId = String.valueOf(exist.get("id"));
            // 若该用户此前从列表隐藏了会话，再次打开时恢复可见并保留原聊天记录
            conversations.unhideForUser(userA, existId);
            // 对方此前只打开未发消息的空会话：本方也主动打开后，改为双方可见
            Object createdBy = exist.get("createdBy");
            if (createdBy instanceof Number n && n.longValue() != userA && !conversations.hasMessages(existId)) {
                conversations.markVisibleToBoth(existId);
                exist = conversations.find(existId);
            }
            if (itemId != null && exist.get("orderId") == null) {
                conversations.updateItem(existId, itemId);
                return conversations.find(existId);
            }
            return exist;
        }

        String id = "c_" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        boolean preSale = !"afterSale".equals(scenario);
        long low = Math.min(userA, userB);
        long high = Math.max(userA, userB);
        // 用户主动发起的咨询会话：发消息前仅发起方可见；订单触发的会话双方立即可见
        Long createdBy = preSale ? userA : null;
        try {
            conversations.insert(id, userA, userB,
                    preSale ? "preSale" : "afterSale",
                    preSale ? "咨询中" : "已生效",
                    preSale ? "pending" : "success",
                    itemId, null, createdBy);
        } catch (DuplicateKeyException e) {
            // 并发打开同一对用户的会话时，直接回查已建好的唯一会话
            Map<String, Object> raced = conversations.findExisting(userA, userB);
            if (raced != null) {
                return raced;
            }
            throw e;
        }
        Map<String, Object> event = Map.of("conversationId", id, "memberId", low, "peerId", high);
        if (createdBy != null) {
            // 尚未发消息：只通知发起方，对方的会话列表不刷新
            publishAfterCommit("conversation", event, createdBy);
        } else {
            publishAfterCommit("conversation", event, low, high);
        }
        return conversations.find(id);
    }

    /** 供前端主动打开与某个用户的会话并返回完整视图 */
    public Conversation openForUser(long viewerId, long peerId, Long itemId) {
        Map<String, Object> peer = db.one("select id, status from user where id=?", peerId);
        if (peer == null) {
            throw BizException.of(NOT_FOUND, "对方用户不存在");
        }
        Map<String, Object> row = openOrCreate(viewerId, peerId, itemId, "preSale");
        return toConversation(row, viewerId);
    }

    /**
     * 把已确认的租借单绑定到用户级会话，并刷新状态文案。
     */
    public void bindOrder(String conversationId, long orderId, Long itemId, String bizStatus, String bizType) {
        conversations.unhideForAll(conversationId);
        conversations.attachOrder(conversationId, orderId, itemId, bizStatus, bizType);
        Map<String, Object> conv = conversations.find(conversationId);
        if (conv != null) {
            publishAfterCommit("conversation", Map.of("conversationId", conversationId, "orderId", orderId),
                    number(conv.get("memberId")), number(conv.get("peerId")));
        }
    }

    public void syncOrderStatus(long orderId, String orderStatus) {
        String text = statusText(orderStatus);
        String type = statusBizType(orderStatus);
        conversations.updateStatusByOrder(orderId, text, type);
        for (Map<String, Object> row : conversations.findMembersByOrder(orderId)) {
            String cid = String.valueOf(row.get("id"));
            conversations.unhideForAll(cid);
            publishAfterCommit("conversation",
                    Map.of("conversationId", cid, "orderId", orderId, "status", orderStatus),
                    number(row.get("memberId")), number(row.get("peerId")));
        }
    }

    private void publishAfterCommit(String event, Object data, Long... userIds) {
        Runnable send = () -> push.publishToUsers(event, data, userIds);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    /* ---------------------------- 行 → 模型 ---------------------------- */

    private Map<String, Object> requireOwned(String conversationId, long viewerId) {
        Map<String, Object> row = conversations.find(conversationId);
        if (row == null) {
            throw BizException.of(CONVERSATION_NOT_FOUND);
        }
        long m = number(row.get("memberId"));
        long p = number(row.get("peerId"));
        if (viewerId != m && viewerId != p) {
            throw BizException.of(NOT_CONVERSATION_MEMBER);
        }
        return row;
    }

    private long otherUser(Map<String, Object> row, long viewerId) {
        long m = number(row.get("memberId"));
        long p = number(row.get("peerId"));
        return viewerId == m ? p : m;
    }

    private Conversation toConversation(Map<String, Object> row, long viewerId) {
        String id = String.valueOf(row.get("id"));
        long memberId = number(row.get("memberId"));
        long peerId = otherUser(row, viewerId);
        int unread = (int) (viewerId == memberId ? number(row.get("unreadCount")) : number(row.get("peerUnreadCount")));

        ChatUser peer = loadPeer(peerId, viewerId);

        String liveStatusText = row.get("orderStatus") != null
                ? statusText(row.get("orderStatus"))
                : (row.get("bizStatus") == null ? null : String.valueOf(row.get("bizStatus")));
        String liveStatusType = row.get("orderStatus") != null
                ? statusBizType(String.valueOf(row.get("orderStatus")))
                : (row.get("bizType") == null ? "pending" : String.valueOf(row.get("bizType")));
        BizStatus bizStatus = liveStatusText == null ? null : new BizStatus(liveStatusText, liveStatusType);

        Map<String, Object> context = new LinkedHashMap<>();
        Object resolvedItemId = row.get("resolvedItemId") != null ? row.get("resolvedItemId") : row.get("itemId");
        if (resolvedItemId != null || row.get("itemTitle") != null) {
            context.put("productId", resolvedItemId);
            context.put("productTitle", row.get("itemTitle"));
            context.put("productPrice", row.get("itemPrice"));
            context.put("productDeposit", row.get("itemDeposit"));
            context.put("productCover", row.get("itemCover"));
            context.put("categoryId", row.get("itemCategoryId"));
            context.put("categoryName", row.get("itemCategoryName"));
        }
        if (row.get("orderNo") != null) {
            context.put("orderDbId", row.get("orderId"));
            context.put("orderId", row.get("orderNo"));
            context.put("orderStatus", statusText(row.get("orderStatus")));
            context.put("orderStatusCode", row.get("orderStatus"));
            context.put("orderAmount", row.get("rentAmount"));
            context.put("orderDeposit", row.get("orderDeposit"));
            context.put("rentPeriod", rentPeriod(row.get("startDate"), row.get("endDate")));
        }

        Map<String, Object> lastRow = messages.latest(id, viewerId);

        return new Conversation(
                id,
                "seller",
                peer,
                String.valueOf(row.getOrDefault("scenario", "preSale")),
                bizStatus,
                unread,
                millis(row.get("updatedAt")),
                lastRow == null ? null : toMessage(lastRow, viewerId),
                context
        );
    }

    private ChatMessage toMessage(Map<String, Object> row, Long viewerId) {
        if (row == null) {
            return null;
        }
        Object sender = row.get("senderId");
        MessageType type = MessageType.fromJson(String.valueOf(row.get("type")));
        Object recalledByObj = row.get("recalledBy");
        if (recalledByObj != null) {
            long recalledBy = number(recalledByObj);
            String recalledByName = row.get("recalledByName") == null
                    ? displayNameOf(recalledBy)
                    : String.valueOf(row.get("recalledByName"));
            String originalText = row.get("text") == null ? null : String.valueOf(row.get("text"));
            boolean isRecaller = viewerId != null && viewerId == recalledBy;
            String reeditText = (isRecaller && (type == MessageType.TEXT || type == MessageType.EMOJI))
                    ? originalText : null;
            return new ChatMessage(
                    String.valueOf(row.get("id")),
                    String.valueOf(row.get("conversationId")),
                    sender == null ? null : number(sender),
                    type,
                    null,
                    null,
                    millis(row.get("createdAt")),
                    String.valueOf(row.getOrDefault("status", "sent")),
                    row.get("clientMsgId") == null ? null : String.valueOf(row.get("clientMsgId")),
                    true,
                    recalledBy,
                    recalledByName,
                    reeditText
            );
        }
        return new ChatMessage(
                String.valueOf(row.get("id")),
                String.valueOf(row.get("conversationId")),
                sender == null ? null : number(sender),
                type,
                row.get("text") == null ? null : String.valueOf(row.get("text")),
                readJson(row.get("payload")),
                millis(row.get("createdAt")),
                String.valueOf(row.getOrDefault("status", "sent")),
                row.get("clientMsgId") == null ? null : String.valueOf(row.get("clientMsgId"))
        );
    }

    private String displayNameOf(long userId) {
        Map<String, Object> u = db.one("select username, nickname from user where id=?", userId);
        if (u == null) {
            return "对方";
        }
        Object nick = u.get("nickname");
        if (nick != null && !String.valueOf(nick).isBlank()) {
            return String.valueOf(nick);
        }
        Object uname = u.get("username");
        return uname == null ? "对方" : String.valueOf(uname);
    }

    private ChatUser loadPeer(long peerId, long viewerId) {
        Map<String, Object> u = db.one(
                "select id, username, nickname, avatar, credit_score from user where id=?", peerId);
        if (u == null) {
            return new ChatUser(peerId, "已注销用户", "", null, null, 0, false);
        }
        String name = u.get("nickname") != null ? String.valueOf(u.get("nickname")) : String.valueOf(u.get("username"));
        String avatar = u.get("avatar") == null ? "" : String.valueOf(u.get("avatar"));
        String credit = u.get("creditScore") == null ? "-" : String.valueOf(u.get("creditScore"));
        return new ChatUser(
                peerId, name, avatar, "租租侠用户", "信用分 " + credit,
                (int) conversations.onlineItemCount(peerId),
                follows.isFollowing(viewerId, peerId)
        );
    }

    private String rentPeriod(Object start, Object end) {
        if (start == null || end == null) {
            return null;
        }
        return md(start) + " - " + md(end);
    }

    private String md(Object date) {
        String s = String.valueOf(date);
        return s.length() >= 10 ? s.substring(5, 7) + "/" + s.substring(8, 10) : s;
    }

    private String statusText(Object status) {
        if (status == null) {
            return null;
        }
        return switch (String.valueOf(status)) {
            case "PENDING" -> "待确认";
            case "RESERVED" -> "待支付";
            case "PAID" -> "待送达";
            case "RENTING" -> "租用中";
            case "RETURNING" -> "待验收";
            case "OVERDUE" -> "已逾期";
            case "DISPUTED" -> "争议中";
            case "FINISHED" -> "已完成";
            case "REJECTED" -> "已拒绝";
            case "CANCELLED" -> "已取消";
            default -> String.valueOf(status);
        };
    }

    private String statusBizType(String status) {
        if (status == null) return "pending";
        return switch (status) {
            case "PAID", "RENTING", "FINISHED" -> "success";
            case "RESERVED", "RETURNING", "OVERDUE", "DISPUTED", "PENDING" -> "pending";
            default -> "closed";
        };
    }

    private long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private long millis(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        if (value == null) {
            return System.currentTimeMillis();
        }
        try {
            String text = String.valueOf(value).replace(' ', 'T');
            return LocalDateTime.parse(text).atZone(ZONE).toInstant().toEpochMilli();
        } catch (Exception e) {
            return System.currentTimeMillis();
        }
    }

    private String writeJson(Map<String, Object> payload) {
        try {
            return json.writeValueAsString(payload);
        } catch (Exception e) {
            log.warn("消息 payload 序列化失败", e);
            return null;
        }
    }

    private Map<String, Object> readJson(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            return json.readValue(String.valueOf(raw), new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return null;
        }
    }
}
