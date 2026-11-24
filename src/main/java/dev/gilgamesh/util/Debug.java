package dev.gilgamesh.util;

/**
 * 开发期诊断日志的开关。
 *
 * <p>默认全部静音，避免放到整合包里每秒刷屏。需要排查时加 JVM 参数：
 * <pre>-Dgilgamesh.debug=true</pre>
 */
public final class Debug {
    private static final boolean ENABLED = Boolean.getBoolean("gilgamesh.debug");
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("gilgamesh");

    private Debug() {
    }

    public static boolean enabled() {
        return ENABLED;
    }

    public static void log(String format, Object... args) {
        if (ENABLED) LOGGER.info(format, args);
    }

    /** 无论开关都会输出的重要信息（例如加载失败）。 */
    public static void warn(String message, Object... args) {
        LOGGER.warn(message, args);
    }
}
