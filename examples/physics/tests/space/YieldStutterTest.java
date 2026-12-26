package space;

import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 中低速与高速撞击栅栏、农田、原木、泥土、木板的顿挫/CCD 专项诊断测试。 */
public class YieldStutterTest extends ScriptTest {
    private static final String CAR = "lordera_creation:physics/machines/DemoCar";

    private static long sweptCount(ServerLevel level) {
        try {
            Object backend = Backends.of(level);
            Field wf = backend.getClass().getDeclaredField("WORLDS");
            wf.setAccessible(true);
            Map<?, ?> worlds = (Map<?, ?>) wf.get(null);
            Object bw = worlds.get(level);
            if (bw == null) return -1;
            Field sf = bw.getClass().getDeclaredField("solver");
            sf.setAccessible(true);
            Object solver = sf.get(bw);
            Field sw = solver.getClass().getField("swept");
            return sw.getLong(solver);
        } catch (Throwable e) {
            return -2;
        }
    }

    private static int syncIdOf(RigidBody body) {
        try {
            var m = body.getClass().getMethod("syncId");
            return (int) m.invoke(body);
        } catch (Throwable e) {
            try {
                Field f = body.getClass().getSuperclass().getDeclaredField("syncId");
                f.setAccessible(true);
                return f.getInt(body);
            } catch (Throwable ex) {
                return -1;
            }
        }
    }

    private static final class RenderProbe {
        private volatile boolean on;
        private final List<String> events = Collections.synchronizedList(new ArrayList<>());
        private volatile int frames, reversals, stalls;
        private volatile double maxDtMs, minDz = 1e9, maxDz = -1e9;

        void start(int syncId) {
            on = true;
            var mc = net.minecraft.client.Minecraft.getInstance();
            Thread.ofPlatform().daemon().start(() -> {
                long seen = mc.getFrameTimeNs(), lastNs = System.nanoTime();
                double prevZ = Double.NaN, prevDz = Double.NaN;
                while (on) {
                    long f = mc.getFrameTimeNs();
                    if (f != seen) {
                        long now = System.nanoTime();
                        double dtMs = (now - lastNs) / 1e6;
                        seen = f;
                        lastNs = now;
                        frames++;
                        if (dtMs > maxDtMs) maxDtMs = dtMs;
                        float partial = mc.getTimer().getGameTimeDeltaPartialTick(true);
                        var pose = com.gaodynasty.gdynworld.internal.client.physics.ClientBodies.shown(syncId, partial);
                        if (pose != null) {
                            double z = pose.position().z;
                            if (!Double.isNaN(prevZ)) {
                                double dz = z - prevZ;
                                if (dz < minDz) minDz = dz;
                                if (dz > maxDz) maxDz = dz;
                                if (dz < -1e-4) {
                                    reversals++;
                                    if (events.size() < 20)
                                        events.add(String.format("REV f=%d dt=%.1fms dz=%.4f", frames, dtMs, dz));
                                } else if (!Double.isNaN(prevDz) && prevDz > 0.02 && dz < prevDz * 0.25) {
                                    stalls++;
                                    if (events.size() < 20)
                                        events.add(String.format("STALL f=%d dt=%.1fms prevDz=%.4f dz=%.4f", frames, dtMs, prevDz, dz));
                                }
                                prevDz = dz;
                            }
                            prevZ = z;
                        }
                    }
                    try { Thread.sleep(1); } catch (InterruptedException e) { return; }
                }
            });
        }

        String stop() {
            on = false;
            try { Thread.sleep(20); } catch (InterruptedException ignored) {}
            return String.format("frames=%d maxDt=%.1fms rev=%d stall=%d dz=[%.4f..%.4f] %s",
                    frames, maxDtMs, reversals, stalls, minDz, maxDz, events);
        }
    }

    /**
     * code = kind * 100 + speed:
     * 1xx = DemoCar vs OAK_FENCE, 2xx = DemoCar vs FARMLAND, 3xx = DemoCar vs OAK_LOG,
     * 6xx = ThinCar(thin=0.35) vs OAK_FENCE, 7xx = ThinCar vs FARMLAND, 8xx = ThinCar vs OAK_LOG
     */
    @Test(sizeX = 16, sizeZ = 64, values = {115, 215, 315, 610, 615, 625, 710, 715, 725, 815})
    @Coroutine
    public void hit(TestSite t, double code) {
        for (var r : List.of(PhysicsRule.IMPACT, PhysicsRule.DAMAGE, PhysicsRule.TERRAIN, PhysicsRule.RICOCHET))
            own(r.force(this, true));

        int kind = ((int) Math.round(code)) / 100;
        double speed = ((int) Math.round(code)) % 100;
        boolean thinCar = kind >= 6;
        int matKind = thinCar ? kind - 5 : kind;
        String label;
        Block block;
        int[] zRows;
        int yTop;
        switch (matKind) {
            case 1 -> { label = (thinCar ? "THIN_" : "CAR_") + "OAK_FENCE"; block = Blocks.OAK_FENCE; zRows = new int[]{2, 4, 6, 8, 10}; yTop = 1; }
            case 2 -> { label = (thinCar ? "THIN_" : "CAR_") + "FARMLAND"; block = Blocks.FARMLAND; zRows = new int[]{2, 3, 4, 5, 6}; yTop = 0; }
            default -> { label = (thinCar ? "THIN_" : "CAR_") + "OAK_LOG"; block = Blocks.OAK_LOG; zRows = new int[]{2, 5, 8}; yTop = 2; }
        }

        List<BlockPos> targets = new ArrayList<>();
        for (int z : zRows) {
            for (int x = -3; x <= 3; x++) {
                for (int y = 0; y <= yTop; y++) {
                    BlockPos p = t.block(x, y, z);
                    t.set(x, y, z, block.defaultBlockState());
                    targets.add(p);
                }
            }
        }

        RigidBody car;
        if (thinCar) {
            var shape = com.gaodynasty.gdynworld.api.physics.Colliders.box(1.8, 0.35, 3.2);
            car = com.gaodynasty.gdynworld.api.physics.Bodies.create(this, t.level(), shape)
                    .at(t.at(0, 0.45, -12)).mass(1800).gravityScale(0.2).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
            sleep(5);
        } else {
            car = t.machine(CAR, 0, 0.9, -12);
            sleep(15);
        }
        car.velocity(new Vec3(0, 0, speed), Vec3.ZERO);

        RenderProbe probe = null;
        if (t.eye() != null) {
            int sid = syncIdOf(car);
            if (sid > 0) {
                probe = new RenderProbe();
                probe.start(sid);
            }
        }

        long swept0 = sweptCount(t.level());
        long prevSwept = swept0;
        double prevZ = t.local(car.position()).z;
        int ticks = (int) Math.min(60, Math.max(25, Math.ceil(30.0 / Math.max(5.0, speed) * 20)));
        int sweptTicks = 0, stallTicks = 0, reverseTicks = 0;
        double minDz = 1e9, maxVzDrop = 0;
        double prevVz = speed;
        StringBuilder trace = new StringBuilder();

        for (int i = 0; i < ticks; i++) {
            if (car.velocity().z < speed && car.velocity().z > 1) {
                car.push(new Vec3(0, 0, car.mass() * 0.25));
            }
            sleep(1);
            double z = t.local(car.position()).z;
            double dz = z - prevZ;
            double vz = car.velocity().z;
            long sw = sweptCount(t.level());
            long dsw = sw - prevSwept;
            int broken = 0;
            for (BlockPos p : targets) if (t.level().getBlockState(p).isAir()) broken++;

            if (dsw > 0) sweptTicks++;
            if (z > -4 && z < zRows[zRows.length - 1] + 2) {
                if (dz < minDz) minDz = dz;
                if (dz < -1e-4) reverseTicks++;
                if (vz > 3.0 && dz < (vz * 0.05) * 0.45) stallTicks++;
                if (prevVz - vz > maxVzDrop) maxVzDrop = prevVz - vz;
                trace.append(String.format("t%d:z=%.2f,dz=%.2f,vz=%.1f,sw=%d,br=%d; ", i, z, dz, vz, dsw, broken));
            }
            prevZ = z;
            prevVz = vz;
            prevSwept = sw;
        }

        long totalSwept = sweptCount(t.level()) - swept0;
        int finalBroken = 0;
        for (BlockPos p : targets) if (t.level().getBlockState(p).isAir()) finalBroken++;

        t.note("summary", String.format("%s@%.0fm/s: broken=%d/%d finalZ=%.2f finalVz=%.1f totalSwept=%d sweptTicks=%d stallTicks=%d revTicks=%d minDz=%.3f maxVzDrop=%.2f",
                label, speed, finalBroken, targets.size(), t.local(car.position()).z, car.velocity().z,
                totalSwept, sweptTicks, stallTicks, reverseTicks, minDz, maxVzDrop));
        t.note("trace", trace.toString());
        if (probe != null) t.note("render", probe.stop());
        car.close();
    }
}
