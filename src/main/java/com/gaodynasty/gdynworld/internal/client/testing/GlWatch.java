package com.gaodynasty.gdynworld.internal.client.testing;

import com.mojang.logging.LogUtils;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GLDebugMessageCallback;

import java.util.HashSet;
import java.util.Set;

/** 测试用：显卡一报错就把是谁调的写进日志，同一处只写一次。测试脚本在 {@code t.client} 里调，自己不碰显卡的类。 */
public final class GlWatch {
    private static final Set<String> SEEN = new HashSet<>();
    private static GLDebugMessageCallback callback;

    private GlWatch() {}

    public static void start() {
        if (callback != null) return;
        GL11C.glEnable(GL43C.GL_DEBUG_OUTPUT);
        GL11C.glEnable(GL43C.GL_DEBUG_OUTPUT_SYNCHRONOUS);
        callback = GLDebugMessageCallback.create((source, type, id, severity, length, message, user) -> {
            if (type != GL43C.GL_DEBUG_TYPE_ERROR) return;
            var at = new StringBuilder(GLDebugMessageCallback.getMessage(length, message));
            for (var f : new Throwable().getStackTrace()) if (at.length() < 1800) at.append("\n    ").append(f);
            if (SEEN.add(at.toString())) LogUtils.getLogger().error("GL error {}", at);
        });
        GL43C.glDebugMessageCallback(callback, 0);
    }
}
