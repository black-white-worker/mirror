package com.biaojing.web;

import com.biaojing.common.BizException;
import com.biaojing.common.Result;
import com.biaojing.common.UserContext;
import com.biaojing.service.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 统一鉴权入口。
 *
 * <p>走 MVC 拦截器而不是 Spring Security 过滤器链：这个项目只有“登录 / 未登录”两态，
 * 没有角色矩阵，引整套 Security 反而让配置更难讲清楚。拦截器只做三件事：
 * 取 token、校验、把当前用户放进 ThreadLocal；失败时仍返回 HTTP 200 + code=401，
 * 与全站 {code,message,data} 契约一致，前端只需看 code。</p>
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private final AuthService authService;
    private final ObjectMapper objectMapper;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String token = tokenOf(request);
        try {
            UserContext.CurrentUser user = authService.verify(token);
            if (user == null) {
                write(response, 401, "登录已失效，请重新登录");
                return false;
            }
            UserContext.set(user);
            return true;
        } catch (BizException e) {
            write(response, e.getCode(), e.getMessage());
            return false;
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserContext.clear();
    }

    private String tokenOf(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7).trim();
        }
        String direct = request.getHeader("X-Token");
        if (direct != null && !direct.isBlank()) {
            return direct.trim();
        }
        return request.getParameter("token");
    }

    private void write(HttpServletResponse response, int code, String message) throws Exception {
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(Result.fail(code, message)));
    }
}
