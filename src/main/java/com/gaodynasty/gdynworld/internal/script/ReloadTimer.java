package com.gaodynasty.gdynworld.internal.script;

/**
 * 热重载在服务端主线程上的分段计时：每段记一下，结束时一行日志写出总耗时和各段。
 * 用来找卡在哪（服务器停住的就是这些段的总和；编译在后台，不算在里面）。
 */
final class ReloadTimer {
    private final String what;
    private final long start = System.nanoTime();
    private long last = start;
    private final StringBuilder parts = new StringBuilder();

    ReloadTimer(String what) {
        this.what = what;
    }

    /** 上一段到现在算一段。 */
    void mark(String phase) {
        long now = System.nanoTime();
        if (!parts.isEmpty()) parts.append(", ");
        parts.append(phase).append(' ').append((now - last) / 1_000_000).append(" ms");
        last = now;
    }

    long totalMillis() {
        return (System.nanoTime() - start) / 1_000_000;
    }

    void log(org.slf4j.Logger logger) {
        logger.info("{} on the server thread: {} ms ({})", what, totalMillis(), parts);
    }
}
