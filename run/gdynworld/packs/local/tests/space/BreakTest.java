package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 船被挖断会分成两半，东西跟着各走各的；伸太长、挂太重会从最吃紧的地方断。 */
public class BreakTest extends ScriptTest {
    static final Pose CORNER = new Pose(new Vec3(-0.5, -0.5, -0.5));

    static Map<BlockPos, BlockState> bar(int length, Block block) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = 0; x < length; x++) m.put(new BlockPos(x, 0, 0), block.defaultBlockState());
        return m;
    }

    /** 听这个物体断了几次。 */
    List<Bodies.Split> splits(RigidBody of) {
        List<Bodies.Split> out = new ArrayList<>();
        own(Bodies.SPLIT.on(s -> {
            if (s.from() == of) out.add(s);
        }));
        return out;
    }

    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void cut(TestSite t) {
        var m = bar(11, Blocks.OAK_PLANKS);
        m.put(new BlockPos(9, 1, 0), Blocks.CHEST.defaultBlockState());
        m.put(new BlockPos(8, 0, 1), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH));
        m.put(new BlockPos(1, 0, 1), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH));
        RigidBody ship = Bodies.create(this, t.level()).blocks(CORNER, m).at(t.at(-5, 8, 0)).gravityScale(0).material(0.3, 0.2).keep("test:cut").spawn();
        BlockPiece hull = ship.pieces().get(0);
        List<Bodies.Split> news = splits(ship);
        sleep(3);
        ((Container) hull.level().getBlockEntity(hull.at(new BlockPos(9, 1, 0)))).setItem(4, new ItemStack(Items.DIAMOND, 7));
        ship.velocity(new Vec3(1, 0, 0), new Vec3(0, 1, 0));
        sleep(10);
        double mass = ship.mass();
        Vec3 chest = hull.world(new BlockPos(9, 1, 0)), speed = ship.velocityAt(chest);
        hull.destroy(new BlockPos(6, 0, 0), false);
        sleep(2);
        t.expect("split once", news.size()).is(1);
        RigidBody part = news.get(0).to();
        BlockPiece tail = part.pieces().get(0);
        t.expect("not an overload", !news.get(0).overloaded());
        chest = chest.add(speed.scale(0.1));   // 这两刻飞过的
        BlockPos at = tail.cellAt(chest);
        t.expect("chest went along", tail.get(at).is(Blocks.CHEST));
        t.expect("diamonds inside", ((Container) tail.level().getBlockEntity(tail.at(at))).getItem(4).getCount()).is(7);
        t.expect("gone from the old one", hull.get(new BlockPos(9, 1, 0)).isAir() && hull.get(new BlockPos(7, 0, 0)).isAir());
        t.expect("torches on both", tail.get(at.offset(-1, -1, 1)).is(Blocks.WALL_TORCH) && hull.get(new BlockPos(1, 0, 1)).is(Blocks.WALL_TORCH));
        t.expect("weights add up", mass - ship.mass() - part.mass()).between(0.1, 2);
        t.expect("keeps its speed", part.velocityAt(tail.world(at)).distanceTo(speed)).below(0.3);
        t.expect("keeps its spin", part.spin().y).near(1, 0.05);
        t.expect("in place", tail.world(at).distanceTo(chest)).below(0.2);
        t.expect("nothing spilled", t.level().getEntitiesOfClass(ItemEntity.class, AABB.ofSize(chest, 16, 16, 16)).isEmpty());
        t.shot("cut", ship.position(), 12);
        sleep(40);
        t.expect("drift apart", ship.active() && part.active() && news.size() == 1);
    }

    /** 打个洞没断；环剪一刀没断，再一刀断。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void ring(TestSite t) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = 0; x < 6; x++) for (int z = 0; z < 6; z++) if (x == 0 || z == 0 || x == 5 || z == 5) m.put(new BlockPos(x, 0, z), Blocks.STONE.defaultBlockState());
        RigidBody ship = Bodies.create(this, t.level()).blocks(CORNER, m).at(t.at(-3, 6, -3)).gravityScale(0).keep("test:ring").spawn();
        BlockPiece hull = ship.pieces().get(0);
        List<Bodies.Split> news = splits(ship);
        sleep(2);
        hull.destroy(new BlockPos(3, 0, 0), false);
        sleep(2);
        t.expect("still one", news.size()).is(0);
        hull.destroy(new BlockPos(2, 0, 5), false);
        sleep(2);
        t.expect("now two", news.size()).is(1);
        t.expect("all there", hull.size() + news.get(0).to().pieces().get(0).size()).is(18);
    }

    /** 模型上搭出去的，挖断了外面那截掉；连着模型的不管多小都留着。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void onModel(TestSite t) {
        RigidBody car = Bodies.create(this, t.level(), new Colliders.Shape(List.of(new Colliders.Box(new Pose(Vec3.ZERO), new Vec3(2, 1, 2)))))
                .blocks(new Pose(new Vec3(1, -0.5, -0.5)), bar(6, Blocks.OAK_PLANKS)).at(t.at(-2, 5, 0)).mass(4).gravityScale(0).look(Blocks.IRON_BLOCK.defaultBlockState()).keep("test:onmodel").spawn();
        BlockPiece arm = car.pieces().get(0);
        List<Bodies.Split> news = splits(car);
        sleep(2);
        arm.destroy(new BlockPos(1, 0, 0), false);
        sleep(2);
        t.expect("outer part left", news.size()).is(1);
        t.expect("four cells", news.get(0).to().pieces().get(0).size()).is(4);
        t.expect("the one on the model stays", arm.get(BlockPos.ZERO).is(Blocks.OAK_PLANKS));
    }

    RigidBody beam(TestSite t, int length, Block block, double z) {
        // 长在一个钉住的铁块上
        RigidBody b = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).blocks(new Pose(new Vec3(0.5, -0.5, -0.5)), bar(length, block))
                .at(t.at(-16, 12, z)).mass(2000).look(Blocks.IRON_BLOCK.defaultBlockState()).keep("test:beam").spawn();
        Joints.fix(this, b, null);
        return b;
    }

    /** 一头钉住的长条：短的撑得住，长的压断。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void beams(TestSite t) {
        RigidBody small = beam(t, 12, Blocks.OAK_PLANKS, -8), large = beam(t, 32, Blocks.OAK_PLANKS, 0), hard = beam(t, 32, Blocks.OBSIDIAN, 8);
        RigidBody safe = beam(t, 32, Blocks.OAK_PLANKS, 16);
        safe.strength(0);
        List<Bodies.Split> a = splits(small), b = splits(large), c = splits(hard), d = splits(safe);
        sleep(15);
        t.note("stress", small.stress() + " " + large.stress() + " " + hard.stress());
        t.note("weakest", large.weakest() == null ? "-" : t.local(large.weakest()).toString());
        sleep(60);
        t.expect("short holds", a.size()).is(0);
        t.expect("obsidian holds", c.size()).is(0);
        t.expect("unbreakable holds", d.size()).is(0);
        t.expect("long one breaks", b.size()).above(0);
        t.expect("by overload", b.get(0).overloaded());
        t.shot("beams", t.at(0, 10, 0), 26);
    }

    /** 撑得住的长条，头上压上重物就断。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void load(TestSite t) {
        RigidBody beam = beam(t, 12, Blocks.OAK_PLANKS, 0);
        List<Bodies.Split> news = splits(beam);
        sleep(20);
        double alone = beam.stress();
        t.expect("holds alone", news.isEmpty());
        RigidBody box = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(-5, 13.1, 0)).mass(3).keep("test:load").spawn();
        sleep(25);
        t.note("stress", alone + " -> " + beam.stress());
        t.expect("a light box adds stress", beam.stress()).above(alone + 0.1);
        t.expect("still holds", news.isEmpty());
        box.close();
        RigidBody heavy = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(-5, 13.1, 0)).mass(60).keep("test:load").spawn();
        sleep(40);
        t.expect("a heavy one breaks it", news.size()).above(0);
        t.expect("heavy box is down", t.local(heavy.position()).y).below(11);
    }

    /**
     * 重量不管怎么挂上去，都得从梁里传回根部：直接长在末端、焊着、弹簧吊着、绳子吊着，吃紧的程度一样。
     * how：0 什么都不挂，1 长在一起，2 焊，3 弹簧，4 绳子。
     */
    @Test(sizeX = 48, sizeZ = 24, values = {0, 1, 2, 3, 4})
    @Coroutine
    public void hanging(TestSite t, double how) {
        for (int size : new int[]{2, 10, -10}) {   // 负的是黑曜石，重得多，怎么挂都得断
            int many = Math.abs(size);
            int kind = (int) how;
            Map<BlockPos, BlockState> m = bar(9, Blocks.OAK_PLANKS), load = new HashMap<>();
            for (int y = 1; y <= many; y++) load.put(new BlockPos(0, -y, 0), (size < 0 ? Blocks.OBSIDIAN : Blocks.OAK_PLANKS).defaultBlockState());
            if (kind == 1) load.forEach((at, s) -> m.put(at.offset(8, 0, 0), s));
            RigidBody beam = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).blocks(new Pose(new Vec3(0.5, -0.5, -0.5)), m)
                    .at(t.at(-10, 16, 0)).mass(2000).look(Blocks.IRON_BLOCK.defaultBlockState()).keep("test:hanging").spawn();
            Joints.fix(this, beam, null);
            List<Bodies.Split> news = splits(beam);
            RigidBody box = null;
            Vec3 tip = t.at(-1, 15.5, 0);
            if (kind > 1) {
                double gap = kind == 2 ? 0 : 1;
                box = Bodies.create(this, t.level()).blocks(CORNER, load).at(tip.add(0, 0.5 - gap, 0)).keep("test:hanging").spawn();
                Vec3 top = tip.add(0, -gap, 0);
                if (kind == 2) Joints.fix(this, beam, box);
                else {
                    var j = Joints.rope(this, beam, tip, box, top);
                    if (kind == 3) j.spring(1 - box.mass() * 19.62 / 400, 400, 40, 1e6);   // 装上时就已经拉到位，不先掉一下
                }
            }
            sleep(50);
            double root = news.isEmpty() ? beam.stress() : 9;
            t.note(size + " blocks", "stress " + beam.stress() + ", breaks " + news.size() + ", load " + (box == null ? 0 : box.mass()));
            if (kind == 0) t.expect("alone it holds", root).below(1);
            else if (size < 0) t.expect("too heavy, breaks", news.size()).above(0);
            else t.expect(many + " blocks at the tip", root).near(many == 2 ? 0.1942 : 0.4421, 0.004);
            if (many == 2) t.shot("hanging", t.at(-4, 13, 0), 16);
            if (box != null && box.active()) box.close();
            for (var s : news) if (s.to().active()) s.to().close();
            beam.close();
            sleep(3);
        }
    }

    /** 从十几格高平着摔、撞墙：平常的木船不能一碰就碎。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void drop(TestSite t) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = 0; x < 9; x++) for (int z = 0; z < 5; z++) for (int y = 0; y < 3; y++) if (y == 0 || x == 0 || z == 0 || x == 8 || z == 4) m.put(new BlockPos(x, y, z), Blocks.OAK_PLANKS.defaultBlockState());
        RigidBody ship = Bodies.create(this, t.level()).blocks(CORNER, m).at(t.at(-4, 6, -8)).keep("test:drop").spawn();
        RigidBody stick = Bodies.create(this, t.level()).blocks(CORNER, bar(14, Blocks.OAK_PLANKS)).at(t.at(-7, 14, 8)).rotation(new org.joml.Quaterniond().rotateZ(0.4)).keep("test:drop").spawn();
        // 一根十四格的长杆横着高速甩到墙角上
        t.fill(12, 0, -2, 12, 9, -1, Blocks.STONE.defaultBlockState());
        RigidBody ram = Bodies.create(this, t.level()).blocks(CORNER, bar(14, Blocks.OAK_PLANKS)).at(t.at(4, 5, -7)).rotation(new org.joml.Quaterniond().rotateY(-Math.PI / 2))
                .velocity(new Vec3(30, 0, 0), Vec3.ZERO).gravityScale(0).keep("test:drop").spawn();
        List<Bodies.Split> a = splits(ship), b = splits(stick), c = splits(ram);
        double most = 0, stickMost = 0, ramMost = 0;
        for (int i = 0; i < 80; i++) {
            most = Math.max(most, ship.stress());
            stickMost = Math.max(stickMost, stick.stress());
            ramMost = Math.max(ramMost, ram.stress());
            sleep(1);
        }
        t.note("peaks", most + " " + stickMost + " " + ramMost);
        t.note("splits", b.size() + " " + c.size());
        t.expect("a hard hit across a post breaks a stick", c.size()).above(0);
        t.expect("small hull survives a fall", a.size()).is(0);
        t.expect("sleeps in the end", ship.stress()).below(0.5);
    }

    /** 结实程度跟着存档。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void saved(TestSite t) {
        Bodies.create(this, t.level()).blocks(CORNER, bar(3, Blocks.STONE)).at(t.at(0, 4, 0)).gravityScale(0).strength(2.5).keep("test:strength").spawn();
        sleep(3);
        t.reopen();
        sleep(2);
        t.expect("strength is saved", Bodies.kept(t.level(), "test:strength").get(0).strength()).is(2.5);
    }

    /** 又长又细的，中间吊住，两头会往下弯。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void sag(TestSite t) {
        RigidBody beam = Bodies.create(this, t.level()).blocks(CORNER, bar(31, Blocks.STONE)).at(t.at(-15, 8, 0)).keep("test:sag").spawn();
        com.gaodynasty.gdynworld.api.physics.Joints.fix(this, beam, null);
        sleep(60);
        t.note("stress", beam.stress());
        t.expect("holds", beam.active() && beam.stress() > 0.05 && beam.stress() < 1);
        t.shot("sag", t.at(0, 9, 20), t.at(0, 8, 0));
    }

    /** 哑铃：两头各一大坨，中间一根 thick 见方的杠。 */
    RigidBody dumbbell(TestSite t, int thick, double y, double z) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = 0; x < 21; x++) for (int h = 0; h < 5; h++) for (int d = 0; d < 5; d++) {
            boolean end = x < 5 || x > 15, bar = h < thick && d < thick;
            if (end) m.put(new BlockPos(x, h, d), Blocks.STONE.defaultBlockState());
            else if (bar) m.put(new BlockPos(x, h, d), Blocks.OAK_PLANKS.defaultBlockState());
        }
        return Bodies.create(this, t.level()).blocks(CORNER, m).at(t.at(-10, y, z)).keep("test:dumbbell").spawn();
    }

    /** 两头搁在墩子上，中间压东西：先弯，太重了从中间断。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void dumbbellLoaded(TestSite t) {
        t.fill(-10, 0, 0, -9, 3, 4, Blocks.STONE_BRICKS.defaultBlockState());
        t.fill(9, 0, 0, 10, 3, 4, Blocks.STONE_BRICKS.defaultBlockState());
        RigidBody bell = dumbbell(t, 2, 4.55, 0);
        List<Bodies.Split> news = splits(bell);
        sleep(30);
        RigidBody box = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(0, 6.6, 0.5)).mass(100).look(Blocks.IRON_BLOCK.defaultBlockState()).keep("test:dumbbell").spawn();
        sleep(40);
        t.note("stress", bell.stress());
        t.note("weakest", bell.weakest() == null ? "-" : t.local(bell.weakest()).toString());
        t.expect("the weight strains it", bell.stress()).above(0.2);
        t.expect("most in the middle", Math.abs(t.local(bell.weakest()).x)).below(5.6);
        t.expect("bends, does not break", news.isEmpty());
        t.shot("bent", t.at(0, 6, -14), t.at(0, 4.5, 0));
        box.close();
        Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(0, 6.6, 0.5)).mass(900).look(Blocks.GOLD_BLOCK.defaultBlockState()).keep("test:dumbbell").spawn();
        for (int i = 0; i < 40 && news.isEmpty(); i++) sleep(1);
        sleep(2);
        t.shot("snap", t.at(0, 6, -10), t.at(0, 4.5, 0));
        t.expect("a heavy one breaks it", news.size()).above(0);
        t.note("broke at", t.local(news.get(0).at()).toString());
        t.expect("in the bar", Math.abs(t.local(news.get(0).at()).x)).below(5.6);
        sleep(10);
        t.shot("broken", t.at(0, 6, -14), t.at(0, 4.5, 0));
    }

    /** 从正中间提起来：两头往下坠；杠太细就从中间断。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void dumbbellHeld(TestSite t) {
        RigidBody thick = dumbbell(t, 3, 10, 6), thin = dumbbell(t, 1, 10, -8);
        List<Bodies.Split> a = splits(thick), b = splits(thin);
        Joints.fix(this, thick, null);
        Joints.fix(this, thin, null);
        sleep(6);
        t.shot("early", t.at(0, 12, -26), t.at(0, 11, 0));
        sleep(54);
        t.note("stress", thick.stress());
        t.expect("the thick one holds", a.size()).is(0);
        t.expect("the thin one breaks", b.size()).above(0);
        t.expect("in the middle", Math.abs(t.local(b.get(0).at()).x)).below(2.1);
        t.shot("held", t.at(0, 12, 24), t.at(0, 11, 6));
    }

    /** 弯了以后，看见的、站的、点的是同一个地方；直的地方不动。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void feelsBent(TestSite t) {
        RigidBody beam = Bodies.create(this, t.level()).blocks(CORNER, bar(31, Blocks.STONE)).at(t.at(-15, 4, 0)).keep("test:sag").spawn();
        Joints.fix(this, beam, null);
        sleep(60);
        var piece = beam.pieces().get(0);
        BlockPos end = new BlockPos(30, 0, 0), middle = new BlockPos(15, 0, 0);
        Vec3 tip = piece.world(end), mid = piece.world(middle);
        var a = Bodies.ray(t.level(), tip.add(0, 3, 0), tip.add(0, -3, 0));
        var b = Bodies.ray(t.level(), mid.add(0, 3, 0), mid.add(0, -3, 0));
        t.expect("hits the tip", a != null && end.equals(a.cell()));
        t.expect("hits the middle", b != null && middle.equals(b.cell()));
        double sink = b.point().y - a.point().y;
        t.note("tip lower by", sink);
        t.expect("the tip hangs", sink).above(0.05);
        var side = Bodies.ray(t.level(), tip.add(0, -0.45, 3), tip.add(0, -0.45, -3));
        t.expect("from the side too", side != null && end.equals(side.cell()));
        var sheep = t.spawn(net.minecraft.world.entity.EntityType.SHEEP, t.local(tip).x, t.local(tip).y + 1, t.local(tip).z);
        sheep.setNoAi(false);
        double stress = beam.stress();
        sleep(30);
        var under = Bodies.ray(t.level(), sheep.position().add(0, 0.3, 0), sheep.position().add(0, -1, 0));
        t.expect("sheep on it", under != null);
        t.note("sheep gap", sheep.getY() - under.point().y);
        t.expect("sheep stands on what you see", Math.abs(sheep.getY() - under.point().y)).below(0.06);
        double low = 9, high = -9;
        for (int i = 0; i < 30; i++) {
            low = Math.min(low, beam.stress());
            high = Math.max(high, beam.stress());
            sleep(1);
        }
        t.note("stress", stress + " -> " + low + " .. " + high);
        t.expect("its weight is steady", high - low).below(0.15);
        t.shot("sheep", t.at(8, 6, 12), t.at(12, 4, 0));
    }

    private static double droop(TestSite t, RigidBody beam, int end) {
        var piece = beam.pieces().get(0);
        Vec3 tip = piece.world(new BlockPos(end, 0, 0)), mid = piece.world(new BlockPos(end / 2, 0, 0));
        return Bodies.ray(t.level(), mid.add(0, 3, 0), mid.add(0, -3, 0)).point().y - Bodies.ray(t.level(), tip.add(0, 3, 0), tip.add(0, -3, 0)).point().y;
    }

    /** 压到快断再松手：铁留下一截弯，重进世界还在；石头和黏液块弹回来。 */
    @Test(sizeX = 48, sizeZ = 48, values = {0, 1, 2})
    @Coroutine
    public void remembers(TestSite t, double which) {
        var kind = which == 0 ? Blocks.IRON_BLOCK : which == 1 ? Blocks.STONE : Blocks.SLIME_BLOCK;
        RigidBody beam = Bodies.create(this, t.level()).blocks(CORNER, bar(15, kind)).at(t.at(-7, 6, 0)).keep("test:dent").spawn();
        Joints.fix(this, beam, null);
        sleep(40);
        double before = droop(t, beam, 14), push = 0;
        while (beam.stress() < 0.9 && push < 1e5) {
            push = push * 1.04 + 1;
            for (int end = 0; end < 15; end += 14) beam.pushAt(beam.pieces().get(0).world(new BlockPos(end, 0, 0)), new Vec3(0, -push * 0.05, 0));
            sleep(1);
        }
        double most = 0;
        for (int i = 0; i < 20; i++) {
            for (int end = 0; end < 15; end += 14) beam.pushAt(beam.pieces().get(0).world(new BlockPos(end, 0, 0)), new Vec3(0, -push * 0.05, 0));
            sleep(1);
            most = droop(t, beam, 14);
        }
        sleep(40);
        double after = droop(t, beam, 14);
        t.note("droop", before + " pushed " + most + " after " + after + " with " + push);
        t.expect("in one piece", Bodies.kept(t.level(), "test:dent").size()).is(1);
        t.expect("bends", most - before).above(0.05);
        if (which == 0) t.expect("stays bent", after - before).above(0.05);
        else t.expect("springs back", after - before).below(0.045);   // 碰撞盒差不到两厘米就不重摆
        t.shot("dent " + which, t.at(0, 7, 14), t.at(0, 6, 0));
        if (which != 0) return;
        t.reopen();
        sleep(40);
        t.expect("still bent after reloading", droop(t, Bodies.kept(t.level(), "test:dent").getFirst(), 14)).near(after, 0.03);
    }

    /** 重量按原版硬度，黏液块比石头容易弯得多；脚本都能改。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void materials(TestSite t) {
        RigidBody[] all = new RigidBody[3];
        net.minecraft.world.level.block.Block[] kinds = {Blocks.STONE, Blocks.SLIME_BLOCK, Blocks.OBSIDIAN};
        double[] sink = new double[3];
        for (int i = 0; i < 3; i++) {
            all[i] = Bodies.create(this, t.level()).blocks(CORNER, bar(9, kinds[i])).at(t.at(-4, 6, i * 4 - 4)).keep("test:sag").spawn();
            Joints.fix(this, all[i], null);
        }
        t.expect("stone", all[0].mass()).near(9, 0.01);
        t.expect("slime is light", all[1].mass()).below(1);
        t.expect("obsidian is heavy", all[2].mass()).above(45);
        sleep(60);
        for (int i = 0; i < 3; i++) {
            var p = all[i].pieces().get(0);
            Vec3 tip = p.world(new BlockPos(8, 0, 0)), mid = p.world(new BlockPos(4, 0, 0));
            sink[i] = Bodies.ray(t.level(), mid.add(0, 3, 0), mid.add(0, -3, 0)).point().y - Bodies.ray(t.level(), tip.add(0, 3, 0), tip.add(0, -3, 0)).point().y;
        }
        t.note("sink", sink[0] + " " + sink[1] + " " + sink[2]);
        t.expect("slime hangs", sink[1]).above(0.15);
        t.expect("much more than stone", sink[1]).above(sink[0] * 5);
        t.shot("materials", t.at(0, 8, 14), t.at(0, 6, 0));
        var heavy = Bodies.blockWeight(this, Blocks.STONE, 3);
        sleep(5);
        t.expect("scripts change the weight", all[0].mass()).near(27, 0.1);
        heavy.close();
        sleep(5);
        t.expect("and back", all[0].mass()).near(9, 0.01);
    }

    /** 从高处砸下来：矮的没事，高的砸断。 */
    @Test(sizeX = 48, sizeZ = 48, values = {5, 25})
    @Coroutine
    public void landing(TestSite t, double height) {
        for (int x : new int[]{-5, 5}) t.fill(x, 0, 0, x, 2, 0, Blocks.STONE.defaultBlockState());
        RigidBody bridge = Bodies.create(this, t.level()).blocks(CORNER, bar(11, Blocks.OAK_PLANKS)).at(t.at(-4.5, 3.52, 0.5)).keep("test:bridge").spawn();
        sleep(60);
        var doll = net.minecraft.world.entity.EntityType.COW.create(t.level());
        Vec3 up = t.at(0.5, 4.2 + height, 0.5);
        doll.setPos(up.x, up.y, up.z);
        doll.getAttribute(com.gaodynasty.gdynworld.api.physics.Physics.MASS).setBaseValue(2);
        t.level().addFreshEntity(doll);
        double[] worst = new double[1];
        for (int i = 0; i < 60; i++) {
            sleep(1);
            if (bridge.active()) worst[0] = Math.max(worst[0], bridge.stress());
        }
        int left = bridge.active() ? bridge.pieces().get(0).size() : 0;
        t.note("left", left + " worst " + worst[0]);
        if (height < 10) t.expect("holds", left).is(11);
        else t.expect("breaks", left).below(11);
    }

    /** 船上点 TNT：炸断了也分开。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void blown(TestSite t) {
        var m = bar(21, Blocks.OAK_PLANKS);
        m.put(new BlockPos(10, 1, 0), Blocks.TNT.defaultBlockState());
        RigidBody ship = Bodies.create(this, t.level()).blocks(CORNER, m).at(t.at(-10, 8, 0)).gravityScale(0).keep("test:blown").spawn();
        BlockPiece hull = ship.pieces().get(0);
        List<Bodies.Split> news = splits(ship);
        sleep(2);
        hull.set(new BlockPos(10, 2, 0), Blocks.REDSTONE_BLOCK.defaultBlockState());
        sleep(100);
        t.note("left", hull.size() + " splits " + news.size());
        t.expect("blown in two", news.size()).above(0);
    }
}
