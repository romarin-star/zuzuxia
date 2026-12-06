package com.zuzuxia.chat.domain;

import java.util.Map;

/**
 * 会话。
 *
 * peer 恒为该物品的出租方（原主）；context 承载聊天区顶部常驻信息条所需的业务字段：
 *  - 租前：{ productId, productTitle, productPrice, productDeposit, productSku, productCover }
 *  - 租后：{ orderId, orderStatus, orderAmount, orderDeposit, rentPeriod }
 */
public record Conversation(
        String id,
        String role,
        ChatUser peer,
        String scenario,
        BizStatus bizStatus,
        int unreadCount,
        long updatedAt,
        ChatMessage lastMessage,
        Map<String, Object> context
) {

    public Conversation withUnread(int unread) {
        return new Conversation(id, role, peer, scenario, bizStatus, unread, updatedAt, lastMessage, context);
    }

    public Conversation withLastMessage(ChatMessage message) {
        return new Conversation(id, role, peer, scenario, bizStatus, unreadCount,
                message.createdAt(), message, context);
    }

    public Conversation withPeer(ChatUser newPeer) {
        return new Conversation(id, role, newPeer, scenario, bizStatus, unreadCount, updatedAt, lastMessage, context);
    }
}
