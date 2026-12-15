package com.gaodynasty.gdynworld.internal.client.fx;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.lwjgl.opengl.GL32C.*;

/** Full-size color targets owned by the main world pass. Never attach a sampled image for writing. */
final class PostTargets implements AutoCloseable {
    static final String OUTPUT = "@output", INPUT = "@input:", HISTORY = "@history:";
    private static final long LIMIT = 128L << 20;
    private static final float[] TRANSPARENT = new float[4];
    private final Map<String,Slot> slots = new HashMap<>();
    private final Set<String> history = new HashSet<>();
    private Object world;
    private int width, height;
    private boolean hdr, reset;
    private long bytes;

    private static final class Image {
        int fbo, texture;
        void release() {
            if (fbo != 0) glDeleteFramebuffers(fbo);
            if (texture != 0) glDeleteTextures(texture);
            texture = fbo = 0;
        }
    }

    private final class Slot {
        final Image[] pair = {new Image(),new Image()};
        long owner;
        boolean declared, written, hasPrevious, failed;
        int front;

        void free(int index) {
            if (pair[index].fbo != 0) bytes -= imageBytes();
            pair[index].release();
        }

        void release() { free(0); free(1); }

        boolean allocate(int index) {
            var image = pair[index];
            if (image.fbo != 0) return true;
            if (imageBytes() > LIMIT - bytes) return false;
            try {
                image.texture = PassState.texture(hdr ? GL_RGBA16F : GL_RGBA8, width, height);
                image.fbo = glGenFramebuffers();
                if (image.texture == 0 || image.fbo == 0) throw new IllegalStateException("Post target unavailable");
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER, image.fbo);
                PassState.attach(GL_COLOR_ATTACHMENT0, image.texture);
                PassState.check();
                bytes += imageBytes();
                return true;
            } catch (RuntimeException error) {
                image.release();
                throw error;
            }
        }
    }

    long bytes() { return bytes; }
    private long imageBytes() { return (long)width * height * (hdr ? 8 : 4); }
    void invalidate() { reset = true; }

    void begin(Object level, int w, int h, boolean floating) {
        if (world != level || width != w || height != h || hdr != floating) close();
        world = level;
        width = w;
        height = h;
        hdr = floating;
        history.clear();
        for (var slot : slots.values()) {
            slot.hasPrevious = !reset && slot.written;
            if (reset) slot.failed = false;
            slot.declared = slot.written = false;
        }
        reset = false;
    }

    void declare(long owner, Map<String,String> textures) {
        for (var e : textures.entrySet()) if (e.getKey().startsWith(HISTORY)) history.add(e.getValue());
        var output = textures.get(OUTPUT);
        if (output == null) return;
        var slot = slots.computeIfAbsent(output, key -> new Slot());
        if (slot.declared) return;
        slot.declared = true;
        if (slot.owner != owner) slot.failed = slot.hasPrevious = false;
        slot.owner = owner;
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

    // -1: missing producer. 0: first frame of a valid history, seed from the scene.
    int read(String name, boolean previous) {
        var slot = slots.get(name);
        if (slot == null || !slot.declared) return -1;
        if (previous) return slot.hasPrevious ? slot.pair[slot.front].texture : 0;
        if (!slot.written) return -1;
        return slot.pair[history.contains(name) ? 1-slot.front : 0].texture;
    }

    boolean draw(String name, long owner, Runnable render) {
        var slot = slots.get(name);
        if (slot == null || slot.owner != owner || slot.written || width <= 0 || height <= 0) return false;
        if (slot.failed) return false;
        boolean keep = history.contains(name);
        int needed = (slot.pair[0].fbo == 0 ? 1 : 0) + (keep && slot.pair[1].fbo == 0 ? 1 : 0);
        if (needed * imageBytes() > LIMIT - bytes) return false;
        int dest = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            if (needed != 0) {
                int texture = glGetInteger(GL_TEXTURE_BINDING_2D);
                int unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
                try {
                    glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
                    if (!slot.allocate(0) || (keep && !slot.allocate(1))) {
                        slot.release();
                        slot.hasPrevious = false;
                        return false;
                    }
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
            render.run();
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
        history.clear();
        world = null;
        reset = false;
    }
}
