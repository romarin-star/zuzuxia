package com.zuzuxia.service;

import com.zuzuxia.mapper.Database;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 站内通知（规格要求：订单流转、审核结果等事件给相关人发一条消息，含未读数与已读状态）。
 *
 * 通知失败不能影响主流程，所以写入异常一律吞掉并打日志。
 */
@Service
public class NotificationService {

    private final Database db;

    public NotificationService(Database db) {
        this.db = db;
    }

    public void push(long user, String type, String title, String content, String refType, Long refId) {
        if (user <= 0) return;
        try {
            db.update("insert into notification(user_id,type,title,content,ref_type,ref_id) values(?,?,?,?,?,?)",
                user, type, title, content, refType, refId);
        } catch (RuntimeException e) {
            System.err.println("[notify] 写入失败：" + type + " → " + user + "：" + e.getMessage());
        }
    }

    public Map<String, Object> list(long uid, int page, int size, boolean unreadOnly) {
        String where = unreadOnly ? "from notification where user_id=? and read_at is null" : "from notification where user_id=?";
        return db.page("*", where, List.of(uid), page, size, "id desc");
    }

    public int unread(long uid) {
        Long n = db.count("select count(*) from notification where user_id=? and read_at is null", uid);
        return n == null ? 0 : n.intValue();
    }

    public void read(long uid, long id) {
        db.update("update notification set read_at=current_timestamp where id=? and user_id=? and read_at is null", id, uid);
    }

    public void readAll(long uid) {
        db.update("update notification set read_at=current_timestamp where user_id=? and read_at is null", uid);
    }
}
