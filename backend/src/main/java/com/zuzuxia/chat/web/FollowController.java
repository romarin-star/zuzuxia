package com.zuzuxia.chat.web;

import com.zuzuxia.chat.service.FollowService;
import com.zuzuxia.common.Result;
import org.springframework.web.bind.annotation.*;

/**
 * 关注出租方。
 *
 * <pre>
 * GET    /api/chat/follows
 * POST   /api/chat/follow/{userId}
 * DELETE /api/chat/follow/{userId}
 * </pre>
 */
@RestController
@RequestMapping("/api/chat")
public class FollowController {

    private final FollowService follows;

    public FollowController(FollowService follows) {
        this.follows = follows;
    }

    @GetMapping("/follows")
    public Result<?> list() {
        return Result.success(follows.listFollowing());
    }

    @PostMapping("/follow/{userId}")
    public Result<?> follow(@PathVariable long userId) {
        return Result.success(follows.follow(userId));
    }

    @DeleteMapping("/follow/{userId}")
    public Result<?> unfollow(@PathVariable long userId) {
        return Result.success(follows.unfollow(userId));
    }
}
