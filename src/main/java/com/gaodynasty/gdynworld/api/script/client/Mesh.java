package com.gaodynasty.gdynworld.api.script.client;

import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 一块三角形网格（位置 + UV + 颜色，{@code POSITION_TEX_COLOR}），坐标相对一个原点（画的时候加上原点、减去镜头）。
 * 用来给脚本着色器画真 3D 的东西：球、半球、圆柱、圆环、丝带拖尾，或者自己一个个加三角形。
 * <pre>{@code
 * Mesh ball = Mesh.sphere(2, 24);                                   // 半径 2 的球，uv = (经度, 纬度)
 * ClientShaders.mesh(pos, ball, "server:bubble", Shaders.sphere(2).loop().color(0x66CCFF));
 * draw.shaderMesh("server:trail", Mesh.ribbon(points, 0.3F, draw.camera(), 0xFFFFFFFF), Vec3.ZERO, look);  // 每帧现画
 * }</pre>
 * 着色器拿到的：{@code uv}、{@code vertexColor}、{@code fragPos}（相对镜头的位置，内置顶点着色器给）、uniform {@code Center}（原点相对镜头）。
 * 球的法线 = {@code normalize(fragPos - Center)}，看过去的方向 = {@code normalize(fragPos)}，做菲涅尔边缘光就够了。
 */
public final class Mesh {
    float[] data = new float[6 * 64];   // x y z u v color(作为 int 位)
    int count;

    public Mesh() {}

    /** 顶点数。 */
    public int vertices() {
        return count;
    }

    public Mesh vertex(double x, double y, double z, double u, double v, int argb) {
        if ((count + 1) * 6 > data.length) {
            data = java.util.Arrays.copyOf(data, data.length * 2);
        }
        int i = count * 6;
        data[i] = (float) x;
        data[i + 1] = (float) y;
        data[i + 2] = (float) z;
        data[i + 3] = (float) u;
        data[i + 4] = (float) v;
        data[i + 5] = Float.intBitsToFloat(argb);
        count++;
        return this;
    }

    public Mesh triangle(Vec3 a, float ua, float va, Vec3 b, float ub, float vb, Vec3 c, float uc, float vc, int argb) {
        vertex(a.x, a.y, a.z, ua, va, argb);
        vertex(b.x, b.y, b.z, ub, vb, argb);
        return vertex(c.x, c.y, c.z, uc, vc, argb);
    }

    /** 四边形 a b c d（逆时针），uv 依次 (0,0) (0,1) (1,1) (1,0)。 */
    public Mesh quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb) {
        triangle(a, 0, 0, b, 0, 1, c, 1, 1, argb);
        return triangle(a, 0, 0, c, 1, 1, d, 1, 0, argb);
    }

    /** 整体挪动。 */
    public Mesh translate(double dx, double dy, double dz) {
        for (int i = 0; i < count; i++) {
            data[i * 6] += (float) dx;
            data[i * 6 + 1] += (float) dy;
            data[i * 6 + 2] += (float) dz;
        }
        return this;
    }

    /** 整体缩放（以原点为中心）。 */
    public Mesh scale(double sx, double sy, double sz) {
        for (int i = 0; i < count; i++) {
            data[i * 6] *= (float) sx;
            data[i * 6 + 1] *= (float) sy;
            data[i * 6 + 2] *= (float) sz;
        }
        return this;
    }

    /** 绕 Y 轴转（度）。 */
    public Mesh rotateY(double degrees) {
        double r = Math.toRadians(degrees), c = Math.cos(r), s = Math.sin(r);
        for (int i = 0; i < count; i++) {
            float x = data[i * 6], z = data[i * 6 + 2];
            data[i * 6] = (float) (x * c + z * s);
            data[i * 6 + 2] = (float) (-x * s + z * c);
        }
        return this;
    }

    /** 绕 X 轴转（度）。 */
    public Mesh rotateX(double degrees) {
        double r = Math.toRadians(degrees), c = Math.cos(r), s = Math.sin(r);
        for (int i = 0; i < count; i++) {
            float y = data[i * 6 + 1], z = data[i * 6 + 2];
            data[i * 6 + 1] = (float) (y * c - z * s);
            data[i * 6 + 2] = (float) (y * s + z * c);
        }
        return this;
    }

    /** 所有顶点换成这个颜色（ARGB）。 */
    public Mesh color(int argb) {
        for (int i = 0; i < count; i++) {
            data[i * 6 + 5] = Float.intBitsToFloat(argb);
        }
        return this;
    }

    /** 引擎用：原始数据（每个顶点 6 个 float）。 */
    public float[] raw() {
        return data;
    }

    // ---- 现成的形状（原点在中心或底面中心，uv 见各自说明） ----

    /** 球：uv = (经度 0→1, 纬度 0 顶 →1 底)。{@code segments} 是经度方向的段数（纬度一半），8～64。 */
    public static Mesh sphere(double radius, int segments) {
        return sphereBand(radius, segments, 0, 1);
    }

    /** 上半球（穹顶），底面在原点。uv.y 0 顶 → 1 底边。 */
    public static Mesh dome(double radius, int segments) {
        Mesh m = sphereBand(radius, segments, 0, 0.5);
        for (int i = 0; i < m.count; i++) {
            m.data[i * 6 + 4] *= 2;
        }
        return m;
    }

    private static Mesh sphereBand(double r, int segments, double from, double to) {
        int lon = Math.clamp(segments, 8, 64), lat = Math.max(4, lon / 2);
        Mesh m = new Mesh();
        int white = 0xFFFFFFFF;
        int lat0 = (int) Math.round(from * lat), lat1 = (int) Math.round(to * lat);
        for (int j = lat0; j < lat1; j++) {
            double v0 = j / (double) lat, v1 = (j + 1) / (double) lat;
            double t0 = v0 * Math.PI, t1 = v1 * Math.PI;
            for (int i = 0; i < lon; i++) {
                double u0 = i / (double) lon, u1 = (i + 1) / (double) lon;
                double p0 = u0 * Math.PI * 2, p1 = u1 * Math.PI * 2;
                Vec3 a = sph(r, t0, p0), b = sph(r, t1, p0), c = sph(r, t1, p1), d = sph(r, t0, p1);
                m.triangle(a, (float) u0, (float) v0, b, (float) u0, (float) v1, c, (float) u1, (float) v1, white);
                m.triangle(a, (float) u0, (float) v0, c, (float) u1, (float) v1, d, (float) u1, (float) v0, white);
            }
        }
        return m;
    }

    private static Vec3 sph(double r, double theta, double phi) {
        return new Vec3(r * Math.sin(theta) * Math.cos(phi), r * Math.cos(theta), r * Math.sin(theta) * Math.sin(phi));
    }

    /** 圆柱侧面（不封口），底面中心在原点。uv = (绕一圈 0→1, 高度 0 底 →1 顶)。{@code topRadius} 和底不同就是圆台。 */
    public static Mesh cylinder(double radius, double topRadius, double height, int segments) {
        int n = Math.clamp(segments, 6, 96);
        Mesh m = new Mesh();
        for (int i = 0; i < n; i++) {
            double u0 = i / (double) n, u1 = (i + 1) / (double) n;
            double a0 = u0 * Math.PI * 2, a1 = u1 * Math.PI * 2;
            Vec3 b0 = new Vec3(Math.cos(a0) * radius, 0, Math.sin(a0) * radius), b1 = new Vec3(Math.cos(a1) * radius, 0, Math.sin(a1) * radius);
            Vec3 t0 = new Vec3(Math.cos(a0) * topRadius, height, Math.sin(a0) * topRadius), t1 = new Vec3(Math.cos(a1) * topRadius, height, Math.sin(a1) * topRadius);
            m.triangle(b0, (float) u0, 0, t0, (float) u0, 1, t1, (float) u1, 1, 0xFFFFFFFF);
            m.triangle(b0, (float) u0, 0, t1, (float) u1, 1, b1, (float) u1, 0, 0xFFFFFFFF);
        }
        return m;
    }

    /** 圆环体（甜甜圈），躺在水平面上。uv = (绕大圈 0→1, 绕管子 0→1)。 */
    public static Mesh torus(double radius, double tube, int segments) {
        int n = Math.clamp(segments, 8, 96), k = Math.max(6, n / 3);
        Mesh m = new Mesh();
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < k; j++) {
                float u0 = i / (float) n, u1 = (i + 1) / (float) n, v0 = j / (float) k, v1 = (j + 1) / (float) k;
                Vec3 a = tor(radius, tube, u0, v0), b = tor(radius, tube, u0, v1), c = tor(radius, tube, u1, v1), d = tor(radius, tube, u1, v0);
                m.triangle(a, u0, v0, b, u0, v1, c, u1, v1, 0xFFFFFFFF);
                m.triangle(a, u0, v0, c, u1, v1, d, u1, v0, 0xFFFFFFFF);
            }
        }
        return m;
    }

    private static Vec3 tor(double R, double r, double u, double v) {
        double a = u * Math.PI * 2, b = v * Math.PI * 2;
        double ring = R + r * Math.cos(b);
        return new Vec3(Math.cos(a) * ring, r * Math.sin(b), Math.sin(a) * ring);
    }

    /** 平的圆环（地面光圈），水平。uv = (绕一圈 0→1, 内 0 → 外 1)。 */
    public static Mesh ring(double inner, double outer, int segments) {
        int n = Math.clamp(segments, 8, 128);
        Mesh m = new Mesh();
        for (int i = 0; i < n; i++) {
            double u0 = i / (double) n, u1 = (i + 1) / (double) n;
            double a0 = u0 * Math.PI * 2, a1 = u1 * Math.PI * 2;
            Vec3 i0 = new Vec3(Math.cos(a0) * inner, 0, Math.sin(a0) * inner), i1 = new Vec3(Math.cos(a1) * inner, 0, Math.sin(a1) * inner);
            Vec3 o0 = new Vec3(Math.cos(a0) * outer, 0, Math.sin(a0) * outer), o1 = new Vec3(Math.cos(a1) * outer, 0, Math.sin(a1) * outer);
            m.triangle(i0, (float) u0, 0, o0, (float) u0, 1, o1, (float) u1, 1, 0xFFFFFFFF);
            m.triangle(i0, (float) u0, 0, o1, (float) u1, 1, i1, (float) u1, 0, 0xFFFFFFFF);
        }
        return m;
    }

    /**
     * 丝带：沿一串点（世界坐标，旧 → 新）铺一条面向镜头的带子，拖尾、刀光、轨迹用。半宽从尾部 0 渐变到头部 {@code width}，
     * uv = (沿带子 0 尾 →1 头, 横跨 0→1)，颜色的透明度也从尾到头渐变。原点是 {@code Vec3.ZERO}（点本来就是世界坐标）。
     */
    public static Mesh ribbon(List<Vec3> points, float width, Vec3 camera, int argb) {
        Mesh m = new Mesh();
        int n = points.size();
        if (n < 2) {
            return m;
        }
        Vec3[] left = new Vec3[n], right = new Vec3[n];
        for (int i = 0; i < n; i++) {
            Vec3 p = points.get(i);
            Vec3 dir = points.get(Math.min(n - 1, i + 1)).subtract(points.get(Math.max(0, i - 1)));
            Vec3 side = dir.cross(p.subtract(camera));
            side = side.lengthSqr() < 1.0E-10 ? Vec3.ZERO : side.normalize().scale(width * (i / (double) (n - 1)));
            left[i] = p.add(side);
            right[i] = p.subtract(side);
        }
        int baseA = argb >>> 24;
        for (int i = 0; i < n - 1; i++) {
            float u0 = i / (float) (n - 1), u1 = (i + 1) / (float) (n - 1);
            int c0 = ((int) (baseA * u0) << 24) | (argb & 0xFFFFFF), c1 = ((int) (baseA * u1) << 24) | (argb & 0xFFFFFF);
            m.vertex(left[i].x, left[i].y, left[i].z, u0, 0, c0);
            m.vertex(right[i].x, right[i].y, right[i].z, u0, 1, c0);
            m.vertex(right[i + 1].x, right[i + 1].y, right[i + 1].z, u1, 1, c1);
            m.vertex(left[i].x, left[i].y, left[i].z, u0, 0, c0);
            m.vertex(right[i + 1].x, right[i + 1].y, right[i + 1].z, u1, 1, c1);
            m.vertex(left[i + 1].x, left[i + 1].y, left[i + 1].z, u1, 0, c1);
        }
        return m;
    }
}
