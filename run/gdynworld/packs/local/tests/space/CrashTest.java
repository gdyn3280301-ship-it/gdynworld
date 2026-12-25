package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Shots;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 撞碎、打穿、擦边弹开。 */
public class CrashTest extends ScriptTest {
    void rules() {
        for (var r : List.of(PhysicsRule.IMPACT, PhysicsRule.DAMAGE, PhysicsRule.TERRAIN, PhysicsRule.RICOCHET)) own(r.force(this, true));
    }

    static Map<BlockPos, BlockState> box(int x, int y, int z, Block b) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int i = 0; i < x; i++) for (int j = 0; j < y; j++) for (int k = 0; k < z; k++) m.put(new BlockPos(i, j, k), b.defaultBlockState());
        return m;
    }

    /** 慢慢碰没事，快了撞穿砖墙，黑曜石撞不动。 */
    @Test(sizeX = 16, sizeZ = 48, values = {3, 30, 31})
    @Coroutine
    public void wall(TestSite t, double way) {
        rules();
        Block of = way == 31 ? Blocks.OBSIDIAN : Blocks.BRICKS;
        t.fill(-6, 0, 6, 6, 8, 6, of.defaultBlockState());
        RigidBody ram = Bodies.create(this, t.level()).blocks(BreakTest.CORNER, box(2, 2, 4, Blocks.IRON_BLOCK)).at(t.at(0, 3, -6)).gravityScale(0).strength(0).velocity(new Vec3(0, 0, way), Vec3.ZERO).spawn();
        for (int i = 0; i < 60; i++) {
            sleep(1);
        }
        int holes = 0;
        for (int x = -6; x <= 6; x++) for (int y = 0; y <= 8; y++) if (t.level().getBlockState(t.block(x, y, 6)).isAir()) holes++;
        t.shot("after", t.at(-9, 6, -3), t.at(0, 4, 6));
        t.note("holes", holes + ", at " + t.local(ram.position()) + ", v " + ram.velocity());
        if (way == 30) {
            t.expect("holes", holes).between(3, 30);
            t.expect("went through", t.local(ram.position()).z).above(9);
        } else {
            t.expect("wall stands", holes).is(0);
            t.expect("stopped", t.local(ram.position()).z).below(6);
        }
    }

    /** 没开「撞坏地图」：重东西砸下来地上留裂纹，一格也不碎；顺便记下最慢的一刻。 */
    @Test(sizeX = 32, sizeZ = 32, values = {0, 1})
    @Coroutine
    public void ground(TestSite t, double broken) {
        rules();
        own(PhysicsRule.TERRAIN.force(this, broken > 0));
        t.fill(-8, 0, -8, 8, 2, 8, Blocks.STONE.defaultBlockState());
        RigidBody b = Bodies.create(this, t.level()).blocks(BreakTest.CORNER, box(9, 3, 9, Blocks.OAK_PLANKS)).at(t.at(-4, 9, -4)).velocity(new Vec3(0, -25, 0), Vec3.ZERO).spawn();
        double slow = 0;
        if (t.eye() != null) {
            t.shot("before", t.at(-9, 9, -9), t.at(0, 2, 0));
            Frames.start();
        }
        for (int i = 0; i < 60; i++) {
            long from = System.nanoTime();
            sleep(1);
            slow = Math.max(slow, (System.nanoTime() - from) / 1e6);
        }
        int cracks = 0, holes = 0;
        for (int x = -8; x <= 8; x++) for (int y = 0; y <= 2; y++) for (int z = -8; z <= 8; z++) {
            BlockPos p = t.block(x, y, z);
            if (t.level().getBlockState(p).isAir()) holes++;
            else if (Damages.get(t.level(), p) > 0.04) cracks++;
        }
        if (t.eye() != null) t.note("frames", Frames.stop());
        t.shot("after", t.at(-9, 9, -9), t.at(0, 2, 0));
        t.note("ground", cracks + " cracked, " + holes + " holes, ship " + size(b) + " of 243, slowest tick " + Math.round(slow) + " ms");
        if (broken == 0) t.expect("cracks", cracks).above(3);
        if (broken == 0) t.expect("holes", holes).is(0);
    }

    /** 真客户端里：撞的那一下最慢的几帧，和当时主线程在干什么。 */
    static final class Frames {
        private static volatile boolean on;
        private static final List<String> SLOW = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        static void start() {
            SLOW.clear();
            on = true;
            var mc = net.minecraft.client.Minecraft.getInstance();
            Thread main = Thread.getAllStackTraces().keySet().stream().filter(x -> x.getName().equals("Render thread")).findFirst().orElseThrow();
            Thread.ofPlatform().daemon().start(() -> {
                long seen = mc.getFrameTimeNs(), from = System.nanoTime(), begin = from;
                int frames = 0;
                while (on) {
                    long now = System.nanoTime(), f = mc.getFrameTimeNs();
                    if (f != seen) {
                        frames++;
                        if (now - from > 40e6) SLOW.add("= " + (now - from) / 1000000 + " ms, at " + (now - begin) / 1000000);
                        seen = f;
                        from = now;
                    } else if (now - from > 30e6) {
                        var b = new StringBuilder();
                        int n = 0;
                        for (var e : main.getStackTrace()) if (n < 9) {
                            b.append(e.getClassName().replaceAll(".*[.]", "")).append('.').append(e.getMethodName()).append(':').append(e.getLineNumber()).append(" < ");
                            n++;
                        }
                        SLOW.add(b.toString());
                    }
                    try {
                        Thread.sleep(4);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                SLOW.add(frames + " frames");
            });
        }

        static String stop() {
            on = false;
            try {
                Thread.sleep(30);
            } catch (InterruptedException e) {
                return "";
            }
            return String.join("\n      ", List.copyOf(SLOW));
        }
    }

    static int size(RigidBody b) {
        return b.active() ? b.pieces().stream().mapToInt(p -> p.size()).sum() : 0;
    }

    /** 两艘船对撞。 */
    @Test(sizeX = 64, sizeZ = 32, values = {6, 25, 40})
    @Coroutine
    public void ships(TestSite t, double speed) {
        rules();
        RigidBody[] two = new RigidBody[2];
        for (int i = 0; i < 2; i++) two[i] = Bodies.create(this, t.level()).blocks(BreakTest.CORNER, box(9, 3, 3, i == 0 ? Blocks.OAK_PLANKS : Blocks.STONE_BRICKS))
                .at(t.at(i == 0 ? -20 : 12, 8, i * 0.4)).gravityScale(0.3).velocity(new Vec3(i == 0 ? speed : -speed, 0, 0), Vec3.ZERO).keep("test:crash").spawn();
        int bodies = Bodies.near(t.level(), t.at(0, 8, 0), 60).size();
        double worst = 0;
        for (int i = 0; i < 60; i++) {
            sleep(1);
            if (i % 6 == 0 && speed > 10) t.shot("s" + i, t.at(0, 12, -18), t.at(0, 6, 0));
            for (RigidBody b : Bodies.near(t.level(), t.at(0, 8, 0), 60)) worst = Math.max(worst, b.velocity().length());
        }
        int left = size(two[0]) + size(two[1]), now = Bodies.near(t.level(), t.at(0, 8, 0), 60).size();
        t.note("left", left + " of 162, bodies " + bodies + " -> " + now);
        t.expect("nothing speeds up", worst).below(speed * 1.7 + 10);
        if (speed < 10) t.expect("a bump breaks little", left).above(140);
        else {
            t.expect("wrecked", left).below(140);
            t.expect("few wrecks", now).below(20);
        }
    }

    @Test(sizeX = 16, sizeZ = 32)
    @Coroutine
    public void bullets(TestSite t) {
        rules();
        t.fill(-3, 0, 4, 3, 4, 4, Blocks.OAK_PLANKS.defaultBlockState());
        t.fill(-3, 0, 6, 3, 4, 6, Blocks.OBSIDIAN.defaultBlockState());
        var f = Shots.fly(t.level(), t.at(0.5, 2.5, -4), new Vec3(0, 0, 200), 0.01, 0.05, 40, null);
        t.note("marks", f.marks());
        t.expect("through the planks", f.marks().get(0).what() == Shots.What.PIERCED);
        t.expect("stopped by obsidian", f.stopped() && f.marks().get(1).what() == Shots.What.STOPPED);
        t.expect("left a hole", Damages.get(t.level(), f.marks().get(0).pos())).between(0.05, 0.5);
        var ball = Shots.fly(t.level(), t.at(2.5, 2.5, -4), new Vec3(0, 0, 60), 2, 0.4, 40, null);
        t.expect("a cannonball breaks it", t.level().getBlockState(ball.marks().get(0).pos()).isAir());
        // 船上的：打穿一层，推一把
        RigidBody hull = Bodies.create(this, t.level()).blocks(BreakTest.CORNER, box(3, 3, 1, Blocks.OAK_PLANKS)).at(t.at(0, 8, 2)).gravityScale(0).strength(0).spawn();
        sleep(2);
        var g = Shots.fly(t.level(), t.at(1, 9, -4), new Vec3(0, 0, 200), 0.05, 0.05, 20, null);
        t.expect("through the hull", g.marks().size() == 1 && g.marks().get(0).what() == Shots.What.PIERCED);
        sleep(3);
        t.expect("nudged", hull.velocity().z).above(0.0005);
        t.fill(-3, 0, -10, 3, 0, 3, Blocks.STONE.defaultBlockState());
        var low = Shots.fly(t.level(), t.at(-2.5, 2, -8), new Vec3(0, -30, 150), 0.01, 0.05, 10.5, null);
        t.note("low", low.marks());
        t.expect("skips off stone", low.marks().get(0).what() == Shots.What.BOUNCED && low.velocity().y > 0);
    }

    /** 原版的箭擦着石头地面弹起来。 */
    @Test(sizeX = 16, sizeZ = 48)
    @Coroutine
    public void arrow(TestSite t) {
        rules();
        sleep(2);
        t.fill(-3, -1, -12, 3, 0, 12, Blocks.STONE.defaultBlockState());
        var a = EntityType.ARROW.create(t.level());
        Vec3 from = t.at(0.5, 1.6, -8);
        a.setPos(from.x, from.y, from.z);
        a.setDeltaMovement(0, -0.4, 2.5);
        t.level().addFreshEntity(a);
        double high = -9;
        for (int i = 0; i < 12; i++) {
            sleep(1);
            if (i > 3) high = Math.max(high, a.getDeltaMovement().y);
        }
        t.expect("still flying far", t.local(a.position()).z).above(4);
    }
}
