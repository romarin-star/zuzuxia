package com.zuzuxia.chat.domain;

import java.util.Map;

/**
 * 一条聊天消息。
 *
 * payload 为结构化内容，按 type 区分：
 *  - product  : { productId, title, price, priceUnit, deposit, icon, cover, stock, tags, link }
 *  - order    : { orderId, status, amount, deposit, rentPeriod, items, actions }
 *  - contract : { contractId, status, itemTitle, itemIcon, startDate, endDate, days,
 *                 deposit, rentAmount, penalty:[{label,text}] }
 */
public record ChatMessage(
        String id,
        String conversationId,
        Long senderId,
        MessageType type,
        String text,
        Map<String, Object> payload,
        long createdAt,
        String status,
        String clientMsgId,
        boolean recalled,
        Long recalledBy,
        String recalledByName,
        String reeditText
) {

    public ChatMessage(
            String id,
            String conversationId,
            Long senderId,
            MessageType type,
            String text,
            Map<String, Object> payload,
            long createdAt,
            String status,
            String clientMsgId
    ) {
        this(id, conversationId, senderId, type, text, payload, createdAt, status, clientMsgId, false, null, null, null);
    }

    public static ChatMessage text(String conversationId, Long senderId, String text, long createdAt) {
        return new ChatMessage(null, conversationId, senderId, MessageType.TEXT,
                text, null, createdAt, "sent", null);
    }

    /** 系统消息：senderId 为 null，由 type 标识 */
    public static ChatMessage system(String conversationId, String text, long createdAt) {
        return new ChatMessage(null, conversationId, null, MessageType.SYSTEM,
                text, null, createdAt, "sent", null);
    }

    public ChatMessage withId(String newId) {
        return new ChatMessage(newId, conversationId, senderId, type, text, payload,
                createdAt, status, clientMsgId, recalled, recalledBy, recalledByName, reeditText);
    }

    public ChatMessage withStatus(String newStatus) {
        return new ChatMessage(id, conversationId, senderId, type, text, payload,
                createdAt, newStatus, clientMsgId, recalled, recalledBy, recalledByName, reeditText);
    }

    public boolean isSystem() {
        return type == MessageType.SYSTEM;
    }
}
