package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.SoftBody;
import com.gaodynasty.gdynworld.api.physics.Softs;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import physics.parts.PlatePart;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 真客户端玩家才看得出来的：站在压力板上、往模型侧面放方块的声音和动作。只在 --view 时跑。 */
public class RealPlayerTest extends ScriptTest {
    @Test(timeout = 900)
    @Coroutine
    public void plate(TestSite t) {
        var me = t.eye();
        if (me == null) {
            t.note("skipped", "needs --view");
            return;
        }
        RigidBody base = t.machine(MachinesTest.FOLDER + "ControlPanel", 0, 0, 0);
        PlatePart plate = t.part(base, PlatePart.class);
        me.setGameMode(GameType.SURVIVAL);
        double[] spots = {0, 0.85, 0.4};   // 中间、只踩着边、偏一点
        for (double x : spots) {
            Vec3 off = t.at(0, 0, 5);
            me.teleportTo(off.x, off.y, off.z);
            sleep(60);   // 等它睡着
            t.expect("up before " + x, !plate.pressed());
            Vec3 on = t.at(x, 1, 0);
            me.teleportTo(on.x, on.y, on.z);
            sleep(15);
            t.expect("pressed at " + x, plate.pressed());
            double low = 9, high = -9;
            for (int i = 0; i < 80; i++) {
                low = Math.min(low, plate.depth());
                high = Math.max(high, plate.depth());
                sleep(1);
            }
            t.expect("still pressed at " + x, plate.pressed());
            t.expect("steady at " + x, high - low).below(0.05);
        }
        me.setGameMode(GameType.SPECTATOR);
    }

    /** 蹦床接得住真玩家：弹起来、不摔伤、最后站得稳。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 600)
    @Coroutine
    public void trampoline(TestSite t) {
        var me = t.eye();
        if (me == null) {
            t.note("skipped", "needs --view");
            return;
        }
        SoftBody bed = Softs.cloth(this, t.level(), 5, 5).at(t.at(0, 3, 0)).softness(0.01).look(Blocks.BLUE_WOOL.defaultBlockState()).spawn();
        for (Direction d : Direction.Plane.HORIZONTAL) bed.pin(bed.edge(d), null);
        sleep(10);
        Vec3 above = t.at(0, 7, 0);
        me.teleportTo(above.x, above.y, above.z);
        sleep(2);
        me.setGameMode(GameType.SURVIVAL);
        float health = me.getHealth();
        double low = 9, bounced = 0;
        var path = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            double y = t.local(me.position()).y;
            if (i < 40) path.append(String.format("%.2f/%.2f ", y, bed.center().y - t.at(0, 0, 0).y));
            if (y < low) {
                low = y;
                bounced = y;
            }
            bounced = Math.max(bounced, y);
            sleep(1);
        }
        double a = 99, b = -99;
        for (int i = 0; i < 40; i++) {
            double y = t.local(me.position()).y;
            a = Math.min(a, y);
            b = Math.max(b, y);
            sleep(1);
        }
        t.note("path", path);
        t.note("player", "lowest " + low + " bounced to " + bounced + " settles " + a + " .. " + b);
        t.expect("caught", low).above(0.3);
        t.expect("bounced", bounced).above(low + 0.5);
        t.expect("not hurt", me.getHealth()).above(health - 0.5);
        t.expect("settles", b - a).below(1.3);
        me.setGameMode(GameType.SPECTATOR);
    }

    /** 乱蹦的黏液块砸过来：不会被弹飞老远，更不会掉进地里。 */
    @Test(sizeX = 32, sizeZ = 32, timeout = 1200)
    @Coroutine
    public void slimes(TestSite t) {
        var me = t.eye();
        if (me == null) {
            t.note("skipped", "needs --view");
            return;
        }
        var slime = java.util.Map.of(net.minecraft.core.BlockPos.ZERO, Blocks.SLIME_BLOCK.defaultBlockState());
        var big = new java.util.HashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (var p : net.minecraft.core.BlockPos.betweenClosed(-1, -1, -1, 1, 1, 1)) big.put(p.immutable(), Blocks.SLIME_BLOCK.defaultBlockState());
        var random = new java.util.Random(5);
        Vec3 home = t.at(0, 0, 0);
        double low = 9, fastest = 0, far = 0;
        var worst = new StringBuilder();
        for (int round = 0; round < 12; round++) {
            me.teleportTo(home.x, home.y, home.z);
            me.setGameMode(GameType.SURVIVAL);
            me.setHealth(20);
            sleep(6);
            var all = new java.util.ArrayList<RigidBody>();
            for (int i = 0; i < 4; i++) {
                double a = random.nextDouble() * Math.PI * 2, r = 4 + random.nextDouble() * 3, h = round % 3 == 0 ? 6 : 1.5;
                Vec3 from = t.at(Math.cos(a) * r * (round % 3 == 0 ? 0.1 : 1), h + i, Math.sin(a) * r * (round % 3 == 0 ? 0.1 : 1));
                var b = Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), round % 3 == 2 ? big : slime).at(from).spawn();
                b.velocity(home.add(0, 1, 0).subtract(from).normalize().scale(12 + random.nextDouble() * 10), new Vec3(random.nextDouble() * 16 - 8, random.nextDouble() * 16 - 8, random.nextDouble() * 16 - 8));
                all.add(b);
            }
            if (round % 3 == 1) {   // 踩在一个打着转的上面，被它掀下来
                var under = all.get(0);
                under.teleport(home.add(0, 0.6, 0), new org.joml.Quaterniond());
                under.velocity(new Vec3(random.nextDouble() * 6 - 3, 5, random.nextDouble() * 6 - 3), new Vec3(random.nextDouble() * 10 - 5, 2, random.nextDouble() * 10 - 5));
                me.teleportTo(home.x, home.y + 1.3, home.z);
            }
            Vec3 was = me.position();
            for (int i = 0; i < 30; i++) {
                sleep(1);
                Vec3 now = me.position();
                double v = now.distanceTo(was) * 20;
                was = now;
                low = Math.min(low, t.local(now).y);
                far = Math.max(far, now.distanceTo(home));
                if (v > fastest) {
                    fastest = v;
                    worst.setLength(0);
                    worst.append("round ").append(round).append(" tick ").append(i).append(" at ").append(t.local(now));
                }
            }
            all.forEach(RigidBody::close);
            sleep(2);
        }
        t.note("worst", worst);
        t.expect("never in the ground", low).above(-0.1);
        t.expect("never flung", fastest).below(30);
        t.expect("stays around", far).below(12);
        me.setGameMode(GameType.SPECTATOR);
    }

    @Test(timeout = 600)
    @Coroutine
    public void side(TestSite t) {
        var me = t.eye();
        if (me == null) {
            t.note("skipped", "needs --view");
            return;
        }
        RigidBody box = Bodies.create(this, t.level(), Colliders.box(3, 3, 3)).at(t.at(0, 3, 0)).gravityScale(0).mass(20).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        Vec3 ground = t.at(0, 0, 4);
        me.teleportTo(ground.x, ground.y, ground.z);
        sleep(5);
        me.setGameMode(GameType.SURVIVAL);
        me.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_PLANKS, 9));
        sleep(10);
        for (int i = 0; i < 2; i++) {   // 第一块要新开一片，第二块放进已有的
            t.sounds().clear();
            me.swinging = false;
            t.press(t.at(i, 3, 4), t.at(i, 3, 1.5), false, 1);
            boolean swung = false;
            for (int k = 0; k < 12; k++) {
                swung |= me.swinging;
                sleep(1);
            }
            t.expect("sound " + i, t.sounds().stream().filter("minecraft:block.wood.place"::equals).count()).is(1L);
            t.expect("swing " + i, swung);
            t.expect("placed " + i, box.pieces().size() == 1 && box.pieces().get(0).size() == i + 1);
            t.expect("used one " + i, me.getMainHandItem().getCount()).is(8 - i);
        }
        t.press(t.at(-1, 3, 4), t.at(-1, 3, 1.5), false, 1);
        me.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TORCH, 9));
        sleep(3);
        t.note("before torch", box.pieces().get(0).size() + " " + me.getMainHandItem());
        t.press(t.at(-1, 4, 4), t.at(-1, 4, 1.5), false, 1);
        sleep(15);
        t.note("after torch", me.getMainHandItem() + " " + me.position().subtract(t.at(0, 0, 0)));
        t.expect("torch hangs on the model", box.pieces().get(0).size()).is(4);
        t.shot("side", t.at(2, 5, 6), t.at(0, 3, 1));
        me.setGameMode(GameType.SPECTATOR);
    }

    /** 自己开箱子听得见，挖下来的东西马上蹦出来，放不下的地方客户端也不会先画出来。 */
    @Test(timeout = 600)
    @Coroutine
    public void aboard(TestSite t) {
        var me = t.eye();
        if (me == null) {
            t.note("skipped", "needs --view");
            return;
        }
        var cells = new java.util.HashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (int x = -3; x <= 3; x++) for (int z = -1; z <= 1; z++) cells.put(new net.minecraft.core.BlockPos(x, 0, z), Blocks.OAK_PLANKS.defaultBlockState());
        cells.put(new net.minecraft.core.BlockPos(0, 1, 0), Blocks.CHEST.defaultBlockState());
        cells.put(new net.minecraft.core.BlockPos(2, 1, 0), Blocks.SLIME_BLOCK.defaultBlockState());
        RigidBody ship = Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), cells).at(t.at(0, 0.7, 0)).gravityScale(0).keep("test:aboard").spawn();
        t.set(-2, 2, 0, Blocks.STONE.defaultBlockState());   // 压在甲板上方，中间只剩半格多
        ship.velocity(Vec3.ZERO, Vec3.ZERO);
        Vec3 ground = t.at(0, 0, 3);
        me.teleportTo(ground.x, ground.y, ground.z);   // 先站到地上，不然会从看热闹的高处摔死
        sleep(5);
        me.setGameMode(GameType.SURVIVAL);
        me.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        sleep(20);
        t.sounds().clear();
        t.press(t.at(0, 1.62, 3), t.at(0, 1.62, 0), false, 1);
        sleep(15);
        t.note("sounds", t.sounds() + " screens " + t.screens() + " me " + me.position().subtract(t.at(0, 0, 0)) + " " + me.gameMode.getGameModeForPlayer());
        t.expect("hear my own chest", t.sounds().stream().filter("minecraft:block.chest.open"::equals).count()).is(1L);

        t.press(t.at(2, 1.62, 3), t.at(2, 1.62, 0), true, 30);
        int seen = -1, made = -1;
        for (int i = 0; i < 60 && seen < 0; i++) {
            if (made < 0 && !t.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, net.minecraft.world.phys.AABB.ofSize(t.at(2, 1, 0), 4, 4, 4)).isEmpty()) made = i;
            if (Shown.items() > 0) seen = i;
            sleep(1);
        }
        t.note("item made / shown", made + " / " + seen);
        t.expect("the drop shows at once", made >= 0 && seen >= 0 && seen - made <= 3);

        me.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE, 9));
        sleep(5);
        t.sounds().clear();
        me.swinging = false;
        t.press(t.at(-2, 1.62, 3), t.at(-2, 1.2, 0.3), false, 1);
        sleep(12);
        t.note("sounds when it does not fit", t.sounds());
        t.expect("no placing", !t.sounds().contains("minecraft:block.stone.place") && me.getMainHandItem().getCount() == 9);
        me.setGameMode(GameType.SPECTATOR);
    }

    /** 甲板薄薄一层，落在地上时那一段的中间在地底下。 */
    @Test(timeout = 300)
    @Coroutine
    public void light(TestSite t) {
        var cells = new java.util.HashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (int x = 0; x < 6; x++) for (int z = 0; z < 6; z++) cells.put(new net.minecraft.core.BlockPos(x, 15, z), Blocks.OAK_PLANKS.defaultBlockState());
        t.fill(-8, 0, -8, 8, 5, 8, Blocks.STONE.defaultBlockState());
        Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-3, -15, -3)), cells).at(t.at(0, 6, 0)).keep("test:light").spawn();
        sleep(20);
        t.shot("deck on the ground", t.at(6, 12, 8), t.at(0, 6, 0));
    }

    /** 客户端看见了几个掉落物。 */
    static final class Shown {
        static int items() {
            int n = 0;
            for (var e : net.minecraft.client.Minecraft.getInstance().level.entitiesForRendering()) if (e instanceof net.minecraft.world.entity.item.ItemEntity) n++;
            return n;
        }
    }
}
