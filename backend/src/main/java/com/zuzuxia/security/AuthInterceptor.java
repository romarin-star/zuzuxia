package com.zuzuxia.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zuzuxia.common.Result;
import com.zuzuxia.common.ResultCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * 登录拦截器：解析 {@code Authorization: Bearer <token>} 并写入 {@link UserContext}。
 *
 * <p>公开路径按 HTTP 方法精确匹配，物品写操作始终要求登录。
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtUtil jwtUtil;
    private final ObjectMapper objectMapper;
    private final com.zuzuxia.service.UserService users;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        // 浏览器跨域预检请求不带 token，必须放行
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }

        String header = request.getHeader("Authorization");
        UserContext.clear();
        String path=request.getRequestURI();
        if(path.equals("/api/auth/login")||path.equals("/api/auth/register")||path.equals("/api/ping")) return true;
        boolean publicPath=path.equals("/api/ping") || path.equals("/api/auth/login") || path.equals("/api/auth/register") ||
            (HttpMethod.GET.matches(request.getMethod()) && (path.equals("/api/geo/locate") || path.equals("/api/geo/reverse") || path.equals("/api/geo/search") || path.equals("/api/users/search") || path.equals("/api/categories") || path.equals("/api/items") || path.equals("/api/items/hot") || path.equals("/api/items/recommend") || path.matches("/api/items/[0-9]+(/available-periods)?") || path.matches("/api/items/user/[0-9]+") || path.matches("/api/reviews/item/[0-9]+")));
        String token = null;
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            token = header.substring(BEARER_PREFIX.length()).trim();
        } else if (HttpMethod.GET.matches(request.getMethod()) && path.equals("/api/chat/stream")) {
            // EventSource 无法设置自定义 Authorization 头，仅对 SSE 流放行 query 参数 token
            String queryToken = request.getParameter("token");
            if (queryToken != null && !queryToken.isBlank()) {
                token = queryToken.trim();
            }
        }
        if (publicPath && token == null) return true;
        if (token == null || token.isEmpty()) {
            writeUnauthorized(response);
            return false;
        }

        Long userId = jwtUtil.getUserId(token);
        if (userId == null) {
            if(publicPath) return true;
            writeUnauthorized(response);
            return false;
        }

        var user=users.active(userId);
        UserContext.set(userId, user.get("username").toString(),user.get("role").toString());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        // 必须清理，否则线程池复用会串号
        UserContext.clear();
    }

    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        // 统一返回 HTTP 200 + body 中的业务码，前端只在响应拦截器里判一次 code
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(Result.error(ResultCode.UNAUTHORIZED)));
    }
}
