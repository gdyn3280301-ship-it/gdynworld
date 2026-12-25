package com.gaodynasty.gdynworld.internal.client.fx;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.lwjgl.opengl.GL32C.*;

/** Script-sized color targets owned by the main world pass. Never attach a sampled image for writing. */
final class PostTargets implements AutoCloseable {
    static final String OUTPUT = "@output", INPUT = "@input:", HISTORY = "@history:";
    private static final long LIMIT = 512L << 20;
    private static final float[] TRANSPARENT = new float[4];
    private final Map<String,Slot> slots = new HashMap<>();
    private final Set<String> history = new HashSet<>();
    private Object world;
    private int width, height;
    private boolean hdr, reset;
    private long bytes;

    // Keep a small pool across producer changes. Idle images count against the same hard limit.
    private final java.util.ArrayDeque<Image> idle = new java.util.ArrayDeque<>();
    private int frame;
    private final int[] viewport = new int[4];
    private static final int[] FORMATS = {0, GL_RGBA8, GL_RGBA16F, GL_R8, GL_R16F, GL_RG8, GL_RG16F, GL_R32F, GL_RG32F};
    private static final int[] STRIDE = {0, 4, 8, 1, 2, 2, 4, 4, 8};

    private final class Image {
        int fbo, texture, w, h, format, retired;
        long size() { return (long)w*h*STRIDE[format]; }
        void release() {
            if (fbo != 0) glDeleteFramebuffers(fbo);
            if (texture != 0) glDeleteTextures(texture);
            texture = fbo = 0;
        }
    }

    private void evict() {
        Image image = idle.removeFirst();
        bytes -= image.size();
        image.release();
    }

    private final class Slot {
        final Image[] pair = new Image[2];
        long owner, lastReader;
        boolean temporary;
        boolean declared, written, hasPrevious, failed;
        int front, w, h, format;

        void free(int index) {
            Image image = pair[index];
            if (image == null) return;
            pair[index] = null;
            image.retired = frame;
            idle.addLast(image);
            if (idle.size() > 8) evict();
        }

        void release() { free(0); free(1); }

        long size() { return (long)w*h*STRIDE[format]; }

        void reuse(int index) {
            if (pair[index] != null || idle.isEmpty()) return;
            var it = idle.iterator();
            while (it.hasNext()) {
                Image candidate = it.next();
                if (candidate.w == w && candidate.h == h && candidate.format == format) {
                    it.remove();
                    pair[index] = candidate;
                    return;
                }
            }
        }

        void allocate(int index) {
            if (pair[index] != null) return;
            Image image = new Image();
            image.w = w;
            image.h = h;
            image.format = format;
            try {
                image.texture = PassState.texture(FORMATS[format], w, h);
                image.fbo = glGenFramebuffers();
                if (image.texture == 0 || image.fbo == 0) throw new IllegalStateException("Post target unavailable");
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER, image.fbo);
                PassState.attach(GL_COLOR_ATTACHMENT0, image.texture);
                PassState.check();
                bytes += size();
                pair[index] = image;
            } catch (RuntimeException error) {
                image.release();
                throw error;
            }
        }
    }

    long bytes() { return bytes; }
    long idleBytes() {
        long total = 0;
        for (Image image : idle) total += image.size();
        return total;
    }
    int width(String name) { return slots.get(name).w; }
    int height(String name) { return slots.get(name).h; }
    void invalidate() { reset = true; }

    boolean available(String name,Object level,int w,int h,boolean floating) {
        Slot slot=slots.get(name);
        return !reset && level==world && width==w && height==h && floating==hdr
                && slot!=null && slot.written && !slot.failed;
    }

    void begin(Object level, int w, int h, boolean floating) {
        if (world != level || width != w || height != h || hdr != floating) close();
        frame++;
        while (!idle.isEmpty() && frame - idle.getFirst().retired > 30) evict();
        world = level;
        width = w;
        height = h;
        hdr = floating;
        history.clear();
        for (var slot : slots.values()) {
            slot.hasPrevious = !reset && slot.written;
            if (reset) slot.failed = false;
            slot.declared = slot.written = false;
            slot.lastReader = 0;
        }
        reset = false;
    }

    void declare(long owner, Map<String,String> textures) {
        declare(owner, textures, null);
    }

    // Positive axes are relative, negative axes are absolute pixel counts.
    void declare(long owner, Map<String,String> textures, float[] spec) {
        declare(owner,textures,spec,hdr);
    }

    void declare(long owner, Map<String,String> textures, float[] spec, boolean floating) {
        for (var e : textures.entrySet()) {
            if (e.getKey().startsWith(HISTORY)) history.add(e.getValue());
            else if (e.getKey().startsWith(INPUT))
                slots.computeIfAbsent(e.getValue(), key -> new Slot()).lastReader = owner;
        }
        var output = textures.get(OUTPUT);
        if (output == null) return;
        var slot = slots.computeIfAbsent(output, key -> new Slot());
        if (slot.declared) return;
        slot.declared = true;
        int w = width, h = height, format = floating ? 2 : 1;
        slot.temporary = spec != null && spec.length == 4 && spec[3] == 1;
        if (spec != null) {
            if ((spec.length != 3 && !slot.temporary) || !(spec[2] >= 0 && spec[2] < FORMATS.length && spec[2] == (int)spec[2])) {
                w = h = 0;
            } else {
                w = axis(width, spec[0]);
                h = axis(height, spec[1]);
                if (spec[2] != 0) format = (int)spec[2];
            }
        }
        if (slot.w != w || slot.h != h || slot.format != format) {
            slot.release();
            slot.front = 0;
            slot.failed = slot.hasPrevious = false;
            slot.w = w;
            slot.h = h;
            slot.format = format;
        }
        if (slot.owner != owner) slot.failed = slot.hasPrevious = false;
        slot.owner = owner;
    }

    private static int axis(int base, float value) {
        if (value < 0 && value >= -16384 && value == (int)value) return -(int)value;
        return value > 0 && value <= 1 ? (int)Math.ceil(base * (double)value) : 0;
    }

    void prepare() {
        var it = slots.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            var slot = e.getValue();
            if (!slot.declared) {
                slot.release();
                it.remove();
            } else if (!history.contains(e.getKey())) {
                slot.free(1);
                slot.front = 0;
                slot.hasPrevious = false;
            }
        }
    }

    // Declaration and submission traverse the same ordered list. Retire after the draw, never at bind.
    void consumed(long reader, Map<String,String> textures) {
        for (var entry : textures.entrySet()) {
            if (!entry.getKey().startsWith(INPUT)) continue;
            String name = entry.getValue();
            Slot slot = slots.get(name);
            if (slot == null || !slot.temporary || !slot.written || slot.lastReader != reader
                    || history.contains(name)) continue;
            slot.free(0);
            slot.written = false;
        }
    }

    // -1: missing producer. 0: first frame of a valid history, seed from the scene.
    int read(String name, boolean previous) {
        var slot = slots.get(name);
        if (slot == null || !slot.declared || slot.failed || slot.w <= 0 || slot.h <= 0) return -1;
        if (previous) return slot.hasPrevious ? slot.pair[slot.front].texture : 0;
        if (!slot.written) return -1;
        return slot.pair[history.contains(name) ? 1-slot.front : 0].texture;
    }

    boolean draw(String name, long owner, Runnable render) {
        var slot = slots.get(name);
        if (slot == null || slot.owner != owner || slot.written || width <= 0 || height <= 0) return false;
        if (slot.failed || slot.w <= 0 || slot.h <= 0) return false;
        boolean keep = history.contains(name);
        if (slot.size() * (keep ? 2 : 1) > LIMIT) return false;
        slot.reuse(0);
        if (keep) slot.reuse(1);
        int needed = (slot.pair[0] == null ? 1 : 0) + (keep && slot.pair[1] == null ? 1 : 0);
        while (needed * slot.size() > LIMIT - bytes && !idle.isEmpty()) evict();
        if (needed * slot.size() > LIMIT - bytes) {
            slot.release();
            slot.hasPrevious = false;
            return false;
        }
        int dest = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            if (needed != 0) {
                int texture = glGetInteger(GL_TEXTURE_BINDING_2D);
                int unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
                try {
                    glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
                    slot.allocate(0);
                    if (keep) slot.allocate(1);
                } catch (RuntimeException failure) {
                    slot.release();
                    slot.hasPrevious = false;
                    slot.failed = true;
                    com.mojang.logging.LogUtils.getLogger().warn("Offscreen target unavailable: {}", name, failure);
                    return false;
                } finally {
                    glBindBuffer(GL_PIXEL_UNPACK_BUFFER,unpack);
                    glBindTexture(GL_TEXTURE_2D,texture);
                }
            }
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,slot.pair[keep ? 1-slot.front : 0].fbo);
            glClearBufferfv(GL_COLOR,0,TRANSPARENT);
            if (slot.w == width && slot.h == height) render.run();
            else {
                glGetIntegerv(GL_VIEWPORT, viewport);
                glViewport(0, 0, slot.w, slot.h);
                try { render.run(); }
                finally { glViewport(viewport[0], viewport[1], viewport[2], viewport[3]); }
            }
            slot.written = true;
            return true;
        } finally {
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,dest);
        }
    }

    void finish() {
        for (var entry : slots.entrySet()) {
            var slot = entry.getValue();
            if (slot.written && history.contains(entry.getKey())) slot.front = 1-slot.front;
        }
    }

    @Override public void close() {
        for (var slot : slots.values()) slot.release();
        slots.clear();
        while (!idle.isEmpty()) evict();
        history.clear();
        world = null;
        reset = false;
    }
}
