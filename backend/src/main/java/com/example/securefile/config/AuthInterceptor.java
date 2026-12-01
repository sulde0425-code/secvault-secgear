package com.example.securefile.config;

import com.example.securefile.util.JwtUtil;
import io.jsonwebtoken.Claims;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/** 从 Authorization: Bearer <token> 中解析用户身份，存入 request attribute */
@Configuration
public class AuthInterceptor implements HandlerInterceptor {

    private final JwtUtil jwtUtil;

    public AuthInterceptor(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;
        String auth = request.getHeader("Authorization");
        if (auth == null || !auth.startsWith("Bearer ")) {
            response.setStatus(401);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":401,\"message\":\"未登录或令牌缺失\",\"data\":null}");
            return false;
        }
        try {
            Claims claims = jwtUtil.parse(auth.substring(7));
            request.setAttribute("uid", ((Number) claims.get("uid")).longValue());
            request.setAttribute("username", claims.get("username", String.class));
            String role = claims.get("role", String.class);
            if (role == null) role = "USER";
            request.setAttribute("role", role);

            // 管理员专属接口统一拦截：Controller 方法或类上标注 @RequireAdmin
            if (handler instanceof HandlerMethod) {
                HandlerMethod hm = (HandlerMethod) handler;
                boolean adminOnly = hm.hasMethodAnnotation(RequireAdmin.class)
                        || hm.getBeanType().isAnnotationPresent(RequireAdmin.class);
                if (adminOnly && !"ADMIN".equals(role)) {
                    response.setStatus(403);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"code\":403,\"message\":\"需要管理员权限\",\"data\":null}");
                    return false;
                }
            }
            return true;
        } catch (Exception e) {
            response.setStatus(401);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":401,\"message\":\"令牌无效或已过期\",\"data\":null}");
            return false;
        }
    }
}
