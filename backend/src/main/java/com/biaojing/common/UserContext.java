package com.biaojing.common;

/**
 * 当前请求的登录用户。
 *
 * <p>由 {@code AuthInterceptor} 在进入 Controller 前写入，请求结束时清理。
 * 只放在 ThreadLocal 里，不往 Service 层传参，避免每个方法都多一个 userId 形参；
 * 单元测试直接调用 Service 时没有上下文，这里返回 null，业务层按“不过滤”处理，
 * 这样老的 service 测试不需要为了鉴权改造签名。</p>
 */
public final class UserContext {

    private static final ThreadLocal<CurrentUser> HOLDER = new ThreadLocal<>();

    private UserContext() {
    }

    public record CurrentUser(Long id, String username, String displayName) {
    }

    public static void set(CurrentUser user) {
        HOLDER.set(user);
    }

    public static CurrentUser get() {
        return HOLDER.get();
    }

    public static Long userIdOrNull() {
        CurrentUser user = HOLDER.get();
        return user == null ? null : user.id();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
