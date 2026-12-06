package com.zuzuxia.chat.service;

import com.zuzuxia.chat.domain.MessageType;

import java.util.Map;

/**
 * 发送消息的入参。
 *
 * @param type        消息类型
 * @param text        文本 / 表情内容
 * @param payload     结构化内容（商品、租借单、合同）
 * @param clientMsgId 客户端幂等 ID，服务端可用于去重
 */
public record SendMessageCommand(
        MessageType type,
        String text,
        Map<String, Object> payload,
        String clientMsgId,
        String reeditMessageId
) {
    public SendMessageCommand(MessageType type, String text, Map<String, Object> payload, String clientMsgId) {
        this(type, text, payload, clientMsgId, null);
    }
}
