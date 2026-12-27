package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.GpuResources;
import com.gaodynasty.gdynworld.api.render.GpuResources.Feature;
import com.gaodynasty.gdynworld.api.render.GpuResources.Format;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;

import static org.lwjgl.opengl.GL33C.*;

/**
 * 通用 GPU 资源的 OpenGL 实现（「GPU 执行」层，以后换 Vulkan 只换这里）。每个资源占一个固定的高位纹理单元（32 号起，
 * 不碰原版和 Sodium 用的低位单元），绑定时把同名采样器 uniform 指过去。
 */
public final class GpuRes {
    private GpuRes() {}

    static final int SLOTS = 16;
    private static final Map<String, Res> RESOURCES = new LinkedHashMap<>();
    private static final Res[] SLOT = new Res[SLOTS];
    private static final Map<Object, int[]> LOCATIONS_BY_KEY = new WeakHashMap<>();
    private static final Map<Object, int[]> IMAGES = new WeakHashMap<>();
    private static int version, baseUnit = -1;

    // ---- 能力 ----

    public static boolean supports(Feature f) {
        var caps = GL.getCapabilities();
        return switch (f) {
            case BUFFER_TEXTURE, TEXTURE_3D, TEXTURE_ARRAY -> true;
            case PER_TARGET_BLEND -> TerrainPasses.perTargetBlend();
            case COMPUTE -> caps.OpenGL43 || caps.GL_ARB_compute_shader;
            case STORAGE_BUFFER -> caps.OpenGL43 || caps.GL_ARB_shader_storage_buffer_object;
        };
    }

    public static int maxSize(Feature f) {
        return switch (f) {
            case BUFFER_TEXTURE -> glGetInteger(GL_MAX_TEXTURE_BUFFER_SIZE);
            case TEXTURE_3D -> glGetInteger(GL_MAX_3D_TEXTURE_SIZE);
            case TEXTURE_ARRAY -> glGetInteger(GL_MAX_ARRAY_TEXTURE_LAYERS);
            default -> 0;
        };
    }

    private static int unit(int slot) {
        if (baseUnit < 0) baseUnit = Math.max(16, Math.min(32, glGetInteger(GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS) - SLOTS));
        return baseUnit + slot;
    }

    /** GpuRes 槽位之后的额外高位单元（深度数组等）；超出硬件上限返回 -1。 */
    static int extraUnit(int i) {
        int u = unit(SLOTS - 1) + 1 + i;
        return i < 8 && u < glGetInteger(GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS) ? u : -1;
    }

    // ---- 建 ----

    public static GpuResources.Buffer buffer(String name, Format f, int texels) {
        RenderSystem.assertOnRenderThread();
        if (f != Format.R32F && f != Format.RGBA32F && f != Format.R32UI && f != Format.RGBA32UI)
            throw new IllegalArgumentException("buffer textures take 32-bit formats only");
        if (texels <= 0 || texels > maxSize(Feature.BUFFER_TEXTURE)) throw new IllegalArgumentException("texels " + texels);
        var r = new BufferRes(name, f, texels);
        put(r);
        return r;
    }

    public static GpuResources.Volume volume(String name, Format f, int w, int h, int d, boolean linear) {
        RenderSystem.assertOnRenderThread();
        int max = maxSize(Feature.TEXTURE_3D);
        if (w <= 0 || h <= 0 || d <= 0 || w > max || h > max || d > max) throw new IllegalArgumentException("size");
        var r = new TexRes(name, f, GL_TEXTURE_3D, w, h, d, linear);
        put(r);
        return r;
    }

    public static GpuResources.Layers layers(String name, Format f, int w, int h, int layers, boolean linear) {
        RenderSystem.assertOnRenderThread();
        if (w <= 0 || h <= 0 || layers <= 0 || layers > maxSize(Feature.TEXTURE_ARRAY)) throw new IllegalArgumentException("size");
        var r = new TexRes(name, f, GL_TEXTURE_2D_ARRAY, w, h, layers, linear);
        put(r);
        return r;
    }

    /** 内部用（光源表）：不记脚本登记者，不被脚本重载撤掉。 */
    static BufferRes internalBuffer(String name, int texels) {
        var r = new BufferRes(name, Format.RGBA32F, texels);
        r.internal = true;
        put(r);
        return r;
    }

    private static void put(Res r) {
        Res old = RESOURCES.remove(r.name);
        if (old != null) old.close();
        int slot = -1;
        for (int i = 0; i < SLOTS; i++) if (SLOT[i] == null) { slot = i; break; }
        if (slot < 0) {
            r.close();
            throw new IllegalStateException("at most " + SLOTS + " GPU resources");
        }
        r.slot = slot;
        SLOT[slot] = r;
        RESOURCES.put(r.name, r);
        version++;
    }

    // ---- 绑定（地形、对象、后处理着色器准备 uniform 时调） ----

    static void bind(ShaderInstance s) {
        bind(s, s.getId());
    }

    /** 同上，按程序 ID（计算着色器等不是 ShaderInstance 的程序用；{@code key} 做缓存键）。 */
    static void bind(Object key, int program) {
        SceneLightTable.update();
        if (RESOURCES.isEmpty()) return;
        int[] loc = LOCATIONS_BY_KEY.get(key);
        if (loc == null || loc[0] != version) {
            loc = new int[1 + SLOTS * 2 + 1];
            loc[0] = version;
            for (int i = 0; i < SLOTS; i++) {
                Res r = SLOT[i];
                loc[1 + i * 2] = r == null ? -1 : glGetUniformLocation(program, r.name);
                loc[2 + i * 2] = r == null ? -1 : glGetUniformLocation(program, r.name + "Size");
            }
            loc[1 + SLOTS * 2] = glGetUniformLocation(program, "LightCount");
            LOCATIONS_BY_KEY.put(key, loc);
        }
        int previousProgram = glGetInteger(GL_CURRENT_PROGRAM), previousUnit = glGetInteger(GL_ACTIVE_TEXTURE);
        boolean switched = false;
        for (int i = 0; i < SLOTS; i++) {
            Res r = SLOT[i];
            int sampler = loc[1 + i * 2], size = loc[2 + i * 2];
            if (r == null || (sampler < 0 && size < 0)) continue;
            if (!switched) {
                glUseProgram(program);
                switched = true;
            }
            int unit = unit(i);
            glActiveTexture(GL_TEXTURE0 + unit);
            glBindTexture(r.target, r.texture);
            if (sampler >= 0) glUniform1i(sampler, unit);
            if (size >= 0) glUniform4f(size, r.w, r.h, r.d, r.format.components);
        }
        int count = loc[1 + SLOTS * 2];
        if (count >= 0) {
            if (!switched) {
                glUseProgram(program);
                switched = true;
            }
            glUniform1i(count, SceneLightTable.count());
        }
        if (switched) {
            glActiveTexture(previousUnit);
            glUseProgram(previousProgram);
        }
    }

    /**
     * 计算着色器写资源：声明了 {@code <名字>Image} 的资源按顺序占图像单元（读写，层级纹理整层绑定），
     * 同时照 {@link #bind} 绑采样器。调用方已 {@code glUseProgram}。
     */
    static void bindImages(Object key, int program) {
        bind(key, program);
        glUseProgram(program);
        int[] loc = IMAGES.get(key);
        if (loc == null || loc[0] != version) {
            loc = new int[1 + SLOTS];
            loc[0] = version;
            for (int i = 0; i < SLOTS; i++) loc[1 + i] = SLOT[i] == null ? -1 : glGetUniformLocation(program, SLOT[i].name + "Image");
            IMAGES.put(key, loc);
        }
        int max = glGetInteger(org.lwjgl.opengl.GL42C.GL_MAX_IMAGE_UNITS), next = 0;
        for (int i = 0; i < SLOTS && next < max; i++) {
            Res r = SLOT[i];
            if (r == null || loc[1 + i] < 0) continue;
            org.lwjgl.opengl.GL42C.glBindImageTexture(next, r.texture, 0, r.target != GL_TEXTURE_BUFFER && r.target != GL_TEXTURE_2D,
                    0, org.lwjgl.opengl.GL42C.GL_READ_WRITE, internal(r.format));
            glUniform1i(loc[1 + i], next++);
        }
    }

    public record Allocation(String name,String source,String format,long bytes) {}
    public static java.util.List<Allocation> allocations() {
        RenderSystem.assertOnRenderThread();
        var out=new java.util.ArrayList<Allocation>();
        for(var r:RESOURCES.values()) if(!r.closed && !r.internal)
            out.add(new Allocation(r.name,r.owner==null?"":com.gaodynasty.gdynworld.internal.script.ScriptClasses.sourceOrClass(r.owner),
                    r.format.name(),r.bytes()));
        out.sort(java.util.Comparator.comparingLong(Allocation::bytes).reversed());
        return java.util.List.copyOf(out);
    }

    public static long bytes() {
        long b = 0;
        for (Res r : RESOURCES.values()) b += r.bytes();
        return b;
    }

    public static void purge(Predicate<Class<?>> stale) {
        for (Res r : RESOURCES.values().toArray(Res[]::new)) if (!r.internal && ScriptOwner.stale(stale, r.owner)) r.close();
    }

    public static void clear() {
        for (Res r : RESOURCES.values().toArray(Res[]::new)) if (!r.internal) r.close();
    }

    // ---- 资源 ----

    abstract static class Res implements GpuResources.Resource {
        final String name;
        final Format format;
        final int target;
        int texture, slot, w, h, d;
        Class<?> owner = ScriptOwner.caller();
        boolean closed, internal;

        Res(String name, Format format, int target) {
            this.name = name;
            this.format = format;
            this.target = target;
        }

        @Override public String name() { return name; }
        @Override public Format format() { return format; }
        @Override public boolean closed() { return closed; }
        @Override public long bytes() { return closed ? 0 : (long) w * h * d * texelBytes(format); }

        @Override
        public void close() {
            if (closed) return;
            RenderSystem.assertOnRenderThread();
            closed = true;
            if (texture != 0) glDeleteTextures(texture);
            texture = 0;
            release();
            if (SLOT[slot] == this) SLOT[slot] = null;
            RESOURCES.remove(name, this);
            version++;
        }

        void release() {}

        void check() {
            if (closed) throw new IllegalStateException(name + " closed");
            RenderSystem.assertOnRenderThread();
        }
    }

    static final class BufferRes extends Res implements GpuResources.Buffer {
        int buffer;

        BufferRes(String name, Format f, int texels) {
            super(name, f, GL_TEXTURE_BUFFER);
            w = texels;
            h = d = 1;
            buffer = glGenBuffers();
            int previous = glGetInteger(0x8C2A);
            glBindBuffer(GL_TEXTURE_BUFFER, buffer);
            glBufferData(GL_TEXTURE_BUFFER, (long) texels * texelBytes(f), GL_DYNAMIC_DRAW);
            glBindBuffer(GL_TEXTURE_BUFFER, previous);
            texture = glGenTextures();
            int unit = glGetInteger(GL_ACTIVE_TEXTURE);
            glActiveTexture(GL_TEXTURE0 + unit(SLOTS - 1));
            int bound = glGetInteger(GL_TEXTURE_BINDING_BUFFER);
            glBindTexture(GL_TEXTURE_BUFFER, texture);
            glTexBuffer(GL_TEXTURE_BUFFER, internal(f), buffer);
            glBindTexture(GL_TEXTURE_BUFFER, bound);
            glActiveTexture(unit);
        }

        @Override public int texels() { return w; }

        @Override
        public void set(int offset, float[] data) {
            check();
            if (format.integer) throw new IllegalArgumentException("integer format");
            ByteBuffer b = MemoryUtil.memAlloc(data.length * 4);
            try {
                b.asFloatBuffer().put(data);
                upload(offset, b);
            } finally {
                MemoryUtil.memFree(b);
            }
        }

        @Override
        public void set(int offset, int[] data) {
            check();
            if (!format.integer) throw new IllegalArgumentException("float format");
            ByteBuffer b = MemoryUtil.memAlloc(data.length * 4);
            try {
                b.asIntBuffer().put(data);
                upload(offset, b);
            } finally {
                MemoryUtil.memFree(b);
            }
        }

        void upload(int offset, ByteBuffer b) {
            long start = (long) offset * texelBytes(format);
            if (offset < 0 || start + b.remaining() > (long) w * texelBytes(format)) throw new IndexOutOfBoundsException(name);
            int previous = glGetInteger(0x8C2A);
            glBindBuffer(GL_TEXTURE_BUFFER, buffer);
            glBufferSubData(GL_TEXTURE_BUFFER, start, b);
            glBindBuffer(GL_TEXTURE_BUFFER, previous);
        }

        @Override
        void release() {
            if (buffer != 0) glDeleteBuffers(buffer);
            buffer = 0;
        }
    }

    static final class TexRes extends Res implements GpuResources.Volume, GpuResources.Layers {
        TexRes(String name, Format f, int target, int w, int h, int d, boolean linear) {
            super(name, f, target);
            this.w = w;
            this.h = h;
            this.d = d;
            texture = glGenTextures();
            withBound(() -> {
                glTexImage3D(target, 0, internal(f), w, h, d, 0, pixelFormat(f), f.integer ? GL_UNSIGNED_INT : GL_FLOAT, (ByteBuffer) null);
                int filter = linear && !f.integer ? GL_LINEAR : GL_NEAREST;
                glTexParameteri(target, GL_TEXTURE_MIN_FILTER, filter);
                glTexParameteri(target, GL_TEXTURE_MAG_FILTER, filter);
                glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                glTexParameteri(target, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE);
            });
        }

        @Override
        public TexRes repeat() {
            check();
            withBound(() -> {
                glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_REPEAT);
                glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_REPEAT);
                glTexParameteri(target, GL_TEXTURE_WRAP_R, GL_REPEAT);
            });
            return this;
        }

        @Override public int width() { return w; }
        @Override public int height() { return h; }
        @Override public int depth() { return d; }
        @Override public int layers() { return d; }

        @Override public void set(int x, int y, int z, int w, int h, int d, float[] data) { region(x, y, z, w, h, d, data, null, false); }
        @Override public void set(int x, int y, int z, int w, int h, int d, int[] data) { region(x, y, z, w, h, d, null, data, false); }

        @Override
        public void pack(int x, int y, int z, int w, int h, int d, int[] rgba) {
            if (format != Format.RGBA8) throw new IllegalArgumentException("RGBA8 only");
            region(x, y, z, w, h, d, null, rgba, true);
        }

        @Override public void set(int layer, int x, int y, int w, int h, float[] data) { region(x, y, layer, w, h, 1, data, null, false); }
        @Override public void set(int layer, int x, int y, int w, int h, int[] data) { region(x, y, layer, w, h, 1, null, data, false); }

        private void region(int x, int y, int z, int rw, int rh, int rd, float[] f, int[] i, boolean packed) {
            check();
            if (x < 0 || y < 0 || z < 0 || rw <= 0 || rh <= 0 || rd <= 0 || x + rw > w || y + rh > h || z + rd > d)
                throw new IndexOutOfBoundsException(name);
            int n = rw * rh * rd * (packed ? 1 : format.components);
            if ((f != null ? f.length : i.length) < n) throw new IllegalArgumentException("data too short");
            if (!packed && format.integer != (i != null)) throw new IllegalArgumentException(format.integer ? "integer format" : "float format");
            withBound(() -> {
                int unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING), align = glGetInteger(GL_UNPACK_ALIGNMENT),
                        row = glGetInteger(GL_UNPACK_ROW_LENGTH), image = glGetInteger(GL_UNPACK_IMAGE_HEIGHT),
                        skipRows = glGetInteger(GL_UNPACK_SKIP_ROWS), skipPixels = glGetInteger(GL_UNPACK_SKIP_PIXELS), skipImages = glGetInteger(GL_UNPACK_SKIP_IMAGES);
                glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
                glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
                glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
                glPixelStorei(GL_UNPACK_IMAGE_HEIGHT, 0);
                glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
                glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
                glPixelStorei(GL_UNPACK_SKIP_IMAGES, 0);
                if (f != null) glTexSubImage3D(target, 0, x, y, z, rw, rh, rd, pixelFormat(format), GL_FLOAT, f);
                else glTexSubImage3D(target, 0, x, y, z, rw, rh, rd, pixelFormat(format), packed ? GL_UNSIGNED_INT_8_8_8_8_REV : GL_UNSIGNED_INT, i);
                glPixelStorei(GL_UNPACK_ALIGNMENT, align);
                glPixelStorei(GL_UNPACK_ROW_LENGTH, row);
                glPixelStorei(GL_UNPACK_IMAGE_HEIGHT, image);
                glPixelStorei(GL_UNPACK_SKIP_ROWS, skipRows);
                glPixelStorei(GL_UNPACK_SKIP_PIXELS, skipPixels);
                glPixelStorei(GL_UNPACK_SKIP_IMAGES, skipImages);
                glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
            });
        }

        private void withBound(Runnable r) {
            int unit = glGetInteger(GL_ACTIVE_TEXTURE);
            glActiveTexture(GL_TEXTURE0 + unit(slot >= 0 && SLOT[slot] == this ? slot : SLOTS - 1));
            int binding = glGetInteger(target == GL_TEXTURE_3D ? GL_TEXTURE_BINDING_3D : GL_TEXTURE_BINDING_2D_ARRAY);
            glBindTexture(target, texture);
            try {
                r.run();
            } finally {
                glBindTexture(target, binding);
                glActiveTexture(unit);
            }
        }
    }

    static int texelBytes(Format f) {
        return switch (f) {
            case R8 -> 1;
            case RGBA8, R32F, R32UI -> 4;
            case R16F -> 2;
            case RGBA16F -> 8;
            case RGBA32F, RGBA32UI -> 16;
        };
    }

    static int internal(Format f) {
        return switch (f) {
            case R8 -> GL_R8;
            case RGBA8 -> GL_RGBA8;
            case R16F -> GL_R16F;
            case RGBA16F -> GL_RGBA16F;
            case R32F -> GL_R32F;
            case RGBA32F -> GL_RGBA32F;
            case R32UI -> GL_R32UI;
            case RGBA32UI -> GL_RGBA32UI;
        };
    }

    static int pixelFormat(Format f) {
        if (f.integer) return f.components == 1 ? GL_RED_INTEGER : GL_RGBA_INTEGER;
        return f.components == 1 ? GL_RED : GL_RGBA;
    }
}
