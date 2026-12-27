package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 不是盒子的一块：一个芯子外面均匀长厚 {@code round}。一个点长厚是球，一段线是胶囊，一堆点是凸包。
 * 坐标以它的包围盒中心为原点。建好以后不变，几个物体、几个线程可以共用。
 */
public final class Form {
    public static final int MAX_POINTS = 64;
    /** 顶点，三个一组。 */
    public final float[] v;
    public final float round;
    /** 每个面 4 个数：朝外的法线，和它到原点的距离。点和线没有面。 */
    final float[] planes;
    /** 每个面的顶点，从外面看逆时针。 */
    final int[][] loops;
    /** 每条棱：两个顶点和方向编号。 */
    final int[] edges;
    /** 互不平行的棱方向。 */
    final float[] dirs;
    /** 包围盒的一半。 */
    public final float[] half = new float[3];
    public final double volume;
    /** 质心；绕质心的惯量（xx yy zz xy xz yz），按总质量 1 算。 */
    final double[] middle = new double[3], inertia = new double[6];

    /** Read-only snapshots for constructing block meshes and axis sweeps at registration. */
    public float[] facePlanes() { return planes.clone(); }
    public float[] edgeDirections() { return dirs.clone(); }

    public Form(double[] points, double round) {
        if (points.length == 0 || points.length % 3 != 0 || points.length > MAX_POINTS * 3 || !(round >= 0)) throw new IllegalArgumentException("Invalid solid: 1 to " + MAX_POINTS + " points");
        v = new float[points.length];
        for (int i = 0; i < v.length; i++) v[i] = (float) points[i];
        this.round = (float) round;
        for (int i = 0; i < v.length; i++) half[i % 3] = Math.max(half[i % 3], Math.abs(v[i]) + this.round);
        int n = v.length / 3;
        if (n <= 2) {
            if (!(round > 0)) throw new IllegalArgumentException("A point or a line needs a radius");
            planes = new float[0];
            loops = new int[0][];
            edges = n == 2 ? new int[]{0, 1, 0} : new int[0];
            double x = n == 2 ? points[3] - points[0] : 0, y = n == 2 ? points[4] - points[1] : 0, z = n == 2 ? points[5] - points[2] : 0, len = Math.sqrt(x * x + y * y + z * z);
            dirs = n == 2 ? new float[]{(float) (x / len), (float) (y / len), (float) (z / len)} : new float[0];
            double r = round, ball = 4 / 3.0 * Math.PI * r * r * r, tube = Math.PI * r * r * len;
            volume = ball + tube;
            for (int d = 0; d < 3; d++) middle[d] = n == 2 ? (points[d] + points[3 + d]) / 2 : points[d];
            // 沿线的和横着的惯量
            double mb = ball / volume, mt = tube / volume, along = mb * 0.4 * r * r + mt * 0.5 * r * r;
            double across = mt * (len * len / 12 + r * r / 4) + mb * (0.4 * r * r + len * len / 4 + 0.375 * len * r);
            double[] u = {len > 0 ? x / len : 0, len > 0 ? y / len : 1, len > 0 ? z / len : 0};
            for (int k = 0; k < 6; k++) {
                int a = k < 3 ? k : k == 5 ? 1 : 0, b = k < 3 ? k : k == 3 ? 1 : 2;
                inertia[k] = (a == b ? across : 0) + (along - across) * u[a] * u[b];
            }
            return;
        }
        if (round > 0) throw new IllegalArgumentException("Rounded hulls are not supported");
        List<float[]> found = new ArrayList<>();
        List<int[]> rings = new ArrayList<>();
        hull(points, found, rings);
        if (rings.size() < 4) throw new IllegalArgumentException("Points of a convex solid must not be flat");
        planes = new float[found.size() * 4];
        for (int i = 0; i < found.size(); i++) System.arraycopy(found.get(i), 0, planes, i * 4, 4);
        loops = rings.toArray(int[][]::new);
        List<int[]> es = new ArrayList<>();
        List<float[]> ds = new ArrayList<>();
        for (int[] ring : rings) for (int i = 0; i < ring.length; i++) {
            int a = ring[i], b = ring[(i + 1) % ring.length];
            if (a > b) continue;   // 另一面会从反方向走同一条
            float x = v[b * 3] - v[a * 3], y = v[b * 3 + 1] - v[a * 3 + 1], z = v[b * 3 + 2] - v[a * 3 + 2], l = 1 / (float) Math.sqrt(x * x + y * y + z * z);
            x *= l; y *= l; z *= l;
            int k = 0;
            while (k < ds.size() && Math.abs(ds.get(k)[0] * x + ds.get(k)[1] * y + ds.get(k)[2] * z) < 0.99995F) k++;
            if (k == ds.size()) ds.add(new float[]{x, y, z});
            es.add(new int[]{a, b, k});
        }
        edges = new int[es.size() * 3];
        for (int i = 0; i < es.size(); i++) System.arraycopy(es.get(i), 0, edges, i * 3, 3);
        dirs = new float[ds.size() * 3];
        for (int i = 0; i < ds.size(); i++) System.arraycopy(ds.get(i), 0, dirs, i * 3, 3);

        // 从原点切成四面体累加
        double vol = 0;
        double[] c = new double[3], m = new double[6];
        for (int[] ring : rings) for (int i = 2; i < ring.length; i++) {
            int a = ring[0] * 3, b = ring[i - 1] * 3, d = ring[i] * 3;
            double[] p = points;
            double det = p[a] * (p[b + 1] * p[d + 2] - p[b + 2] * p[d + 1]) - p[a + 1] * (p[b] * p[d + 2] - p[b + 2] * p[d]) + p[a + 2] * (p[b] * p[d + 1] - p[b + 1] * p[d]);
            vol += det / 6;
            for (int k = 0; k < 3; k++) c[k] += det / 24 * (p[a + k] + p[b + k] + p[d + k]);
            for (int k = 0; k < 6; k++) {
                int s = k < 3 ? k : k == 5 ? 1 : 0, t = k < 3 ? k : k == 3 ? 1 : 2;
                m[k] += det / 120 * ((p[a + s] + p[b + s] + p[d + s]) * (p[a + t] + p[b + t] + p[d + t]) + p[a + s] * p[a + t] + p[b + s] * p[b + t] + p[d + s] * p[d + t]);
            }
        }
        volume = vol;
        for (int k = 0; k < 3; k++) middle[k] = c[k] / vol;
        for (int k = 0; k < 6; k++) {
            int s = k < 3 ? k : k == 5 ? 1 : 0, t = k < 3 ? k : k == 3 ? 1 : 2;
            m[k] = m[k] / vol - middle[s] * middle[t];
        }
        inertia[0] = m[1] + m[2]; inertia[1] = m[0] + m[2]; inertia[2] = m[0] + m[1];
        inertia[3] = -m[3]; inertia[4] = -m[4]; inertia[5] = -m[5];
    }

    /** 每三个点定一个平面，其余的点全在一边就是一个面；同一平面上的点归成一圈。点最多 64 个，只在建的时候算一次。 */
    private static void hull(double[] p, List<float[]> planes, List<int[]> rings) {
        int n = p.length / 3;
        double size = 0;
        for (double x : p) size = Math.max(size, Math.abs(x));
        double eps = size * 2e-5;
        for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) next:for (int k = j + 1; k < n; k++) {
            double ax = p[j * 3] - p[i * 3], ay = p[j * 3 + 1] - p[i * 3 + 1], az = p[j * 3 + 2] - p[i * 3 + 2];
            double bx = p[k * 3] - p[i * 3], by = p[k * 3 + 1] - p[i * 3 + 1], bz = p[k * 3 + 2] - p[i * 3 + 2];
            double x = ay * bz - az * by, y = az * bx - ax * bz, z = ax * by - ay * bx, l = Math.sqrt(x * x + y * y + z * z);
            if (l < size * size * 1e-6) continue;
            x /= l; y /= l; z /= l;
            double d = x * p[i * 3] + y * p[i * 3 + 1] + z * p[i * 3 + 2];
            int side = 0;
            for (int q = 0; q < n; q++) {
                double s = x * p[q * 3] + y * p[q * 3 + 1] + z * p[q * 3 + 2] - d;
                if (Math.abs(s) <= eps) continue;
                int o = s > 0 ? 1 : -1;
                if (side == -o) continue next;
                side = o;
            }
            if (side == 0) return;   // 全在一个平面上
            if (side > 0) { x = -x; y = -y; z = -z; d = -d; }
            for (float[] f : planes) if (f[0] * x + f[1] * y + f[2] * z > 0.99999 && Math.abs(f[3] - d) <= eps * 2) continue next;
            int[] ring = ring(p, n, x, y, z, d, eps);
            if (ring.length < 3) continue;
            planes.add(new float[]{(float) x, (float) y, (float) z, (float) d});
            rings.add(ring);
        }
    }

    /** 平面上的点按角度排，去掉落在边上的。 */
    private static int[] ring(double[] p, int n, double x, double y, double z, double d, double eps) {
        List<Integer> on = new ArrayList<>();
        double cx = 0, cy = 0, cz = 0;
        for (int q = 0; q < n; q++) if (Math.abs(x * p[q * 3] + y * p[q * 3 + 1] + z * p[q * 3 + 2] - d) <= eps) {
            on.add(q);
            cx += p[q * 3]; cy += p[q * 3 + 1]; cz += p[q * 3 + 2];
        }
        cx /= on.size(); cy /= on.size(); cz /= on.size();
        double ux = Math.abs(x) < 0.6 ? 1 : 0, uy = ux == 0 ? 1 : 0, dot = ux * x + uy * y;
        ux -= dot * x; uy -= dot * y;
        double uz = -dot * z, l = Math.sqrt(ux * ux + uy * uy + uz * uz);
        ux /= l; uy /= l; uz /= l;
        double wx = y * uz - z * uy, wy = z * ux - x * uz, wz = x * uy - y * ux;
        double[] angle = new double[n];
        for (int q : on) {
            double a = p[q * 3] - cx, b = p[q * 3 + 1] - cy, c = p[q * 3 + 2] - cz;
            angle[q] = Math.atan2(a * wx + b * wy + c * wz, a * ux + b * uy + c * uz);
        }
        on.sort((a, b) -> Double.compare(angle[a], angle[b]));
        for (int i = 0; i < on.size() && on.size() > 2; ) {
            int a = on.get((i + on.size() - 1) % on.size()) * 3, b = on.get(i) * 3, c = on.get((i + 1) % on.size()) * 3;
            double e = p[b] - p[a], f = p[b + 1] - p[a + 1], g = p[b + 2] - p[a + 2], h = p[c] - p[b], j = p[c + 1] - p[b + 1], k = p[c + 2] - p[b + 2];
            double turn = x * (f * k - g * j) + y * (g * h - e * k) + z * (e * j - f * h);
            if (turn <= 1e-5 * Math.sqrt((e * e + f * f + g * g) * (h * h + j * j + k * k))) {
                on.remove(i);
                i = 0;
            } else i++;
        }
        return on.stream().mapToInt(q -> q).toArray();
    }

    /** 沿单位方向最远的投影。 */
    public double support(double x, double y, double z) {
        double best = -Double.MAX_VALUE;
        for (int i = 0; i < v.length; i += 3) best = Math.max(best, v[i] * x + v[i + 1] * y + v[i + 2] * z);
        return best + round;
    }

    /** Projection onto the closed solid. Caller supplies three doubles of scratch space. */
    public void nearest(double x,double y,double z,double[] out) {
        double bx=v[0], by=v[1], bz=v[2];
        double best=(x-bx)*(x-bx)+(y-by)*(y-by)+(z-bz)*(z-bz);
        boolean inside=planes.length!=0;
        for(int i=0;i<planes.length;i+=4) {
            double nx=planes[i],ny=planes[i+1],nz=planes[i+2];
            double d=nx*x+ny*y+nz*z-planes[i+3];
            if(d<=0) continue;
            inside=false;
            if(d*d>=best) continue;
            // Orthogonal projection falls on this polygon iff it is inside each directed edge.
            int[] ring=loops[i/4];
            boolean on=true;
            for(int j=0,k=ring.length-1;j<ring.length;k=j++) {
                int a=3*ring[k],b=3*ring[j];
                double ux=v[b]-v[a],uy=v[b+1]-v[a+1],uz=v[b+2]-v[a+2];
                double px=x-v[a],py=y-v[a+1],pz=z-v[a+2];
                if(nx*(uy*pz-uz*py)+ny*(uz*px-ux*pz)+nz*(ux*py-uy*px)<-1e-10) { on=false; break; }
            }
            if(on) { bx=x-d*nx; by=y-d*ny; bz=z-d*nz; best=d*d; break; }
        }
        if(!inside) for(int i=0;i<edges.length;i+=3) {
            int a=3*edges[i], b=3*edges[i+1];
            double ux=v[b]-v[a],uy=v[b+1]-v[a+1],uz=v[b+2]-v[a+2];
            double len=ux*ux+uy*uy+uz*uz;
            if(len==0) continue;
            double t=Math.clamp(((x-v[a])*ux+(y-v[a+1])*uy+(z-v[a+2])*uz)/len,0,1);
            double ax=v[a]+t*ux,ay=v[a+1]+t*uy,az=v[a+2]+t*uz;
            double d=(ax-x)*(ax-x)+(ay-y)*(ay-y)+(az-z)*(az-z);
            if(d<best) { best=d; bx=ax; by=ay; bz=az; }
        }
        if(inside || best<=round*round) { out[0]=x; out[1]=y; out[2]=z; return; }
        double k=round/Math.sqrt(best);
        out[0]=bx+(x-bx)*k; out[1]=by+(y-by)*k; out[2]=bz+(z-bz)*k;
    }

    public int faceCount() {
        return loops.length;
    }

    public float[] face(int i) {
        return Arrays.copyOfRange(planes, i * 4, i * 4 + 4);
    }

    public int[] loop(int i) {
        return loops[i];
    }

    public float[] directions() {
        return dirs;
    }

    /** 射线（{@code d} 是单位向量）碰到表面的距离，没有是 -1，起点在里面是 0；法线写进 {@code n}。 */
    public double ray(double ox, double oy, double oz, double dx, double dy, double dz, double max, double[] n) {
        if (loops.length > 0) {
            double in = 0, out = max;
            int face = -1;
            for (int i = 0; i < planes.length; i += 4) {
                double s = planes[i] * ox + planes[i + 1] * oy + planes[i + 2] * oz - planes[i + 3], c = planes[i] * dx + planes[i + 1] * dy + planes[i + 2] * dz;
                if (Math.abs(c) < 1e-12) {
                    if (s > 0) return -1;
                    continue;
                }
                double t = -s / c;
                if (c < 0) {
                    if (t > in) { in = t; face = i; }
                } else out = Math.min(out, t);
                if (in > out) return -1;
            }
            if (face < 0) { n[0] = -dx; n[1] = -dy; n[2] = -dz; }
            else for (int k = 0; k < 3; k++) n[k] = planes[face + k];
            return in;
        }
        double best = -1;
        int count = v.length / 3;
        for (int i = 0; i < count; i++) {
            double x = ox - v[i * 3], y = oy - v[i * 3 + 1], z = oz - v[i * 3 + 2], b = x * dx + y * dy + z * dz, c = x * x + y * y + z * z - round * round, q = b * b - c;
            if (c <= 0) { n[0] = -dx; n[1] = -dy; n[2] = -dz; return 0; }
            if (q < 0) continue;
            double t = -b - Math.sqrt(q);
            if (t < 0 || t > max || best >= 0 && t >= best) continue;
            best = t;
            n[0] = (x + dx * t) / round; n[1] = (y + dy * t) / round; n[2] = (z + dz * t) / round;
        }
        if (count == 1) return best;
        double ux = dirs[0], uy = dirs[1], uz = dirs[2], x = ox - v[0], y = oy - v[1], z = oz - v[2];
        double len = (v[3] - v[0]) * ux + (v[4] - v[1]) * uy + (v[5] - v[2]) * uz, pu = x * ux + y * uy + z * uz, du = dx * ux + dy * uy + dz * uz;
        double px = x - pu * ux, py = y - pu * uy, pz = z - pu * uz, qx = dx - du * ux, qy = dy - du * uy, qz = dz - du * uz;
        double a = qx * qx + qy * qy + qz * qz, b = px * qx + py * qy + pz * qz, c = px * px + py * py + pz * pz - round * round;
        if (c <= 0 && pu >= 0 && pu <= len) { n[0] = -dx; n[1] = -dy; n[2] = -dz; return 0; }
        double q = b * b - a * c;
        if (a < 1e-12 || q < 0) return best;
        double t = (-b - Math.sqrt(q)) / a, s = pu + du * t;
        if (t < 0 || t > max || s < 0 || s > len || best >= 0 && t >= best) return best;
        n[0] = (px + qx * t) / round; n[1] = (py + qy * t) / round; n[2] = (pz + qz * t) / round;
        return t;
    }
}
