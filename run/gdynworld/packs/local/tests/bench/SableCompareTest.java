package bench;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/**
 * Lord Era 内置物理引擎 (builtin) 与 Sable (Rapier) 同场景公平性能对比。
 * 只使用双方都支持的原语：居中盒体 + 铰链，确保零特性差异干扰。
 */
public class SableCompareTest extends ScriptTest {

    private static String stats(double[] ms) {
        double[] a = ms.clone();
        Arrays.sort(a);
        double sum = 0;
        for (double v : a) sum += v;
        double avg = sum / a.length;
        double med = a[a.length / 2];
        double p95 = a[(int) Math.min(a.length - 1, a.length * 0.95)];
        double p99 = a[(int) Math.min(a.length - 1, a.length * 0.99)];
        double max = a[a.length - 1];
        return String.format("avg=%.2fms med=%.2fms p95=%.2fms p99=%.2fms max=%.2fms (n=%d)", avg, med, p95, p99, max, a.length);
    }

    /** 场景 1：50 / 150 / 300 个碰撞箱子在围栏里持续被搅动保持活跃碰撞。 */
    @Test(sizeX = 32, sizeZ = 32, timeout = 4000, values = {50, 150, 300})
    @Coroutine
    public void boxes(TestSite t, double count) {
        int n = (int) count;
        t.fill(-6, 0, -6, 6, 4, -6, Blocks.STONE.defaultBlockState());
        t.fill(-6, 0, 6, 6, 4, 6, Blocks.STONE.defaultBlockState());
        t.fill(-6, 0, -6, -6, 4, 6, Blocks.STONE.defaultBlockState());
        t.fill(6, 0, -6, 6, 4, 6, Blocks.STONE.defaultBlockState());
        List<RigidBody> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(Bodies.create(this, t.level(), Colliders.box(0.9, 0.9, 0.9))
                    .at(t.at(i % 6 - 2.5, 1.0 + (i / 36) * 1.05, (i / 6) % 6 - 2.5))
                    .mass(1.5).look(Blocks.BRICKS.defaultBlockState()).spawn());
        }
        sleep(60); // 落入围栏 + 预热
        Vec3 center = t.at(0, 1, 0);
        double[] ms = new double[250];
        for (int i = 0; i < ms.length; i++) {
            if (i % 15 == 0) {
                // 每 15 刻给箱子群施加切向微冲量保持持续碰撞翻滚（双后端完全一致）
                double dir = (i / 15) % 2 == 0 ? 1 : -1;
                for (int k = 0; k < list.size(); k += 3) {
                    RigidBody b = list.get(k);
                    if (!b.active()) continue;
                    Vec3 d = b.position().subtract(center);
                    b.push(new Vec3(-d.z * 0.6 * dir, 2.2, d.x * 0.6 * dir));
                }
            }
            long t0 = System.nanoTime();
            sleep(1);
            ms[i] = (System.nanoTime() - t0) / 1e6;
        }
        int awake = 0;
        for (RigidBody b : list) if (b.active() && !b.asleep()) awake++;
        t.note("backend", Bodies.backend(t.level()));
        t.note("boxes_" + n, stats(ms) + ", awake=" + awake + "/" + list.size());
        for (RigidBody b : list) b.close();
        sleep(5);
    }

    /** 场景 2：20 层叠箱高塔稳定性与求解耗时。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 3000)
    @Coroutine
    public void tower(TestSite t) {
        int layers = 20;
        List<RigidBody> list = new ArrayList<>(layers);
        for (int i = 0; i < layers; i++) {
            list.add(Bodies.create(this, t.level(), Colliders.box(1.2, 1.0, 1.2))
                    .at(t.at(0, 0.55 + i * 1.02, 0)).mass(2).look(Blocks.STONE_BRICKS.defaultBlockState()).spawn());
        }
        sleep(60);
        double[] ms = new double[200];
        for (int i = 0; i < ms.length; i++) {
            long t0 = System.nanoTime();
            sleep(1);
            ms[i] = (System.nanoTime() - t0) / 1e6;
        }
        RigidBody top = list.get(layers - 1);
        double topY = top.position().y - t.at(0, 0, 0).y;
        double drift = Math.hypot(top.position().x - t.at(0, 0, 0).x, top.position().z - t.at(0, 0, 0).z);
        t.note("backend", Bodies.backend(t.level()));
        t.note("tower_20", stats(ms) + String.format(", topY=%.2f (ideal ~19.5), drift=%.2f", topY, drift));
        for (RigidBody b : list) b.close();
        sleep(5);
    }

    /** 场景 3：30 条 4 节体对体铰链链条（120 个刚体 + 90 个铰链）持续翻滚摆动。 */
    @Test(sizeX = 48, sizeZ = 48, timeout = 4000)
    @Coroutine
    public void chains(TestSite t) {
        int chains = 30, links = 4;
        List<RigidBody> list = new ArrayList<>(chains * links);
        for (int c = 0; c < chains; c++) {
            double x = (c % 6) * 4.5 - 11.25;
            double z = (c / 6) * 4.5 - 9.0;
            RigidBody prev = null;
            for (int l = 0; l < links; l++) {
                double y = 10 - l * 1.5;
                RigidBody cur = Bodies.create(this, t.level(), Colliders.box(0.5, 1.3, 0.5))
                        .at(t.at(x, y, z)).mass(l == 0 ? 40 : 1.2).look(Blocks.COPPER_BLOCK.defaultBlockState()).spawn();
                if (prev != null) Joints.hinge(this, cur, prev, t.at(x, y + 0.7, z), new Vec3(0, 0, 1));
                list.add(cur);
                prev = cur;
            }
        }
        sleep(40);
        double[] ms = new double[240];
        for (int i = 0; i < ms.length; i++) {
            if (i % 30 == 0) {
                for (int c = 0; c < chains; c++) {
                    RigidBody tail = list.get(c * links + links - 1);
                    if (tail.active()) tail.push(new Vec3((i / 30 % 2 == 0 ? 6 : -6), 4, 0));
                }
            }
            long t0 = System.nanoTime();
            sleep(1);
            ms[i] = (System.nanoTime() - t0) / 1e6;
        }
        t.note("backend", Bodies.backend(t.level()));
        t.note("chains_30x4", stats(ms));
        for (RigidBody b : list) b.close();
        sleep(5);
    }

    /** 场景 4：200 个刚体分波高空砸落地面（宽相 + 窄相 + 大量撞击爆发）。 */
    @Test(sizeX = 36, sizeZ = 36, timeout = 4000)
    @Coroutine
    public void rain(TestSite t) {
        List<RigidBody> list = new ArrayList<>(200);
        double[] ms = new double[260];
        for (int i = 0; i < 260; i++) {
            if (i < 100 && i % 2 == 0) {
                for (int k = 0; k < 4; k++) {
                    int idx = list.size();
                    double x = ((idx * 37) % 16) - 8;
                    double z = ((idx * 53) % 16) - 8;
                    list.add(Bodies.create(this, t.level(), Colliders.box(0.85, 0.85, 0.85))
                            .at(t.at(x, 14 + (k * 1.5), z)).mass(1.5).velocity(new Vec3(0, -10, 0), Vec3.ZERO)
                            .look(Blocks.OAK_PLANKS.defaultBlockState()).spawn());
                }
            }
            long t0 = System.nanoTime();
            sleep(1);
            ms[i] = (System.nanoTime() - t0) / 1e6;
        }
        t.note("backend", Bodies.backend(t.level()));
        t.note("rain_200", stats(ms) + ", spawned=" + list.size());
        for (RigidBody b : list) b.close();
        sleep(5);
    }
}
