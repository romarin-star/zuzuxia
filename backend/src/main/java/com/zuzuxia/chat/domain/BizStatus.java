package com.zuzuxia.chat.domain;

/**
 * 会话列表上的履约状态标签，例如「咨询中」「押金处理」「已完结」。
 *
 * @param text 展示文案
 * @param type 颜色语义：pending 橙 / success 绿 / closed 灰
 */
public record BizStatus(String text, String type) {

    public static BizStatus pending(String text) {
        return new BizStatus(text, "pending");
    }

    public static BizStatus success(String text) {
        return new BizStatus(text, "success");
    }

    public static BizStatus closed(String text) {
        return new BizStatus(text, "closed");
    }
}
