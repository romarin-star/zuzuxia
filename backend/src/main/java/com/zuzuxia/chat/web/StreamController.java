package com.zuzuxia.chat.web;

import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.common.Result;
import com.zuzuxia.security.UserContext;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

/**
 * 服务端推送通道。
 *
 * GET /api/chat/stream  ——  text/event-stream
 *
 * 事件名：connected / message / read / follow / recall / recall_dismiss / message_deleted / conversation_hidden / conversation / order / item_audit / notification
 *
 * <p>SSE 不能包 Result，前端按原始事件解析。
 */
@RestController
public class StreamController {

    private final PushService pushService;

    public StreamController(PushService pushService) {
        this.pushService = pushService;
    }

    @GetMapping(value = "/api/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(HttpServletResponse response) {
        // 禁止代理层或浏览器对 SSE 响应做缓存/压缩缓冲，确保消息实时到达
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        return pushService.subscribe(UserContext.requireUserId());
    }

    @GetMapping("/api/chat/stream/status")
    public Result<?> status() {
        return Result.success(Map.of("online", pushService.onlineCount()));
    }
}
