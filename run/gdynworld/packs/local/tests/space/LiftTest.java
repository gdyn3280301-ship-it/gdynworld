package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Physics;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 方块拿起来变成物体，再放回去；脚本改受力、拦断裂、看受力。 */
public class LiftTest extends ScriptTest {
    private static BlockPos pos(TestSite t, int x, int y, int z) {
        return BlockPos.containing(t.at(x + 0.5, y + 0.5, z + 0.5));
    }

    /** 闲着的十秒后收起来，看一眼、挖一格又都在。带画面时停稳的合起来画，前后拍一张应该一样。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void idleIsPutAway(TestSite t) {
        var level = t.level();
        List<BlockPos> all = new ArrayList<>();
        for (int x = -4; x <= 4; x += 2) for (int z = -4; z <= 4; z += 2) {
            t.fill(x, 0, z, x, 0, z, ((x + z) % 4 == 0 ? Blocks.STONE_BRICKS : Blocks.OAK_PLANKS).defaultBlockState());
            all.add(pos(t, x, 0, z));
        }
        List<RigidBody> made = Bodies.lift(this, level, all, b -> b.keep("test:idle"));
        t.expect("25 bodies", made.size()).is(25);
        var hidden = com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel.of(level);
        int before = hidden.awake();
        sleep(10);
        t.shot("apart", t.at(0, 6, 11), t.at(0, 0, 0));
        sleep(260);
        t.shot("together", t.at(0, 6, 11), t.at(0, 0, 0));
        t.expect("put away", before - hidden.awake()).above(24.5);
        var piece = made.getFirst().pieces().getFirst();
        var cell = new BlockPos(8, 8, 8);   // 拿起来的小东西排在区块正中间
        t.expect("still there", !piece.get(cell).isAir() && !hidden.getBlockState(piece.at(cell)).isAir());
        piece.set(cell.above(), Blocks.GLASS.defaultBlockState());
        sleep(2);
        t.expect("can build again", piece.size()).is(2);
        made.get(12).velocity(new Vec3(0, 8, 0), Vec3.ZERO);
        sleep(8);
        t.shot("one_flies", t.at(0, 6, 11), t.at(0, 0, 0));
    }

    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void thereAndBack(TestSite t) {
        t.fill(-1, 0, -1, 1, 0, 2, Blocks.OAK_PLANKS.defaultBlockState());
        t.fill(0, 1, 0, 0, 2, 0, Blocks.STONE.defaultBlockState());
        t.fill(6, 0, 0, 6, 0, 0, Blocks.GOLD_BLOCK.defaultBlockState());
        var level = t.level();
        level.setBlockAndUpdate(pos(t, 1, 1, 0), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        level.setBlockAndUpdate(pos(t, 0, 1, 1), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH));
        ((Container) level.getBlockEntity(pos(t, 1, 1, 0))).setItem(3, new ItemStack(Items.DIAMOND, 7));
        List<BlockPos> all = new ArrayList<>();
        BlockPos.betweenClosed(pos(t, -2, 0, -2), pos(t, 7, 3, 3)).forEach(p -> all.add(p.immutable()));
        List<RigidBody> made = Bodies.lift(this, level, all, b -> b.keep("test:lifted"));
        t.expect("two clumps", made.size()).is(2);
        RigidBody b = made.stream().max(java.util.Comparator.comparingDouble(RigidBody::mass)).orElseThrow();
        t.expect("world is empty", level.getBlockState(pos(t, 0, 0, 0)).isAir() && level.getBlockState(pos(t, 0, 1, 1)).isAir());
        t.expect("sixteen blocks", b.pieces().getFirst().size()).is(16);
        sleep(20);
        t.expect("did not jump", b.position().distanceTo(t.at(0, 0, 0))).below(1.2);
        // 转四分之一圈，再歪一点，放在别处
        b.teleport(t.at(-5.3, 0.2, 0.3), new Quaterniond().rotateY(Math.PI / 2 + 0.2).rotateX(0.1));
        sleep(1);
        t.expect("lands", Bodies.land(b) == Bodies.Landing.DONE);
        t.expect("body is gone", !b.active());
        BlockPos chest = null;
        for (BlockPos p : BlockPos.betweenClosed(pos(t, -12, -1, -8), pos(t, 3, 5, 8))) if (level.getBlockState(p).is(Blocks.CHEST)) chest = p.immutable();
        t.expect("chest is back", chest != null);
        t.expect("diamonds inside", ((Container) level.getBlockEntity(chest)).getItem(3).getCount()).is(7);
        t.expect("chest turned too", level.getBlockState(chest).getValue(ChestBlock.FACING) == Direction.EAST);
        sleep(5);
        t.expect("nothing spilled", level.getEntitiesOfClass(ItemEntity.class, new AABB(t.at(-12, -2, -12), t.at(12, 8, 12))).size()).is(0);
        // 放不下就什么都不变
        RigidBody gold = made.stream().filter(RigidBody::active).findFirst().orElseThrow();
        t.fill(4, -1, -3, 9, 4, 3, Blocks.STONE.defaultBlockState());
        t.expect("no room", Bodies.land(gold) == Bodies.Landing.BLOCKED);
        t.expect("still a body", gold.active());
    }

    /** 空气力能取消；断裂能拦；一点上的力让结构吃力；受力读得到。 */
    @Test(sizeX = 24, sizeZ = 32)
    @Coroutine
    public void edits(TestSite t) {
        java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> beam = new java.util.HashMap<>();
        for (int x = -5; x <= 5; x++) beam.put(new BlockPos(x, 0, 0), Blocks.OAK_PLANKS.defaultBlockState());
        var corner = new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5));
        RigidBody a = Bodies.create(this, t.level()).blocks(corner, beam).at(t.at(0, 60, -6)).spawn(), b = Bodies.create(this, t.level()).blocks(corner, beam).at(t.at(0, 60, 6)).spawn();
        var air = own(Bodies.AIR_FORCE.on(f -> {
            if (f.body() == a) f.scale(0);
        }));
        sleep(40);
        t.expect("no air on it", a.velocity().y).near(-38.26, 0.3);
        t.expect("air holds the other", b.velocity().y).above(-30);
        air.close();
        b.close();
        a.teleport(t.at(0, 1.01, 0), new Quaterniond());
        a.velocity(Vec3.ZERO, Vec3.ZERO);
        a.loads();
        sleep(20);
        double sum = 0;
        for (var l : a.loads()) sum += l.force().y;
        t.expect("ground carries its weight", sum / (a.mass() * a.gravity())).between(0.9, 1.1);
        double calm = a.stress();
        int[] asked = {0};
        var guard = own(Bodies.BREAKING.on(x -> {
            if (x.body() != a) return;
            asked[0]++;
            x.deny();
        }));
        // 中间往下压，两头往上提
        var push = Physics.attach(a, (body, out) -> {
            var p = body.rigid().pose();
            out.force(p.world(new Vec3(0, 0, 0)), new Vec3(0, -4000, 0));
            for (int s = -1; s <= 1; s += 2) out.force(p.world(new Vec3(s * 5, 0, 0)), new Vec3(0, 2000, 0));
        });
        sleep(20);
        t.expect("feels it", a.stress()).above(Math.max(1, calm * 3));
        t.expect("asked before breaking", asked[0]).above(0);
        t.expect("held together", a.pieces().getFirst().size()).is(11);
        guard.close();
        sleep(10);
        t.expect("then it snaps", a.pieces().getFirst().size()).below(11);
        push.close();
    }
}
