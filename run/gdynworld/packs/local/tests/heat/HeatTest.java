package heat;

import com.gaodynasty.gdynworld.api.physics.AirRoom;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 传热、烧、泼水、摩擦，和密封舱里的火、气压。 */
public class HeatTest extends ScriptTest {
    private static final Colliders.Pose CORNER = new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5));

    private void rules(PhysicsRule... on) {
        for (PhysicsRule r : on) own(r.force(this, true));
    }

    /** 测试世界里火默认不动。 */
    private static void fires(TestSite t) {
        t.level().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOFIRETICK).set(true, t.level().getServer());
    }

    private static BlockPos put(TestSite t, double x, double y, double z, Block b) {
        BlockPos p = BlockPos.containing(t.at(x, y, z));
        t.level().setBlockAndUpdate(p, b.defaultBlockState());
        return p;
    }

    /** 火把没有裂纹这回事：轻轻一下没事，重一点就掉。裂了的石头、热的铁一次就能清干净。 */
    @Test
    @Coroutine
    public void torchesAndClearing(TestSite t) {
        rules(PhysicsRule.HEAT, PhysicsRule.DAMAGE);
        BlockPos stone = put(t, 0, 3, 0, Blocks.STONE), torch = put(t, 0, 4, 0, Blocks.TORCH), iron = put(t, 3, 3, 0, Blocks.IRON_BLOCK);
        var d = t.level();
        com.gaodynasty.gdynworld.api.physics.Damages.add(d, torch, 0.05, false);
        t.expect("a nudge does nothing", com.gaodynasty.gdynworld.api.physics.Damages.get(d, torch) == 0 && d.getBlockState(torch).is(Blocks.TORCH));
        com.gaodynasty.gdynworld.api.physics.Damages.add(d, torch, 0.4, false);
        t.expect("the torch comes off", d.getBlockState(torch).isAir());
        com.gaodynasty.gdynworld.api.physics.Damages.add(d, stone, 0.5, false);
        Heat.set(d, iron, 900);
        sleep(10);
        t.expect("stone cracked, iron hot", com.gaodynasty.gdynworld.api.physics.Damages.get(d, stone) > 0.4 && Heat.get(d, iron) > 300);
        com.gaodynasty.gdynworld.api.physics.Damages.clear(d);
        Heat.clear(d);
        sleep(10);
        t.expect("all clean", com.gaodynasty.gdynworld.api.physics.Damages.get(d, stone) == 0 && Heat.get(d, iron) < 80);
    }

    /** 一头烧着，铜杆另一头很快就热，石头和木头不会。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 1200)
    @Coroutine
    public void conducts(TestSite t) {
        rules(PhysicsRule.HEAT);
        Block[] kinds = {Blocks.COPPER_BLOCK, Blocks.IRON_BLOCK, Blocks.STONE};
        BlockPos[] near = new BlockPos[3], end = new BlockPos[3];
        for (int k = 0; k < 3; k++) for (int x = 0; x < 5; x++) {
            BlockPos p = put(t, x - 2, 3, k * 4 - 4, kinds[k]);
            if (x == 0) near[k] = p;
            if (x == 4) end[k] = p;
        }
        for (BlockPos p : near) t.level().setBlockAndUpdate(p.west(), Blocks.MAGMA_BLOCK.defaultBlockState());
        for (int i = 0; i < 150; i++) {   // 当焊枪用
            for (BlockPos p : near) Heat.set(t.level(), p, 900);
            sleep(5);
        }
        t.shot("bars", t.at(0, 3, 0), 8);
        double c = Heat.get(t.level(), end[0]), f = Heat.get(t.level(), end[1]), s = Heat.get(t.level(), end[2]);
        t.note("copper", c);
        t.note("iron", f);
        t.note("stone", s);
        t.expect("copper hotter than iron", c).above(f + 20);
        t.expect("iron hotter than stone", f).above(s);
        t.expect("stone end still cool", s).below(80);
    }

    /** 岩浆烤热旁边的，拿走以后凉下来，表里不剩东西。 */
    @Test(sizeX = 16, sizeZ = 16, timeout = 1600)
    @Coroutine
    public void cools(TestSite t) {
        rules(PhysicsRule.HEAT);
        BlockPos p = put(t, 0, 3, 0, Blocks.STONE), m = p.below();
        double before = Heat.get(t.level(), p);
        t.level().setBlockAndUpdate(m, Blocks.MAGMA_BLOCK.defaultBlockState());
        sleep(300);
        double hot = Heat.get(t.level(), p);
        t.expect("warmed by magma", hot).above(before + 60);
        t.level().setBlockAndUpdate(m, Blocks.AIR.defaultBlockState());
        sleep(1100);
        t.expect("cooled", Heat.get(t.level(), p)).below(before + (hot - before) * 0.3);
    }

    /** 烧红的石头碰水会裂，铁不会。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void quench(TestSite t) {
        rules(PhysicsRule.HEAT);
        List<Heat.Quenched> told = new ArrayList<>();
        own(Heat.QUENCHED.on(told::add));
        BlockPos glass = put(t, -2, 3, 0, Blocks.GLASS), iron = put(t, 2, 3, 0, Blocks.IRON_BLOCK);
        Heat.set(t.level(), glass, 800);
        Heat.set(t.level(), iron, 800);
        sleep(12);
        t.shot("glowing", t.at(0, 3, 0), 6);
        for (BlockPos p : new BlockPos[]{glass, iron}) t.level().setBlockAndUpdate(p.above(), Blocks.WATER.defaultBlockState());
        sleep(20);
        t.expect("glass shattered", !t.level().getBlockState(glass).is(Blocks.GLASS));
        t.expect("iron whole", t.level().getBlockState(iron).is(Blocks.IRON_BLOCK));
        t.expect("iron cooled", Heat.get(t.level(), iron)).below(300);
        t.expect("told", told.size()).above(1);
    }

    /** 木头着火：先变黑，再烧没，下面留灰。 */
    @Test(sizeX = 16, sizeZ = 16, timeout = 1200)
    @Coroutine
    public void burns(TestSite t) {
        rules(PhysicsRule.HEAT, PhysicsRule.FIRE);
        fires(t);
        List<Heat.Burnt> told = new ArrayList<>();
        own(Heat.BURNT.on(told::add));
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) put(t, x, 1, z, Blocks.STONE);
        List<BlockPos> logs = new ArrayList<>();
        for (int y = 2; y < 5; y++) logs.add(put(t, 0, y, 0, Blocks.OAK_PLANKS));
        Heat.set(t.level(), logs.get(0), 500);
        sleep(120);
        t.shot("charring", t.at(0, 3, 0), 6);
        t.expect("burning not gone", t.level().getBlockState(logs.get(0)).is(Blocks.OAK_PLANKS));
        t.expect("charred", Heat.charred(t.level(), logs.get(0))).between(0.2, 0.99);
        for (int i = 0; i < 100 && told.size() < 3; i++) sleep(10);
        t.shot("ash", t.at(0, 2, 0), 5);
        t.expect("burnt", told.size()).above(1);
        boolean ash = false;
        for (BlockPos p : BlockPos.betweenClosed(logs.get(0).offset(-1, 0, -1), logs.get(0).offset(1, 1, 1))) ash |= "lordera:ash".equals(ScriptBlock.idOf(t.level().getBlockState(p)));
        t.expect("left ash", ash);
    }

    /** 拖着走的铁块底下发热。 */
    @Test(sizeX = 48, sizeZ = 16)
    @Coroutine
    public void friction(TestSite t) {
        rules(PhysicsRule.HEAT);
        for (int x = -20; x < 20; x++) for (int z = -1; z <= 1; z++) put(t, x, 1, z, Blocks.STONE);
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = 0; x < 3; x++) for (int y = 0; y < 2; y++) m.put(new BlockPos(x, y, 0), Blocks.IRON_BLOCK.defaultBlockState());
        RigidBody b = Bodies.create(this, t.level()).blocks(CORNER, m).at(t.at(-16, 2.55, 0.5)).velocity(new Vec3(30, 0, 0), Vec3.ZERO).spawn();
        sleep(30);
        double hot = 0;
        BlockPiece p = b.pieces().get(0);
        for (int x = 0; x < 3; x++) hot = Math.max(hot, Heat.get(p.level(), p.at(new BlockPos(x, 0, 0))));
        t.note("speed", b.velocity().length());
        t.expect("the sole got warm", hot).above(25);
        t.expect("the top did not", Heat.get(p.level(), p.at(new BlockPos(1, 1, 0)))).below(hot);
    }

    /** 发热好不好看：一头烧红的铁条、烧焦的木头、拖出火星的铁块。只拍图，用 --view 看。 */
    @Test(sizeX = 48, sizeZ = 24)
    @Coroutine
    public void looksHot(TestSite t) {
        if (t.eye() == null) {
            t.note("skipped", "needs --view");
            return;
        }
        rules(PhysicsRule.HEAT);
        t.level().setDayTime(18000);
        for (int x = 0; x < 6; x++) Heat.set(t.level(), put(t, x - 3, 1, 0, Blocks.IRON_BLOCK), 1250 - x * 190);
        put(t, 0, 1, 2, Blocks.STONE);
        for (int x = 0; x < 3; x++) for (int y = 0; y < 2; y++) Heat.set(t.level(), put(t, x - 1, 1 + y, 4, Blocks.STONE_BRICKS), x == 1 && y == 0 ? 1100 : 500);
        sleep(12);
        t.shot("bar", t.at(-1, 4, -5), t.at(0, 1, 1));
        t.shot("wall", t.at(1, 3, 9), t.at(0, 1.5, 4));
        for (int x = -20; x < 20; x++) for (int z = -9; z <= -7; z++) put(t, x, 1, z, Blocks.STONE);
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = 0; x < 3; x++) for (int y = 0; y < 3; y++) m.put(new BlockPos(x, y, 0), Blocks.IRON_BLOCK.defaultBlockState());
        RigidBody b = Bodies.create(this, t.level()).blocks(CORNER, m).at(t.at(-16, 2.55, -7.5)).velocity(new Vec3(32, 0, 0), Vec3.ZERO).spawn();
        for (int i = 0; i < 3; i++) {
            sleep(6);
            t.shot("drag " + i, b.position().add(1, 2.5, -7), b.position());
        }
    }

    /** 箱子船，里面 3×3×3。 */
    private RigidBody box(TestSite t, Vec3 at, Block wall, double strength, Map<BlockPos, BlockState> inside) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = 0; x < 5; x++) for (int y = 0; y < 5; y++) for (int z = 0; z < 5; z++)
            if (x == 0 || y == 0 || z == 0 || x == 4 || y == 4 || z == 4) m.put(new BlockPos(x, y, z), wall.defaultBlockState());
        m.putAll(inside);
        return Bodies.create(this, t.level()).blocks(CORNER, m).at(at).gravityScale(0).strength(strength).spawn();
    }

    /** 关着门的火会闷灭，开门爆燃。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 2400)
    @Coroutine
    public void smothers(TestSite t) {
        rules(PhysicsRule.HEAT, PhysicsRule.FIRE, PhysicsRule.ROOMS);
        fires(t);
        List<Bodies.Leak> leaks = new ArrayList<>();
        own(Bodies.ROOM_OPENED.on(leaks::add));
        List<com.gaodynasty.gdynworld.api.script.Explosions.Blast> blasts = new ArrayList<>();
        own(com.gaodynasty.gdynworld.api.script.Explosions.BLAST.on(blasts::add));
        Map<BlockPos, BlockState> fuel = new HashMap<>();
        for (int x = 1; x < 4; x++) fuel.put(new BlockPos(x, 1, 2), Blocks.HAY_BLOCK.defaultBlockState());
        RigidBody b = box(t, t.at(-2, 6, -2), Blocks.STONE_BRICKS, 0, fuel);
        com.gaodynasty.gdynworld.api.physics.Joints.fix(this, b, null);   // 里面热了会像热气球一样飘走
        sleep(12);
        AirRoom r = b.rooms().get(0);
        t.expect("sealed", r.sealed());
        t.expect("fresh", r.oxygen()).near(1, 0.01);
        BlockPiece p = b.pieces().get(0);
        for (int x = 1; x < 4; x++) Heat.set(p.level(), p.at(new BlockPos(x, 1, 2)), 600);
        double least = 1, hottest = 0;
        for (int i = 0; i < 100; i++) {
            sleep(5);
            r = b.rooms().get(0);
            least = Math.min(least, r.oxygen());
            hottest = Math.max(hottest, r.temperature());
            if (least < 0.35 && r.fuel() > 0.15 && r.temperature() > 200) break;   // 趁里面还热开口，凉透了就炸不起来
        }
        t.note("fuel", r.fuel());
        t.note("heat when opened", r.temperature());
        t.expect("used the oxygen", least).below(0.4);
        t.expect("got hot", hottest).above(150);
        t.expect("smoke gathered", r.fuel()).above(0.12);
        int left = 0;
        for (int x = 1; x < 4; x++) if (!p.get(new BlockPos(x, 1, 2)).isAir()) left++;
        t.expect("bales left", left).above(0);
        int was = blasts.size();
        p.destroy(new BlockPos(0, 2, 2), false);
        sleep(12);
        t.shot("backdraft", t.at(0, 6, 0), 10);
        t.expect("opened", leaks.size()).above(0);
        t.expect("flashed over", blasts.size()).above(was);
    }

    /** 气打多了：玻璃舱早早炸开，铁舱扛得住。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 600, values = {0, 1})
    @Coroutine
    public void boiler(TestSite t, double iron) {
        rules(PhysicsRule.ROOMS);
        List<Bodies.Burst> news = new ArrayList<>();
        own(Bodies.ROOM_BURST.on(news::add));
        RigidBody b = box(t, t.at(-2, 6, -2), iron == 1 ? Blocks.IRON_BLOCK : Blocks.GLASS, 0, Map.of());
        sleep(12);
        double top = 0;
        for (int i = 0; i < 40 && news.isEmpty(); i++) {
            AirRoom r = b.rooms().get(0);
            r.pumpAir(r.volume() * 0.05);
            top = Math.max(top, r.pressure());
            sleep(5);
        }
        sleep(3);
        t.shot("boiler", t.at(0, 6, 0), 10);
        t.note("top pressure", top);
        if (iron == 1) t.expect("iron holds", news.isEmpty());
        else t.expect("glass burst", news.size()).above(0);
    }

    /** 海平面关好的舱升到高空破了口，里面的东西被吸出去。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 600)
    @Coroutine
    public void suction(TestSite t) {
        rules(PhysicsRule.SUCTION);
        List<Bodies.Leak> leaks = new ArrayList<>();
        own(Bodies.ROOM_OPENED.on(leaks::add));
        ServerLevel level = t.level();
        RigidBody b = box(t, t.at(-2, 6, -2), Blocks.IRON_BLOCK, 0, Map.of());
        sleep(12);
        double was = b.rooms().get(0).pressure();
        b.teleport(new Vec3(b.position().x, level.getSeaLevel() + 200, b.position().z), new org.joml.Quaterniond());
        sleep(12);
        var pig = t.spawn(net.minecraft.world.entity.EntityType.PIG, 0, 6, 0);
        Vec3 in = b.pose().world(new Vec3(2, 0.6, 2));
        pig.teleportTo(in.x, in.y, in.z);
        sleep(10);
        t.expect("still pressed", b.rooms().get(0).pressure()).near(was, 0.05);
        t.expect("inside", pig.position().distanceTo(in)).below(2.5);
        BlockPiece p = b.pieces().get(0);
        for (int y = 1; y < 4; y++) for (int z = 1; z < 4; z++) p.destroy(new BlockPos(0, y, z), false);
        sleep(60);
        t.expect("leaked", leaks.size()).above(0);
        if (!leaks.isEmpty()) t.expect("over", leaks.get(0).over()).above(0.15);
        t.note("out by", b.pose().world(Vec3.ZERO).x - pig.getX());
        t.expect("pig went out", pig.getX()).below(b.pose().world(Vec3.ZERO).x);
        pig.discard();
        b.close();
    }
}
