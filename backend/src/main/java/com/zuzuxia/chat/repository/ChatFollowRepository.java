package com.zuzuxia.chat.repository;

import com.zuzuxia.mapper.Database;
import org.springframework.stereotype.Repository;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 关注关系表访问（chat_follow）。
 *
 * <p>与「收藏物品」的 favorite 表语义不同：这里关注的是出租方这个人。
 */
@Repository
public class ChatFollowRepository {

    private static final String ACTIVE_ORDER_STATUSES =
            "('PENDING','RESERVED','PAID','RENTING','RETURNING','OVERDUE','DISPUTED')";

    private final Database db;

    public ChatFollowRepository(Database db) {
        this.db = db;
    }

    public boolean isFollowing(long memberId, long peerId) {
        return db.count("select count(*) from chat_follow where member_id=? and peer_id=?", memberId, peerId) > 0;
    }

    public void follow(long memberId, long peerId) {
        db.update("insert ignore into chat_follow(member_id, peer_id) values(?,?)", memberId, peerId);
    }

    public void unfollow(long memberId, long peerId) {
        db.update("delete from chat_follow where member_id=? and peer_id=?", memberId, peerId);
    }

    /** 出租方被多少人关注 */
    public long followerCount(long peerId) {
        return db.count("select count(*) from chat_follow where peer_id=?", peerId);
    }

    /** 查询当前用户关注的所有出租方 ID 集合 */
    public Set<Long> listFollowingIds(long memberId) {
        List<Map<String, Object>> rows = db.rows(
                "select peer_id from chat_follow where member_id=?", memberId);
        Set<Long> ids = new HashSet<>();
        for (Map<String, Object> row : rows) {
            Object peerId = row.get("peerId");
            if (peerId instanceof Number n) {
                ids.add(n.longValue());
            } else if (peerId != null) {
                ids.add(Long.parseLong(String.valueOf(peerId)));
            }
        }
        return ids;
    }

    /** 查询当前用户的关注列表（含出租方基本信息、粉丝数、当前可租物品数） */
    public List<Map<String, Object>> listFollowing(long memberId) {
        return db.rows("""
                select u.id as user_id,
                       coalesce(nullif(u.nickname, ''), u.username) as nickname,
                       u.username,
                       u.avatar,
                       u.credit_score,
                       u.realname_status,
                       f.created_at as followed_at,
                       (select count(*) from chat_follow cf where cf.peer_id = u.id) as followers,
                       (select count(*) from item i
                         where i.owner_id = u.id
                           and i.status = 'ON_SHELF'
                           and not exists (
                             select 1 from orders o
                              where o.item_id = i.id
                                and o.status in """ + ACTIVE_ORDER_STATUSES + """
                           )) as item_count
                from chat_follow f
                join user u on u.id = f.peer_id
                where f.member_id = ?
                order by f.created_at desc, u.id desc
                """, memberId);
    }

    /** 为一批出租方查询最多前 limit 条当前可租物品，用于关注列表卡片展示 */
    public Map<Long, List<Map<String, Object>>> previewItemsByOwners(Collection<Long> ownerIds, int limitPerOwner) {
        if (ownerIds == null || ownerIds.isEmpty() || limitPerOwner <= 0) {
            return Map.of();
        }
        String placeholders = ownerIds.stream().map(id -> "?").collect(Collectors.joining(","));
        List<Map<String, Object>> rows = db.rows(
                "select i.id, i.owner_id, i.category_id, c.name as category_name, i.title, i.daily_price, i.cover_image " +
                "from item i " +
                "join category c on c.id = i.category_id " +
                "where i.owner_id in (" + placeholders + ") " +
                "  and i.status = 'ON_SHELF' " +
                "  and not exists (select 1 from orders o where o.item_id = i.id and o.status in " + ACTIVE_ORDER_STATUSES + ") " +
                "order by i.id desc",
                ownerIds.toArray()
        );
        Map<Long, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            long ownerId = ((Number) row.get("ownerId")).longValue();
            List<Map<String, Object>> list = grouped.computeIfAbsent(ownerId, k -> new ArrayList<>());
            if (list.size() < limitPerOwner) {
                list.add(row);
            }
        }
        return grouped;
    }
}
