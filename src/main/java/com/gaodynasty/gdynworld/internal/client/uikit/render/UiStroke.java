package com.gaodynasty.gdynworld.internal.client.uikit.render;

import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** 边缘柔和的线：图标、连线、曲线都用它。一次可以攒很多条，一起画。 */
public final class UiStroke {
    private final GuiGraphics g;
    private final Matrix4f pose;
    private final float feather;
    private final Vector3f at = new Vector3f();
    private float[] xyz = new float[576];
    private int[] argb = new int[192];
    private int n;

    private UiStroke(GuiGraphics g) {
        this.g = g;
        pose = new Matrix4f(g.pose().last().pose());
        feather = 0.6f / UiCanvas.scale() / Math.max(0.2f, pose.m00());
    }

    public static UiStroke begin(GuiGraphics g) { return new UiStroke(g); }

    /** 依次连起来的折线，{@code xy} 是 x0 y0 x1 y1…，首尾是圆的。 */
    public UiStroke line(float width, int argb, float... xy) {
        return line(width, argb, argb, xy);
    }

    /** 颜色从头到尾渐变。 */
    public UiStroke line(float width, int from, int to, float... xy) {
        int n = xy.length / 2;
        if (n < 2) return this;
        float r = width / 2;
        float[] nx = new float[n], ny = new float[n];
        for (int i = 0; i < n; i++) {
            // 拐角处用两边方向的平均，长度补一点，线不会变细
            float ax = 0, ay = 0, bx = 0, by = 0;
            if (i > 0) { ax = xy[i * 2] - xy[i * 2 - 2]; ay = xy[i * 2 + 1] - xy[i * 2 - 1]; }
            if (i < n - 1) { bx = xy[i * 2 + 2] - xy[i * 2]; by = xy[i * 2 + 3] - xy[i * 2 + 1]; }
            float la = Math.max(1e-4f, (float) Math.hypot(ax, ay)), lb = Math.max(1e-4f, (float) Math.hypot(bx, by));
            float tx = ax / la + bx / lb, ty = ay / la + by / lb, lt = (float) Math.hypot(tx, ty);
            if (lt < 1e-3f) { tx = bx / lb; ty = by / lb; lt = 1; }
            tx /= lt;
            ty /= lt;
            float cos = i > 0 && i < n - 1 ? Math.max(0.5f, tx * bx / lb + ty * by / lb) : 1f;
            nx[i] = -ty / cos;
            ny[i] = tx / cos;
        }
        for (int i = 0; i < n - 1; i++) {
            int c0 = UiAnimator.lerpArgb(from, to, i / (float) (n - 1)), c1 = UiAnimator.lerpArgb(from, to, (i + 1) / (float) (n - 1));
            float x0 = xy[i * 2], y0 = xy[i * 2 + 1], x1 = xy[i * 2 + 2], y1 = xy[i * 2 + 3];
            band(x0, y0, nx[i], ny[i], x1, y1, nx[i + 1], ny[i + 1], -r, r, c0, c0, c1, c1);
            band(x0, y0, nx[i], ny[i], x1, y1, nx[i + 1], ny[i + 1], r, r + feather, c0, c0 & 0xFFFFFF, c1, c1 & 0xFFFFFF);
            band(x0, y0, nx[i], ny[i], x1, y1, nx[i + 1], ny[i + 1], -r - feather, -r, c0 & 0xFFFFFF, c0, c1 & 0xFFFFFF, c1);
        }
        cap(xy[0], xy[1], r, from, (float) Math.atan2(-ny[0], -nx[0]));
        cap(xy[n * 2 - 2], xy[n * 2 - 1], r, to, (float) Math.atan2(ny[n - 1], nx[n - 1]));
        return this;
    }

    /** 从 (x0,y0) 水平出去、水平进到 (x1,y1) 的弯线。 */
    public UiStroke curve(float width, int from, int to, float x0, float y0, float x1, float y1) {
        float d = Math.max(24f, Math.abs(x1 - x0) * 0.5f);
        int steps = Math.clamp((int) (Math.hypot(x1 - x0, y1 - y0) / 6), 8, 40);
        float[] xy = new float[(steps + 1) * 2];
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps, u = 1 - t;
            float a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, e = t * t * t;
            xy[i * 2] = a * x0 + b * (x0 + d) + c * (x1 - d) + e * x1;
            xy[i * 2 + 1] = (a + b) * y0 + (c + e) * y1;
        }
        return line(width, from, to, xy);
    }

    /** 往下、横着、再往下的折线，拐角是圆的。树的连线用。 */
    public UiStroke elbow(float width, int from, int to, float x0, float y0, float x1, float y1) {
        float mid = (y0 + y1) / 2, r = Math.min(7f, Math.min(Math.abs(x1 - x0) / 2, Math.abs(y1 - y0) / 2));
        if (r < 0.5f) return line(width, from, to, x0, y0, x1, y1);
        float side = Math.signum(x1 - x0);
        float[] xy = new float[28];
        xy[0] = x0;
        xy[1] = y0;
        for (int i = 0; i < 6; i++) {
            double a = Math.PI / 2 * i / 5;
            float s = (float) Math.sin(a) * r, c = (float) Math.cos(a) * r;
            xy[2 + i * 2] = x0 + side * (r - c);
            xy[3 + i * 2] = mid - r + s;
            xy[14 + i * 2] = x1 - side * (r - s);
            xy[15 + i * 2] = mid + r - c;
        }
        xy[26] = x1;
        xy[27] = y1;
        return line(width, from, to, xy);
    }

    /** 空心圆。 */
    public UiStroke ring(float cx, float cy, float radius, float width, int argb) {
        int n = 24;
        float[] xy = new float[(n + 1) * 2];
        for (int i = 0; i <= n; i++) {
            double a = i * Math.PI * 2 / n;
            xy[i * 2] = cx + (float) Math.cos(a) * radius;
            xy[i * 2 + 1] = cy + (float) Math.sin(a) * radius;
        }
        return line(width, argb, xy);
    }

    public UiStroke dot(float cx, float cy, float radius, int argb) {
        cap(cx, cy, radius, argb, 0);
        cap(cx, cy, radius, argb, (float) Math.PI);
        return this;
    }

    /** 一段圆弧，角度从正上方起顺时针，颜色按角度给。 */
    public UiStroke arc(float cx, float cy, float radius, float width, float from, float to, java.util.function.IntUnaryOperator argb) {
        int n = Math.max(2, (int) Math.ceil(Math.abs(to - from) / Math.clamp(360f / Math.max(6f, radius), 3f, 12f)));
        float in = Math.max(0f, radius - width / 2), out = radius + width / 2;
        for (int i = 0; i < n; i++) {
            float d0 = from + (to - from) * i / n, d1 = from + (to - from) * (i + 1) / n;
            double a = Math.toRadians(d0), b = Math.toRadians(d1);
            float ax = (float) Math.sin(a), ay = -(float) Math.cos(a), bx = (float) Math.sin(b), by = -(float) Math.cos(b);
            int c0 = argb.applyAsInt(Math.round(d0)), c1 = argb.applyAsInt(Math.round(d1));
            band(cx, cy, ax, ay, cx, cy, bx, by, in, out, c0, c0, c1, c1);
            band(cx, cy, ax, ay, cx, cy, bx, by, out, out + feather, c0, c0 & 0xFFFFFF, c1, c1 & 0xFFFFFF);
            if (in > 0) band(cx, cy, ax, ay, cx, cy, bx, by, Math.max(0, in - feather), in, c0 & 0xFFFFFF, c0, c1 & 0xFFFFFF, c1);
        }
        return this;
    }

    private void cap(float x, float y, float r, int c, float start) {
        int n = 6, clear = c & 0xFFFFFF;
        for (int i = 0; i < n; i++) {
            double a = start - i * Math.PI / n, b = start - (i + 1) * Math.PI / n;
            float ax = (float) Math.cos(a), ay = (float) Math.sin(a), bx = (float) Math.cos(b), by = (float) Math.sin(b), o = r + feather;
            tri(x, y, c, x + ax * r, y + ay * r, c, x + bx * r, y + by * r, c);
            tri(x + ax * r, y + ay * r, c, x + ax * o, y + ay * o, clear, x + bx * o, y + by * o, clear);
            tri(x + ax * r, y + ay * r, c, x + bx * o, y + by * o, clear, x + bx * r, y + by * r, c);
        }
    }

    private void band(float x0, float y0, float nx0, float ny0, float x1, float y1, float nx1, float ny1, float a, float b, int c0a, int c0b, int c1a, int c1b) {
        float ax = x0 + nx0 * a, ay = y0 + ny0 * a, bx = x0 + nx0 * b, by = y0 + ny0 * b;
        float cx = x1 + nx1 * b, cy = y1 + ny1 * b, dx = x1 + nx1 * a, dy = y1 + ny1 * a;
        tri(ax, ay, c0a, bx, by, c0b, cx, cy, c1b);
        tri(ax, ay, c0a, cx, cy, c1b, dx, dy, c1a);
    }

    public void tri(float ax, float ay, int a, float bx, float by, int b, float cx, float cy, int c) {
        if ((n + 3) * 3 > xyz.length) {
            xyz = java.util.Arrays.copyOf(xyz, xyz.length * 2);
            argb = java.util.Arrays.copyOf(argb, xyz.length / 3);
        }
        put(ax, ay, a);
        put(bx, by, b);
        put(cx, cy, c);
    }

    private void put(float x, float y, int c) {
        pose.transformPosition(x, y, 0, at);
        xyz[n * 3] = at.x;
        xyz[n * 3 + 1] = at.y;
        xyz[n * 3 + 2] = at.z;
        argb[n++] = c;
    }

    public void draw() {
        if (n > 0) UiBatch.lines(g, xyz, argb, n);
        n = 0;
    }
}
