package com.gaodynasty.gdynworld.internal.testing;

import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/** 测试服 / 测试客户端的开关，只由 {@code test/run.py} 启动时带的系统属性打开。平时什么也不做。 */
public final class TestMode {
    /** 收请求、放结果的目录；null = 不是测试进程。 */
    public static final @Nullable Path DIR = path("lordera.test");
    /** 换一个脚本包目录（测试进程直接读仓库里的包，不拷贝）。 */
    public static final @Nullable Path PACKS = path("lordera.packs");
    public static final boolean ON = DIR != null;
    /** 联机测试里连进测试服的那个真客户端：和测试服通气的目录。null = 不是。 */
    public static final @Nullable Path GUEST = path("lordera.guest");

    private TestMode() {}

    private static @Nullable Path path(String key) {
        String s = System.getProperty(key);
        return s == null || s.isBlank() ? null : Path.of(s).toAbsolutePath().normalize();
    }
}
