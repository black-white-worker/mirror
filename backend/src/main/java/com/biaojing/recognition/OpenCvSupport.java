package com.biaojing.recognition;

/**
 * OpenCV 本机库的加载入口。
 * 用 openpnp 打包的 native，服务器不需要预装 OpenCV；
 * 加载失败不抛出，整条链路降级为“不矫正直接识别”，并在结果里写明原因。
 */
public final class OpenCvSupport {

    private static final boolean AVAILABLE;
    private static final String ERROR;

    static {
        boolean ok = false;
        String error = null;
        try {
            nu.pattern.OpenCV.loadLocally();
            ok = true;
        } catch (Throwable t) {
            error = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        AVAILABLE = ok;
        ERROR = error;
    }

    private OpenCvSupport() {
    }

    public static boolean available() {
        return AVAILABLE;
    }

    public static String error() {
        return ERROR;
    }
}
