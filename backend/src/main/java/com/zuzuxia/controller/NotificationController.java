package com.zuzuxia.controller;

import com.zuzuxia.common.Result;
import com.zuzuxia.security.UserContext;
import com.zuzuxia.service.CreditService;
import com.zuzuxia.service.NotificationService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class NotificationController {

    private final NotificationService notify;
    private final CreditService credit;

    public NotificationController(NotificationService notify, CreditService credit) {
        this.notify = notify;
        this.credit = credit;
    }

    /* ---------- 站内通知 ---------- */

    @GetMapping("/notifications")
    public Result<?> list(@RequestParam(defaultValue = "1") int page,
                          @RequestParam(defaultValue = "10") int size,
                          @RequestParam(defaultValue = "false") boolean unreadOnly) {
        return Result.success(notify.list(UserContext.requireUserId(), page, Math.min(size, 50), unreadOnly));
    }

    @GetMapping("/notifications/unread-count")
    public Result<?> unread() {
        return Result.success(java.util.Map.of("count", notify.unread(UserContext.requireUserId())));
    }

    @PutMapping("/notifications/{id}/read")
    public Result<?> read(@PathVariable long id) {
        notify.read(UserContext.requireUserId(), id);
        return Result.success();
    }

    @PutMapping("/notifications/read-all")
    public Result<?> readAll() {
        notify.readAll(UserContext.requireUserId());
        return Result.success();
    }

    /* ---------- 信用分明细 ---------- */

    @GetMapping("/credit/me/logs")
    public Result<?> myLogs(@RequestParam(defaultValue = "1") int page,
                            @RequestParam(defaultValue = "10") int size) {
        long uid = UserContext.requireUserId();
        return Result.success(credit.logs(uid, page, Math.min(size, 50)));
    }
}
