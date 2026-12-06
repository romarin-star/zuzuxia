package com.zuzuxia.chat.service;

import com.zuzuxia.chat.repository.ChatFollowRepository;
import com.zuzuxia.common.BizException;
import com.zuzuxia.common.ResultCode;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 关注 / 取消关注出租方。数据落在 chat_follow 表。
 */
@Service
public class FollowService {

    private final Database db;
    private final ChatFollowRepository follows;
    private final PushService push;

    public FollowService(Database db, ChatFollowRepository follows, PushService push) {
        this.db = db;
        this.follows = follows;
        this.push = push;
    }

    /** 当前登录用户的关注列表（按关注时间倒序，附带每位出租方最近 3 件在租物品预览） */
    public List<Map<String, Object>> listFollowing() {
        long memberId = UserContext.requireUserId();
        List<Map<String, Object>> rows = follows.listFollowing(memberId);
        if (rows.isEmpty()) {
            return rows;
        }
        List<Long> ownerIds = rows.stream()
                .map(r -> ((Number) r.get("userId")).longValue())
                .toList();
        Map<Long, List<Map<String, Object>>> previews = follows.previewItemsByOwners(ownerIds, 3);
        for (Map<String, Object> row : rows) {
            long uid = ((Number) row.get("userId")).longValue();
            row.put("following", true);
            row.put("items", previews.getOrDefault(uid, List.of()));
        }
        return rows;
    }

    public Map<String, Object> follow(long peerId) {
        return set(peerId, true);
    }

    public Map<String, Object> unfollow(long peerId) {
        return set(peerId, false);
    }

    private Map<String, Object> set(long peerId, boolean following) {
        long memberId = UserContext.requireUserId();
        if (memberId == peerId) {
            throw BizException.of(ResultCode.PARAM_ERROR, "不能关注自己");
        }
        if (following && db.one("select id from user where id=?", peerId) == null) {
            throw BizException.of(ResultCode.NOT_FOUND, "用户不存在");
        }

        if (following) {
            follows.follow(memberId, peerId);
        } else {
            follows.unfollow(memberId, peerId);
        }

        long followerCount = follows.followerCount(peerId);
        Map<String, Object> result = Map.of(
                "userId", peerId,
                "following", following,
                "followers", followerCount
        );
        // 仅推送给本人各标签页同步关注状态，避免把关注态广播给其他用户
        push.publishToUsers("follow", result, memberId);
        return result;
    }
}
