import com.gaodynasty.gdynworld.internal.physics.solver.*;

/** 找铰链什么情况下会炸：长力臂、质量悬殊、初始乱转。 */
public final class HingeProbe {
    public static void main(String[] a) {
        for (double arm : new double[]{3, 10, 22}) for (double heavy : new double[]{1, 60}) {
            World w = new World();
            for (int x = -40; x < 40; x++) for (int z = -40; z < 40; z++) w.terrain.set(x, -1, z, true);
            int x = w.add(Shape.box(0.5, 0.3, 0.4, heavy), 0, 4, 0), y = w.add(Shape.box(0.1, 0.3, 0.4, 1), arm, 0.3, 0);
            w.setVelocity(x, 3, 0, 5, 3, 0, 5);
            w.hinge(x, y, 0, 4, 0, 0.3, 1, 0);
            Crew c = new Crew();
            float[] v = new float[6];
            double top = 0;
            for (int i = 0; i < 900; i++) {
                w.step(1 / 60F, c);
                for (int b : new int[]{x, y}) {
                    w.velocity(b, v);
                    for (float f : v) top = Math.max(top, Math.abs(f));
                }
            }
            System.out.printf("落地 臂 %.0f 重 %.0f：最高速 %.1f 休眠 %b%n", arm, heavy, top, w.asleep(x));
        }
        for (double arm : new double[]{0.5, 2, 5, 10}) for (double heavy : new double[]{1, 30}) for (double spin : new double[]{0, 10}) for (double tilt : new double[]{0, 0.4}) {
            World w = new World();
            int x = w.add(Shape.box(0.5, 0.3, 0.4, heavy), 0, 0, 0), y = w.add(Shape.box(0.1, 0.3, 0.4, 1), arm, 0, 0);
            w.setVelocity(x, 5, 0, 0, spin, spin, 0);
            w.setVelocity(y, 0, 0, 5, 0, spin, spin);
            w.hinge(x, y, 0, 0, 0, tilt, 1, 0);
            w.gravity = 0;
            Crew c = new Crew();
            float[] v = new float[6];
            double[] p = new double[3], q = new double[3];
            double top = 0, end = 0, far = 0;
            for (int i = 0; i < 600; i++) {
                w.step(1 / 60F, c);
                double e = 0;
                for (int b : new int[]{x, y}) {
                    w.velocity(b, v);
                    for (float f : v) e = Math.max(e, Math.abs(f));
                }
                top = Math.max(top, e);
                end = e;
                w.position(x, p);
                w.position(y, q);
                far = Math.max(far, Math.abs(Math.sqrt((p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1]) + (p[2] - q[2]) * (p[2] - q[2])) - arm));
            }
            System.out.printf("臂 %.1f 重 %.0f 初转 %.0f 斜 %.1f：最高速 %.1f 末了 %.1f 距离误差 %.4f%n", arm, heavy, spin, tilt, top, end, far);
        }
    }
}
