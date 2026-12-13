package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.BizException;
import com.biaojing.common.UserContext;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.AppUser;
import com.biaojing.mapper.AppUserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 登录与登录态。
 *
 * <p>token 只存 Redis：Redis 是登录态的唯一权威来源，重启 Redis 即全部下线，
 * 这在单机演示场景是可接受的取舍；账号本身、标签归属、核对会话仍落 MySQL，
 * 所以 Redis 清空不会丢数据，只会让人重新登录一次。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String TOKEN_PREFIX = "bj:token:";

    private final AppUserMapper userMapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Value("${app.auth.token-ttl-days:7}")
    private int tokenTtlDays;

    @Value("${app.auth.default-username:admin}")
    private String defaultUsername;

    @Value("${app.auth.default-password:admin123}")
    private String defaultPassword;

    @Value("${app.auth.default-display-name:演示管理员}")
    private String defaultDisplayName;

    @Transactional
    public Dtos.LoginResult login(String username, String password) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw new BizException(400, "请输入账号和密码");
        }
        AppUser user = userMapper.selectOne(Wrappers.<AppUser>lambdaQuery()
                .eq(AppUser::getUsername, username.trim())
                .last("limit 1"));
        if (user == null || !encoder.matches(password, user.getPasswordHash())) {
            throw new BizException(401, "账号或密码不正确");
        }
        if (user.getEnabled() != null && user.getEnabled() == 0) {
            throw new BizException(403, "该账号已停用");
        }

        String token = UUID.randomUUID().toString().replace("-", "");
        UserContext.CurrentUser current = new UserContext.CurrentUser(
                user.getId(), user.getUsername(), user.getDisplayName());
        try {
            redis.opsForValue().set(TOKEN_PREFIX + token,
                    objectMapper.writeValueAsString(current), Duration.ofDays(tokenTtlDays));
        } catch (Exception e) {
            log.error("Redis 写入登录态失败", e);
            throw new BizException(503, "Redis 未连接，登录态无法保存。请先启动 Redis（本机 6379）后重试");
        }

        user.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(user);
        return new Dtos.LoginResult(token, toView(user));
    }

    /** 校验 token；Redis 不可用时返回 503 而不是把所有人当成未登录，便于页面区分故障与掉线 */
    public UserContext.CurrentUser verify(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String json;
        try {
            json = redis.opsForValue().get(TOKEN_PREFIX + token);
        } catch (Exception e) {
            throw new BizException(503, "Redis 未连接，无法校验登录态。请先启动 Redis（本机 6379）");
        }
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readValue(json, UserContext.CurrentUser.class);
        } catch (Exception e) {
            log.warn("登录态反序列化失败，按未登录处理: {}", e.getMessage());
            return null;
        }
    }

    public void logout(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        try {
            redis.delete(TOKEN_PREFIX + token);
        } catch (Exception e) {
            log.warn("Redis 删除登录态失败，token 会在 TTL 后自然失效: {}", e.getMessage());
        }
    }

    /** 首次启动创建默认管理员；已存在则直接返回，不重置口令 */
    @Transactional
    public AppUser ensureDefaultUser() {
        AppUser exists = userMapper.selectOne(Wrappers.<AppUser>lambdaQuery()
                .eq(AppUser::getUsername, defaultUsername)
                .last("limit 1"));
        if (exists != null) {
            return exists;
        }
        AppUser user = new AppUser();
        user.setUsername(defaultUsername);
        user.setPasswordHash(encoder.encode(defaultPassword));
        user.setDisplayName(defaultDisplayName);
        user.setRole("OWNER");
        user.setEnabled(1);
        userMapper.insert(user);
        log.info("已创建默认管理员 {}（请在生产环境用 AUTH_DEFAULT_PASSWORD 覆盖）", defaultUsername);
        return user;
    }

    public Dtos.UserView toView(AppUser user) {
        return new Dtos.UserView(user.getId(), user.getUsername(), user.getDisplayName(), user.getRole());
    }
}
