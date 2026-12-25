package render;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Decor;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.SoftBody;
import com.gaodynasty.gdynworld.api.physics.Softs;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Vfx;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 渲染验收的固定场景：船、车、软体、碎块、特效，只在 --view 时有客户端。 */
public class RenderTest extends ScriptTest {
    static BlockState s(Block b) {
        return b.defaultBlockState();
    }

    static Map<BlockPos, BlockState> ship() {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = -3; x <= 3; x++) for (int z = -5; z <= 5; z++) m.put(new BlockPos(x, 0, z), s(Blocks.OAK_PLANKS));
        for (int z = -5; z <= 5; z++) for (int x = -3; x <= 3; x += 6) m.put(new BlockPos(x, 1, z), s(z % 2 == 0 ? Blocks.WHITE_CONCRETE : Blocks.GLASS));
        for (int y = 1; y <= 5; y++) m.put(new BlockPos(0, y, 0), s(Blocks.SPRUCE_LOG));
        for (int x = -2; x <= 2; x++) for (int y = 3; y <= 5; y++) if (x != 0) m.put(new BlockPos(x, y, 0), s(Blocks.RED_WOOL));
        m.put(new BlockPos(1, 1, 3), s(Blocks.CHEST));
        m.put(new BlockPos(-1, 1, 3), s(Blocks.LANTERN).setValue(LanternBlock.HANGING, false));
        m.put(new BlockPos(1, 1, -4), s(Blocks.OAK_LEAVES).setValue(LeavesBlock.PERSISTENT, true));
        m.put(new BlockPos(-1, 1, -4), s(Blocks.SEA_LANTERN));
        return m;
    }

    void tree(TestSite t, int x, int z) {
        t.fill(x - 2, 3, z - 2, x + 2, 4, z + 2, s(Blocks.OAK_LEAVES).setValue(LeavesBlock.PERSISTENT, true));
        t.fill(x - 1, 5, z - 1, x + 1, 6, z + 1, s(Blocks.OAK_LEAVES).setValue(LeavesBlock.PERSISTENT, true));
        t.fill(x, 0, z, x, 4, z, s(Blocks.OAK_LOG));
    }

    public record Scene(RigidBody ship, RigidBody box, LivingEntity mob) {}

    public Scene build(TestSite t, boolean decor) {
        t.fill(-24, -1, -24, 24, -1, 24, s(Blocks.GRASS_BLOCK));
        for (int i = 0; i < 90; i++) {
            int x = i * 37 % 47 - 23, z = i * 53 % 45 - 22;
            t.set(x, 0, z, s(i % 9 == 0 ? Blocks.POPPY : Blocks.SHORT_GRASS));
        }
        // 水池：底下铺石头和萤石，能看出隔着水的亮度
        t.fill(8, -4, -6, 20, -1, 8, s(Blocks.STONE));
        t.fill(9, -3, -5, 19, -1, 7, s(Blocks.WATER));
        t.set(12, -4, 0, s(Blocks.GLOWSTONE));
        // 玻璃棚：旁边是同样的砖，隔着玻璃和直接看应该一样亮
        t.fill(-20, 0, -12, -12, 3, -12, s(Blocks.STONE_BRICKS));
        t.fill(-20, 0, -8, -16, 3, -8, s(Blocks.GLASS));
        t.fill(-20, 4, -12, -12, 4, -8, s(Blocks.STONE_BRICKS));
        t.set(-14, 0, -11, s(Blocks.TORCH));
        tree(t, -16, 6);
        tree(t, -10, 14);
        tree(t, 2, 17);
        t.fill(-4, 0, -16, -4, 4, -16, s(Blocks.WHITE_CONCRETE));
        t.fill(-2, 0, -16, -2, 4, -16, s(Blocks.IRON_BLOCK));
        RigidBody ship = Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), ship())
                .at(t.at(0, 5, 0)).rotation(new Quaterniond().rotateY(0.5).rotateZ(0.25)).gravityScale(0).strength(0).spawn();
        RigidBody box = Bodies.create(this, t.level(), Colliders.box(1.5, 1.5, 1.5)).at(t.at(-7, 2.4, -4)).rotation(new Quaterniond().rotateXYZ(0.5, 0.4, 0.2))
                .gravityScale(0).look(s(Blocks.BRICKS)).spawn();
        Bodies.create(this, t.level(), Colliders.sphere(0.8)).at(t.at(-7, 2.2, -8)).gravityScale(0).look(s(Blocks.GOLD_BLOCK)).spawn();
        SoftBody flag = Softs.cloth(this, t.level(), 4, 3).at(t.at(5.5, 3, -10)).look(s(Blocks.LIGHT_BLUE_WOOL)).spawn();
        t.machine("local:demo/machines/DemoCar", -8, 0.9, 1);
        LivingEntity mob = t.spawn(EntityType.IRON_GOLEM, 5, 0, -13);
        ((net.minecraft.world.entity.Mob) mob).setNoAi(true);
        t.npc(2, 0, -13);
        if (decor && t.eye() != null) for (int i = 0; i < 40; i++)
            Decor.block(s(i % 2 == 0 ? Blocks.BRICKS : Blocks.OAK_PLANKS)).size(0.5).pile().life(2000).velocity(new Vec3(0, 0, 0), new Vec3(i % 3, 1, i % 4)).spawn(t.level(), t.at(i % 6 * 0.7 + 4, 1 + i / 6 * 0.8, 9 + i % 5 * 0.7));
        return new Scene(ship, box, mob);
    }

    /** 连画几秒，每帧多久。窗口是藏着的，只用来前后比。 */
    public static double[] frames(double seconds) {
        var mc = Minecraft.getInstance();
        double[] out = new double[20000];
        int[] n = {0};
        long[] last = {0};
        Consumer<RenderFrameEvent.Post> on = e -> {
            long now = System.nanoTime();
            if (last[0] != 0 && n[0] < out.length) out[n[0]++] = (now - last[0]) / 1e6;
            last[0] = now;
        };
        mc.submit(() -> {
            mc.getWindow().setFramerateLimit(1000);
            NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, on);
        }).join();
        try {
            Thread.sleep((long) (seconds * 1000));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        mc.submit(() -> {
            NeoForge.EVENT_BUS.unregister(on);
            mc.getWindow().setFramerateLimit(30);
        }).join();
        return Arrays.stream(out, 1, Math.max(2, n[0])).sorted().toArray();
    }

    public static void time(TestSite t, String name, double seconds) {
        double[] f = frames(seconds);
        t.note(name, String.format("%.2f ms, mean %.2f, p99 %.2f, worst %.1f", f[f.length / 2], Arrays.stream(f).average().orElse(0), f[(int) (f.length * 0.99)], f[f.length - 1]));
    }

    /** 白天、黄昏、夜里各看一圈。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 4000, values = {6000, 1500, 18000})
    @Coroutine
    public void scene(TestSite t, double time) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);   // 上次中途退出时可能还开着
        t.level().setDayTime((long) time);
        Scene s = build(t, true);
        sleep(60);
        t.shot("wide", t.at(-16, 13, -25), t.at(0, 2, 0));
        t.shot("ship", t.at(-9, 8, -9), t.at(0, 5, 0));
        t.shot("water", t.at(5, 4, -9), t.at(14, -2, 2));
        t.shot("glass", t.at(-13, 2.5, -2), t.at(-16, 1, -11));
        t.shot("far", t.at(-28, 3, 24), t.at(4, 4, -4));
        Vec3 c = t.at(-3, 1.2, -13);
        Vfx.magicCircle(t.level(), c.add(0, -1.1, 0), 3, 8, 0xFF66CCFF);
        Vfx.beam(t.level(), c.add(-4, 0, 0), c.add(5, 1, 1), 8, 0xFFFF7744);
        sleep(8);
        t.shot("effects", t.at(-9, 5, -21), c);
        s.ship.velocity(Vec3.ZERO, new Vec3(0, 0, 1.2));
        sleep(50);
        t.shot("ship turned", t.at(-9, 8, -9), t.at(0, 5, 0));
    }

    /** 一样的场景反复画，量每帧耗时。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 4000)
    @Coroutine
    public void speed(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);   // 上次中途退出时可能还开着
        t.level().setDayTime(3000);
        t.note("gpu", Minecraft.getInstance().submit(() -> com.mojang.blaze3d.platform.GlUtil.getRenderer()).join());
        build(t, false);
        sleep(60);
        t.shot("view", t.at(-16, 13, -25), t.at(0, 2, 0));
        time(t, "scene", 3);
        List<RigidBody> all = new ArrayList<>();
        for (int i = 0; i < 12; i++) all.add(Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), ship())
                .at(t.at(i % 4 * 10 - 15, 12 + i / 4 * 7, 6)).gravityScale(0).strength(0).spawn());
        sleep(40);
        time(t, "+ 12 ships", 3);
        for (RigidBody b : all) b.velocity(new Vec3(0.2, 0, 0), new Vec3(0, 0.3, 0));
        sleep(5);
        time(t, "+ 12 turning ships", 3);
        for (RigidBody b : all) b.close();
        all.clear();
        for (int i = 0; i < 500; i++) all.add(Bodies.create(this, t.level(), Colliders.box(0.6, 0.6, 0.6)).at(t.at(i % 25 * 0.9 - 11, 4 + i / 25 * 0.7, -6)).gravityScale(0).look(s(Blocks.BRICKS)).spawn());
        sleep(40);
        t.shot("crowd", t.at(-16, 13, -25), t.at(0, 8, 0));
        time(t, "+ 500 boxes", 3);
        for (RigidBody b : all) b.close();
        // 一艘空心大船，方块混着放，量重建和转起来的开销
        Map<BlockPos, BlockState> hull = new HashMap<>();
        for (int x = -10; x <= 10; x++) for (int y = 0; y <= 14; y++) for (int z = -22; z <= 22; z++)
            if (Math.abs(x) == 10 || y % 7 == 0 || Math.abs(z) == 22) hull.put(new BlockPos(x, y, z), s((x + y + z & 3) == 0 ? Blocks.GLASS : (x + z & 1) == 0 ? Blocks.OAK_PLANKS : Blocks.STONE_BRICK_STAIRS));
        RigidBody big = Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), hull).at(t.at(0, 14, 8)).gravityScale(0).strength(0).spawn();
        time(t, "big ship appears", 1.5);
        sleep(40);
        t.shot("big", t.at(-16, 13, -25), t.at(0, 14, 0));
        time(t, "+ big ship", 3);
        big.velocity(new Vec3(0.2, 0, 0), new Vec3(0, 0.2, 0));
        sleep(5);
        time(t, "+ big ship turning", 3);
    }
}
