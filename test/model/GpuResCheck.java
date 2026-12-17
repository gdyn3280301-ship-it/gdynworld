package com.gaodynasty.gdynworld.internal.client.fx;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL33C.*;
import com.gaodynasty.gdynworld.api.render.GpuResources;

/** 离线检查通用 GPU 资源：建、局部写、读回、关闭后槽位和显存释放、高位纹理单元不动低位单元。 */
public final class GpuResCheck {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("PASS " + what);
    }

    public static void main(String[] a) {
        glfwInit();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        long w = glfwCreateWindow(16, 16, "gpu", 0, 0);
        glfwMakeContextCurrent(w);
        org.lwjgl.opengl.GL.createCapabilities();
        com.mojang.blaze3d.systems.RenderSystem.initRenderThread();
        int low = glGenTextures();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, low);

        var buf = GpuRes.buffer("TestBuf", GpuResources.Format.RGBA32F, 8);
        buf.set(2, new float[] {1, 2, 3, 4});
        int bufferId = ((GpuRes.BufferRes) buf).buffer;
        glBindBuffer(GL_TEXTURE_BUFFER, bufferId);
        float[] back = new float[8 * 4];
        glGetBufferSubData(GL_TEXTURE_BUFFER, 0, back);
        check(back[8] == 1 && back[11] == 4 && back[0] == 0, "buffer partial write");

        var vol = GpuRes.volume("TestVol", GpuResources.Format.R32F, 4, 4, 4, true);
        vol.set(1, 1, 1, 2, 2, 2, new float[] {1, 2, 3, 4, 5, 6, 7, 8});
        glBindTexture(GL_TEXTURE_3D, ((GpuRes.TexRes) vol).texture);
        float[] v = new float[64];
        glGetTexImage(GL_TEXTURE_3D, 0, GL_RED, GL_FLOAT, v);
        check(v[1 + 4 + 16] == 1 && v[2 + 8 + 32] == 8 && v[0] == 0, "volume region write");

        var lay = GpuRes.layers("TestLay", GpuResources.Format.RGBA32UI, 2, 2, 3, false);
        lay.set(2, 1, 0, 1, 1, new int[] {7, 8, 9, 10});
        glBindTexture(GL_TEXTURE_2D_ARRAY, ((GpuRes.TexRes) lay).texture);
        int[] l = new int[2 * 2 * 3 * 4];
        glGetTexImage(GL_TEXTURE_2D_ARRAY, 0, GL_RGBA_INTEGER, GL_UNSIGNED_INT, l);
        check(l[(2 * 4 + 1) * 4] == 7 && l[(2 * 4 + 1) * 4 + 3] == 10, "layer write");

        glActiveTexture(GL_TEXTURE0);
        check(glGetInteger(GL_TEXTURE_BINDING_2D) == low, "unit 0 untouched");
        long bytes = GpuRes.bytes();
        check(bytes == 8 * 16 + 64 * 4 + 12 * 16, "bytes " + bytes);
        var again = GpuRes.volume("TestVol", GpuResources.Format.R8, 2, 2, 2, false);
        check(vol.closed() && !again.closed(), "same name replaces");
        GpuRes.clear();
        check(GpuRes.bytes() == 0 && buf.closed(), "clear releases");
        boolean threw = false;
        try { buf.set(0, new float[4]); } catch (IllegalStateException e) { threw = true; }
        check(threw, "closed resource rejects writes");
        for (int i = 0; i < GpuRes.SLOTS; i++) GpuRes.buffer("S" + i, GpuResources.Format.R32F, 4);
        threw = false;
        try { GpuRes.buffer("over", GpuResources.Format.R32F, 4); } catch (IllegalStateException e) { threw = true; }
        check(threw, "slot limit");
        check(glGetError() == GL_NO_ERROR, "no GL error");
    }
}
