package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaterniond;

import java.util.HashMap;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 别的模组打一条射线再写方块，几种常见写法都要落在船上，不能落进真世界。 */
public class RayPlaceTest extends ScriptTest {
    private static BlockHitResult ray(TestSite t, Vec3 from, Vec3 to) {
        return t.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
    }

    private static int dirt(BlockPiece p) {
        int n = 0;
        for (BlockPos c : BlockPos.betweenClosed(-4, -1, -4, 4, 3, 4)) if (p.get(c).is(Blocks.DIRT)) n++;
        return n;
    }

    @Test
    @Coroutine
    public void lands(TestSite t) {
        Map<BlockPos, net.minecraft.world.level.block.state.BlockState> m = new HashMap<>();
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) m.put(new BlockPos(x, 0, z), Blocks.OAK_PLANKS.defaultBlockState());
        RigidBody ship = Bodies.create(this, t.level(), Colliders.Shape.NONE).blocks(new Pose(new Vec3(-0.5, -0.5, -0.5)), m).at(t.at(0.3, 4, 0.2))
                .rotation(new Quaterniond().rotateY(0.6).rotateX(0.25)).gravityScale(0).spawn();
        sleep(5);
        BlockPiece deck = ship.pieces().get(0);
        // 一：命中的格子加朝向
        Vec3 a = deck.world(new BlockPos(2, 0, 2));
        BlockHitResult h = ray(t, a.add(0, 3, 0), a);
        t.level().setBlockAndUpdate(h.getBlockPos().relative(h.getDirection()), Blocks.DIRT.defaultBlockState());
        t.expect("by cell", deck.get(new BlockPos(2, 1, 2)).is(Blocks.DIRT));
        // 二：落点往回一点再取整
        Vec3 b = deck.world(new BlockPos(-2, 0, 1)), down = new Vec3(0, -1, 0);
        h = ray(t, b.add(0, 3, 0), b);
        t.level().setBlockAndUpdate(BlockPos.containing(h.getLocation().subtract(down.scale(0.1))), Blocks.DIRT.defaultBlockState());
        t.expect("by location, backed off", deck.get(new BlockPos(-2, 1, 1)).is(Blocks.DIRT));
        // 三：落点直接取整
        Vec3 c = deck.world(new BlockPos(0, 0, -2));
        h = ray(t, c.add(0, 3, 0), c);
        t.level().setBlockAndUpdate(BlockPos.containing(h.getLocation()), Blocks.DIRT.defaultBlockState());
        t.expect("by location", deck.get(new BlockPos(0, 1, -2)).is(Blocks.DIRT));
        t.expect("three on the ship", dirt(deck)).is(3);
        // 四：按落点拆
        Vec3 d = deck.world(new BlockPos(3, 0, -3));
        h = ray(t, d.add(0, 3, 0), d);
        t.level().destroyBlock(BlockPos.containing(h.getLocation()), false);
        t.expect("digs by location", deck.get(new BlockPos(3, 0, -3)).isAir());
        // 五：模型零件
        RigidBody box = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(6, 4, 0)).gravityScale(0).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        sleep(3);
        h = ray(t, t.at(6, 7, 0), t.at(6, 4, 0));
        t.level().setBlockAndUpdate(h.getBlockPos().relative(h.getDirection()), Blocks.DIRT.defaultBlockState());
        sleep(2);
        t.expect("on a model", box.pieces().size() == 1 && dirt(box.pieces().get(0)) == 1);
        // 过了这一刻，往船旁边的真世界写还是真世界
        BlockPos real = BlockPos.containing(t.at(0, 5, 0));
        t.level().setBlockAndUpdate(real, Blocks.GLASS.defaultBlockState());
        t.expect("later writes stay in the world", t.level().getBlockState(real).is(Blocks.GLASS));
        t.level().removeBlock(real, false);
        int lost = 0;
        for (BlockPos p : BlockPos.betweenClosed(t.block(-7, 1, -7), t.block(8, 9, 7))) if (t.level().getBlockState(p).is(Blocks.DIRT)) lost++;
        t.expect("nothing in the real world", lost).is(0);
    }
}
