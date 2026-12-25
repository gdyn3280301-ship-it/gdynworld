package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 每格方块坏了几成：地图和船上是同一张表。 */
public class WearTest extends ScriptTest {
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void adds(TestSite t) {
        BlockPos p = BlockPos.containing(t.at(2, 1, 2));
        t.level().setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
        List<Damages.Worn> told = new ArrayList<>();
        own(Damages.WORN.on(told::add));
        Damages.add(t.level(), p, 0.4, false);
        t.expect("ground remembers", Damages.get(t.level(), p)).near(0.4, 0.001);
        Damages.repair(t.level(), p, 0.1);
        t.expect("repaired", Damages.get(t.level(), p)).near(0.3, 0.001);
        Damages.add(t.level(), p, 0.8, false);
        t.expect("breaks at one", t.level().getBlockState(p).isAir());
        t.expect("told twice", told.size()).is(2);
        t.level().setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
        t.expect("a new block is whole", Damages.get(t.level(), p)).is(0.0);
        sleep(1);
    }

    /** 分开以后各带各的伤。 */
    @Test(sizeX = 32, sizeZ = 32)
    @Coroutine
    public void ship(TestSite t) {
        RigidBody b = Bodies.create(this, t.level()).blocks(BreakTest.CORNER, BreakTest.bar(9, Blocks.STONE)).at(t.at(-4, 8, 0)).gravityScale(0).strength(0).keep("test:wear").spawn();
        var p = b.pieces().get(0);
        BlockPos near = p.at(new BlockPos(1, 0, 0)), far = p.at(new BlockPos(7, 0, 0));
        Damages.add(p.level(), near, 0.25, false);
        Damages.add(p.level(), far, 0.5, false);
        t.expect("near", Damages.get(p.level(), near)).near(0.25, 0.001);
        List<Bodies.Split> news = new ArrayList<>();
        own(Bodies.SPLIT.on(news::add));
        sleep(3);
        t.shot("cracks", t.at(0, 8, 0), 9);
        Damages.add(p.level(), p.at(new BlockPos(4, 0, 0)), 1, false);
        sleep(5);
        t.expect("split", news.size()).is(1);
        double sum = 0;
        for (RigidBody x : new RigidBody[]{b, news.get(0).to()}) {
            var q = x.pieces().get(0);
            for (int i = -9; i < 10; i++) sum += Damages.get(q.level(), q.at(new BlockPos(i, 0, 0)));
        }
        t.expect("both halves keep theirs", sum).near(0.75, 0.01);
    }

    /** 炸到没碎的裂了，没开就不裂。 */
    @Test(sizeX = 16, sizeZ = 16, values = {0, 1})
    @Coroutine
    public void blast(TestSite t, double on) {
        own(PhysicsRule.DAMAGE.force(this, on == 1));
        BlockPos c = BlockPos.containing(t.at(0, 2, 0));
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-3, -2, -3), c.offset(3, -1, 3))) t.level().setBlockAndUpdate(p, Blocks.STONE_BRICKS.defaultBlockState());
        t.level().explode(null, c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5, 3, Level.ExplosionInteraction.TNT);
        sleep(2);
        int cracked = 0;
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-3, -2, -3), c.offset(3, -1, 3))) if (Damages.get(t.level(), p) > 0) cracked++;
        t.shot("crater", new Vec3(c.getX(), c.getY(), c.getZ()), 7);
        if (on == 1) t.expect("cracked", cracked).above(3);
        else t.expect("nothing cracked", cracked).is(0);
    }

    /** 裂了的撑不住：好的时候没事，坏了就断。 */
    @Test(sizeX = 32, sizeZ = 32)
    @Coroutine
    public void weak(TestSite t) {
        RigidBody b = Bodies.create(this, t.level(), com.gaodynasty.gdynworld.api.physics.Colliders.box(1, 1, 1))
                .blocks(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(new Vec3(0.5, -0.5, -0.5)), BreakTest.bar(14, Blocks.OAK_PLANKS)).at(t.at(-7, 10, 0)).mass(2000).keep("test:weak").spawn();
        com.gaodynasty.gdynworld.api.physics.Joints.fix(this, b, null);
        List<Bodies.Split> news = new ArrayList<>();
        own(Bodies.SPLIT.on(news::add));
        sleep(20);
        double whole = b.stress();
        t.expect("holds", news.isEmpty() && whole < 1);
        var p = b.pieces().get(0);
        Damages.add(p.level(), p.at(BlockPos.ZERO), 0.9, false);
        sleep(6);
        t.note("stress", whole + " -> " + b.stress());
        t.expect("worse when cracked", b.stress()).above(whole * 1.8);
    }
}
