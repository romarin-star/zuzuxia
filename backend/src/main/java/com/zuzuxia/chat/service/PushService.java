package com.zuzuxia.chat.service;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 服务端推送（SSE）。
 *
 * 按用户 ID 维护订阅连接，所有事件仅定向推送给目标用户，避免私聊与订单信息跨用户泄露。
 * 定期发送 SSE 心跳注释以穿透代理/保持连接活跃并及时清理半开连接。
 */
@Service
public class PushService {

    private static final Logger log = LoggerFactory.getLogger(PushService.class);

    private final Map<Long, List<SseEmitter>> userEmitters = new ConcurrentHashMap<>();
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "sse-heartbeat");
        t.setDaemon(true);
        return t;
    });

    public PushService() {
        heartbeat.scheduleAtFixedRate(this::sendHeartbeat, 15, 15, TimeUnit.SECONDS);
    }

    public SseEmitter subscribe(long userId) {
        SseEmitter emitter = new SseEmitter(0L); // 0 = 不超时，由客户端断开
        List<SseEmitter> list = userEmitters.computeIfAbsent(userId, k -> new CopyOnWriteArrayList<>());
        list.add(emitter);

        Runnable cleanup = () -> removeEmitter(userId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());

        try {
            emitter.send(SseEmitter.event().name("connected").data(Map.of("ok", true, "userId", userId)));
        } catch (IOException e) {
            cleanup.run();
        }
        return emitter;
    }

    /**
     * 仅向指定用户推送事件（自动去重并忽略 null）。
     * 事件名与前端约定：message / read / follow / recall / recall_dismiss / message_deleted / conversation_hidden / conversation / order / item_audit / notification
     */
    public void publishToUsers(String event, Object data, Long... userIds) {
        if (userIds == null || userIds.length == 0 || userEmitters.isEmpty()) {
            return;
        }
        Set<Long> targets = new LinkedHashSet<>();
        for (Long uid : userIds) {
            if (uid != null) targets.add(uid);
        }
        publishToUsers(event, data, targets);
    }

    public void publishToUsers(String event, Object data, Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty() || userEmitters.isEmpty()) {
            return;
        }
        for (Long uid : userIds) {
            if (uid == null) continue;
            List<SseEmitter> list = userEmitters.get(uid);
            if (list == null || list.isEmpty()) continue;
            for (SseEmitter emitter : list) {
                try {
                    emitter.send(SseEmitter.event()
                            .name(event)
                            .data(data, MediaType.APPLICATION_JSON));
                } catch (Exception e) {
                    removeEmitter(uid, emitter);
                    log.debug("SSE 连接已断开，移除订阅者 userId={}：{}", uid, e.getMessage());
                }
            }
        }
    }

    private void sendHeartbeat() {
        if (userEmitters.isEmpty()) {
            return;
        }
        for (Map.Entry<Long, List<SseEmitter>> entry : userEmitters.entrySet()) {
            long uid = entry.getKey();
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (Exception e) {
                    removeEmitter(uid, emitter);
                }
            }
        }
    }

    private void removeEmitter(long userId, SseEmitter emitter) {
        userEmitters.computeIfPresent(userId, (k, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }

    public int onlineCount() {
        return userEmitters.values().stream().mapToInt(List::size).sum();
    }

    @PreDestroy
    public void shutdown() {
        heartbeat.shutdownNow();
    }
}
