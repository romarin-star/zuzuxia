package com.zuzuxia.chat.web.dto;

import java.util.Map;

/**
 * 发送消息请求体。
 *
 * type 取值：text / emoji / image / product / order / contract（转发消息类型由服务端校验）
 */
public record SendMessageRequest(
        String type,
        String text,
        Map<String, Object> payload,
        String clientMsgId,
        String reeditMessageId
) {
}
