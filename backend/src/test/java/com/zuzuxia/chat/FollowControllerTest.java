package com.zuzuxia.chat;

import com.zuzuxia.chat.repository.ChatFollowRepository;
import com.zuzuxia.chat.service.FollowService;
import com.zuzuxia.chat.service.PushService;
import com.zuzuxia.chat.web.FollowController;
import com.zuzuxia.mapper.Database;
import com.zuzuxia.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.*;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("关注接口 /api/chat/follows 与 /api/chat/follow/{userId}")
class FollowControllerTest {

    private Database db;
    private ChatFollowRepository repo;
    private PushService push;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        db = mock(Database.class);
        repo = mock(ChatFollowRepository.class);
        push = mock(PushService.class);
        FollowService service = new FollowService(db, repo, push);
        mockMvc = MockMvcBuilders.standaloneSetup(new FollowController(service)).build();
        UserContext.set(10L, "alice", "USER");
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("GET /api/chat/follows 返回关注列表并附带出租人在租物品预览")
    void list_should_return_followed_users_with_preview_items() throws Exception {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("userId", 22L);
        row.put("nickname", "摄影达人");
        row.put("username", "cam_owner");
        row.put("avatar", "/uploads/a.png");
        row.put("creditScore", 92);
        row.put("realnameStatus", "APPROVED");
        row.put("followedAt", "2026-12-04T10:00:00");
        row.put("followers", 5L);
        row.put("itemCount", 2L);

        Map<String, Object> previewItem = new LinkedHashMap<>();
        previewItem.put("id", 101L);
        previewItem.put("ownerId", 22L);
        previewItem.put("title", "索尼 A7M4 相机");
        previewItem.put("dailyPrice", 80);

        when(repo.listFollowing(10L)).thenReturn(List.of(row));
        when(repo.previewItemsByOwners(List.of(22L), 3)).thenReturn(Map.of(22L, List.of(previewItem)));

        mockMvc.perform(get("/api/chat/follows"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].userId").value(22))
                .andExpect(jsonPath("$.data[0].nickname").value("摄影达人"))
                .andExpect(jsonPath("$.data[0].following").value(true))
                .andExpect(jsonPath("$.data[0].items[0].title").value("索尼 A7M4 相机"));
    }

    @Test
    @DisplayName("POST/DELETE /api/chat/follow/{userId} 关注与取消关注并推送事件")
    void follow_and_unfollow_should_update_repo_and_push() throws Exception {
        when(db.one("select id from user where id=?", 22L)).thenReturn(Map.of("id", 22L));
        when(repo.followerCount(22L)).thenReturn(3L, 2L);

        mockMvc.perform(post("/api/chat/follow/22"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.userId").value(22))
                .andExpect(jsonPath("$.data.following").value(true))
                .andExpect(jsonPath("$.data.followers").value(3));

        mockMvc.perform(delete("/api/chat/follow/22"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.following").value(false))
                .andExpect(jsonPath("$.data.followers").value(2));

        verify(repo).follow(10L, 22L);
        verify(repo).unfollow(10L, 22L);
        verify(push, times(2)).publishToUsers(eq("follow"), anyMap(), eq(10L));
    }
}
