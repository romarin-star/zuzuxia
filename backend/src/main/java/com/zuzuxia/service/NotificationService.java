package com.zuzuxia.service;

import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.mapper.Database;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 站内通知（规格要求：订单流转、审核结果等事件给相关人发一条消息，含未读数与已读状态）。
 *
 * 通知失败不能影响主流程，所以写入异常一律吞掉并打日志；写入成功后经 SSE 实时推送给目标用户。
 */
@Service
public class NotificationService {

    private final Database db;
    private final PushService push;

    public NotificationService(Database db, PushService push) {
        this.db = db;
        this.push = push;
    }

    public void push(long user, String type, String title, String content, String refType, Long refId) {
        if (user <= 0) return;
        try {
            db.update("insert into notification(user_id,type,title,content,ref_type,ref_id) values(?,?,?,?,?,?)",
                user, type, title, content, refType, refId);
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("userId", user);
            event.put("type", type);
            event.put("title", title);
            if (refType != null) event.put("refType", refType);
            if (refId != null) event.put("refId", refId);
            publishAfterCommit(user, event);
        } catch (RuntimeException e) {
            System.err.println("[notify] 写入失败：" + type + " → " + user + "：" + e.getMessage());
        }
    }

    public Map<String, Object> list(long uid, int page, int size, boolean unreadOnly) {
        String from = """
                from notification n
                left join orders o on n.ref_type = 'ORDER' and o.id = n.ref_id
                where n.user_id=?""" + (unreadOnly ? " and n.read_at is null" : "");
        return db.page(
                "n.*, coalesce(case when n.ref_type = 'ITEM' then n.ref_id end, o.item_id) as item_id",
                from, List.of(uid), page, size, "n.id desc");
    }

    public int unread(long uid) {
        Long n = db.count("select count(*) from notification where user_id=? and read_at is null", uid);
        return n == null ? 0 : n.intValue();
    }

    public void read(long uid, long id) {
        db.update("update notification set read_at=current_timestamp where id=? and user_id=? and read_at is null", id, uid);
        publishAfterCommit(uid, Map.of("userId", uid, "action", "read", "id", id));
    }

    public void readAll(long uid) {
        db.update("update notification set read_at=current_timestamp where user_id=? and read_at is null", uid);
        publishAfterCommit(uid, Map.of("userId", uid, "action", "readAll"));
    }

    private void publishAfterCommit(long userId, Map<String, Object> payload) {
        Runnable send = () -> push.publishToUsers("notification", payload, userId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }
}
