package com.zuzuxia.chat.domain;

/**
 * 会话中的对方 —— 租赁场景下恒为「该物品的出租方（原主）」。
 *
 * @param id        用户主键，对齐主平台 {@code user.id}（BIGINT）
 * @param name      显示名，如「光影影像租赁 · 小满」
 * @param avatar    头像 URL，为空时前端用昵称首字兜底
 * @param shopName  商户名
 * @param signature 简介 / 服务说明
 * @param followers 粉丝数
 * @param following 当前用户是否已关注
 */
public record ChatUser(
        Long id,
        String name,
        String avatar,
        String shopName,
        String signature,
        int followers,
        boolean following
) {

    public ChatUser withFollow(boolean newFollowing, int newFollowers) {
        return new ChatUser(id, name, avatar, shopName, signature, newFollowers, newFollowing);
    }
}
