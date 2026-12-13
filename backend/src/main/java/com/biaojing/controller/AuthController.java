package com.biaojing.controller;

import com.biaojing.common.BizException;
import com.biaojing.common.Result;
import com.biaojing.common.UserContext;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public Result<Dtos.LoginResult> login(@RequestBody Dtos.LoginRequest req) {
        return Result.ok(authService.login(req.username(), req.password()));
    }

    /** 已登录后回读当前用户；未登录会在拦截器阶段被拦掉，不会走到这里 */
    @GetMapping("/me")
    public Result<Dtos.UserView> me() {
        UserContext.CurrentUser user = UserContext.get();
        if (user == null) {
            throw new BizException(401, "未登录");
        }
        return Result.ok(new Dtos.UserView(user.id(), user.username(), user.displayName(), "OWNER"));
    }

    @PostMapping("/logout")
    public Result<Void> logout(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7).trim() : null;
        authService.logout(token);
        return Result.ok();
    }
}
