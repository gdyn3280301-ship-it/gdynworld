package com.gaodynasty.gdynworld.internal.client.fx;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * 沿一个平面切开画：平面后面的不画。所有核心着色器的顶点程序编译时都多写一句 {@code gl_ClipDistance}（{@link #source}），
 * 平时没打开就不起作用；打开时把平面换到裁剪坐标交给它，哪种顶点格式、哪个着色器都一样。
 */
public final class Clip {
    private static final String NAME = "GdynClip";
    private static final Vector4f PLANE = new Vector4f();
    private static boolean on;

    private Clip() {}

    /** 平面是相对镜头的坐标：{@code 法线·p + d >= 0} 的留下。 */
    public static void on(Vector4f plane, Matrix4f view, Matrix4f projection) {
        new Matrix4f(projection).mul(view).invert().transpose().transform(plane, PLANE);
        on = true;
        GL11.glEnable(GL30.GL_CLIP_DISTANCE0);
    }

    public static void off() {
        on = false;
        GL11.glDisable(GL30.GL_CLIP_DISTANCE0);
    }

    /** 着色器已经绑好了。 */
    public static void bind(int program) {
        if (!on) return;
        int at = GL20.glGetUniformLocation(program, NAME);
        if (at >= 0) GL20.glUniform4f(at, PLANE.x, PLANE.y, PLANE.z, PLANE.w);
    }

    /** 给顶点着色器补上那一句。看不懂的写法原样放过。 */
    public static String source(String s) {
        int main = s.indexOf("void main"), end = s.lastIndexOf('}');
        if (main < 0 || end < main || s.contains("gl_ClipDistance") || !s.contains("gl_Position")) return s;
        return s.substring(0, main) + "uniform vec4 " + NAME + ";\n" + s.substring(main, end) + "    gl_ClipDistance[0] = dot(gl_Position, " + NAME + ");\n" + s.substring(end);
    }
}
