package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL41;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

/**
 * 着色器链接好的成品存在本机 {@code gdynworld/.shader_cache/}，下次源码、顶点属性、显卡驱动都没变就直接拿来用。
 * 链接一个大着色器要几百毫秒，一开光影十几个排在一帧里。成品驱动不认（换了驱动、文件坏了）就照常链接，再存一份新的。
 */
public final class ProgramCache {
    private static final int KEEP = 600;
    private static String driver;
    private static int loaded, linked;
    private static long nanos;

    private ProgramCache() {}

    /** 代替 {@code glLinkProgram}。着色器已经附上，{@code attributes} 是按位置绑好的顶点属性。 */
    public static void link(int program, List<String> attributes) {
        long t = System.nanoTime();
        Path file = usable() ? file(program, attributes) : null;
        if (file != null && load(program, file)) loaded++;
        else {
            if (file != null) GL41.glProgramParameteri(program, GL41.GL_PROGRAM_BINARY_RETRIEVABLE_HINT, GL11.GL_TRUE);
            GL20.glLinkProgram(program);
            boolean ok = GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) != 0;
            linked++;
            // 一下就链好的不值得存
            if (ok && file != null && System.nanoTime() - t > 5_000_000) save(program, file);
        }
        nanos += System.nanoTime() - t;
    }

    /** {直接拿来用的, 现链接的, 一共花了多少毫秒}。 */
    public static long[] stats() {
        return new long[]{loaded, linked, nanos / 1_000_000};
    }

    private static boolean usable() {
        if (!GdynClientConfig.shaderCache()) return false;
        if (driver == null) {
            var caps = GL.getCapabilities();
            boolean can = (caps.OpenGL41 || caps.GL_ARB_get_program_binary) && GL11.glGetInteger(GL41.GL_NUM_PROGRAM_BINARY_FORMATS) > 0;
            driver = can ? GL11.glGetString(GL11.GL_VENDOR) + "|" + GL11.glGetString(GL11.GL_RENDERER) + "|" + GL11.glGetString(GL11.GL_VERSION) : "";
            if (can) Workers.background().execute(ProgramCache::trim);
        }
        return !driver.isEmpty();
    }

    private static Path dir() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("gdynworld").resolve(".shader_cache");
    }

    private static Path file(int program, List<String> attributes) {
        try {
            var hash = MessageDigest.getInstance("SHA-1");
            hash.update((driver + attributes).getBytes(StandardCharsets.UTF_8));
            int[] n = new int[1], shaders = new int[8];
            GL20.glGetAttachedShaders(program, n, shaders);
            for (int i = 0; i < n[0]; i++) {
                hash.update((byte) (GL20.glGetShaderi(shaders[i], GL20.GL_SHADER_TYPE) & 15));
                hash.update(GL20.glGetShaderSource(shaders[i]).getBytes(StandardCharsets.UTF_8));
            }
            return dir().resolve(HexFormat.of().formatHex(hash.digest()) + ".bin");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean load(int program, Path file) {
        byte[] data;
        try {
            if (!Files.isRegularFile(file)) return false;
            data = Files.readAllBytes(file);
            Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException e) {
            return false;
        }
        if (data.length < 8) return false;
        ByteBuffer b = MemoryUtil.memAlloc(data.length - 4);
        try {
            b.put(data, 4, data.length - 4).flip();
            GL41.glProgramBinary(program, ByteBuffer.wrap(data).getInt(), b);
        } finally {
            MemoryUtil.memFree(b);
        }
        boolean ok = GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) != 0;
        if (!ok) while (GL11.glGetError() != GL11.GL_NO_ERROR) ;   // 不认的格式会留个错误码
        return ok;
    }

    private static void save(int program, Path file) {
        int size = GL20.glGetProgrami(program, GL41.GL_PROGRAM_BINARY_LENGTH);
        if (size <= 0) return;
        ByteBuffer b = MemoryUtil.memAlloc(size);
        byte[] data;
        try (var stack = MemoryStack.stackPush()) {
            var length = stack.mallocInt(1);
            var format = stack.mallocInt(1);
            GL41.glGetProgramBinary(program, length, format, b);
            if (length.get(0) <= 0) return;
            data = new byte[length.get(0) + 4];
            ByteBuffer.wrap(data).putInt(format.get(0));
            b.get(0, data, 4, length.get(0));
        } finally {
            MemoryUtil.memFree(b);
        }
        Workers.background().execute(() -> {
            try {
                Files.createDirectories(file.getParent());
                Path part = Files.createTempFile(file.getParent(), "new", ".part");
                Files.write(part, data);
                Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LogUtils.getLogger().debug("Could not store a linked shader", e);
            }
        });
    }

    /** 太久没用的删掉。 */
    private static void trim() {
        if (!Files.isDirectory(dir())) return;
        try (var all = Files.list(dir())) {
            var old = all.sorted(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed()).skip(KEEP).toList();
            for (Path p : old) Files.deleteIfExists(p);
        } catch (IOException ignored) {
        }
    }
}
