package com.zuzuxia.chat.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * 消息类型。
 *
 * JSON 中以小写字符串传输（text / emoji / image / product / order / contract / system），
 * 与前端约定保持一致。
 */
public enum MessageType {

    TEXT,
    EMOJI,
    IMAGE,
    PRODUCT,
    ORDER,
    CONTRACT,
    SYSTEM;

    @JsonValue
    public String toJson() {
        return name().toLowerCase();
    }

    @JsonCreator
    public static MessageType fromJson(String value) {
        return MessageType.valueOf(value.trim().toUpperCase());
    }
}
