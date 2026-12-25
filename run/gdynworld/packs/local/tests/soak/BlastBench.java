package local.soak;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 爆炸的时间花在哪：破坏方块的射线、实体露出多少的射线、真的拆方块和掉落。 */
public class BlastBench extends ScriptTest {
    @Test(sizeX = 48, sizeZ = 48, timeout = 1200)
    @Coroutine
    public void where(TestSite t) {
        var level = t.level();
        BlockPos o = BlockPos.containing(t.at(0, 0, 0));
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-16, 0, -16), o.offset(16, 14, 16))) level.setBlock(p, Blocks.STONE.defaultBlockState(), 2);
        sleep(5);
        // 地里、地面上各炸，只算射线（没有实体，也不真拆）
        for (int round = 0; round < 3; round++) for (boolean open : new boolean[]{false, true}) {
            long t0 = System.nanoTime();
            for (int i = 0; i < 200; i++) blast(level, o.getX() + i % 14 - 7, o.getY() + (open ? 15.1 : 7.5), o.getZ() + i / 14 - 7).explode();
            if (round == 2) t.note(open ? "rays on the ground, ms each" : "rays buried, ms each", (System.nanoTime() - t0) / 200e6);
        }
        // 旁边堆着没炸的 TNT
        for (int i = 0; i < 200; i++) {
            var tnt = new PrimedTnt(level, o.getX() + i % 10 * 0.5 - 2.5, o.getY() + 15 + i / 100, o.getZ() + i / 10 % 10 * 0.5 - 2.5, null);
            tnt.setFuse(30000);
            tnt.setNoGravity(true);
            level.addFreshEntity(tnt);
        }
        sleep(2);
        for (int round = 0; round < 3; round++) {
            long t0 = System.nanoTime();
            for (int i = 0; i < 20; i++) blast(level, o.getX() + i % 5 - 2, o.getY() + 15.1, o.getZ() + i / 5 - 2).explode();
            if (round == 2) t.note("with 200 TNT around, ms each", (System.nanoTime() - t0) / 20e6);
            for (var e : level.getEntitiesOfClass(PrimedTnt.class, net.minecraft.world.phys.AABB.ofSize(t.at(0, 15, 0), 60, 40, 60))) e.setDeltaMovement(Vec3.ZERO);
        }
        for (var e : level.getEntitiesOfClass(PrimedTnt.class, net.minecraft.world.phys.AABB.ofSize(t.at(0, 15, 0), 60, 40, 60))) e.discard();
        long rays = 0, rest = 0;
        for (int i = 0; i < 40; i++) {
            var e = blast(level, o.getX() + i % 8 * 4 - 14, o.getY() + 14.5, o.getZ() + i / 8 * 5 - 12);
            long a = System.nanoTime();
            e.explode();
            long b = System.nanoTime();
            e.finalizeExplosion(false);
            rays += b - a;
            rest += System.nanoTime() - b;
        }
        t.note("real blast: rays, ms each", rays / 40e6);
        t.note("real blast: breaking and drops, ms each", rest / 40e6);
        t.expect("measured", rays).above(0);
    }

    /** 记下来的和一格一格问的要完全一样：露出多少，挡着各种方块都比。 */
    @Test(sizeX = 32, sizeZ = 32, timeout = 400)
    @Coroutine
    public void same(TestSite t) {
        var level = t.level();
        BlockPos o = BlockPos.containing(t.at(0, 0, 0));
        var random = new java.util.Random(5);
        var kinds = new net.minecraft.world.level.block.Block[]{Blocks.STONE, Blocks.OAK_FENCE, Blocks.STONE_SLAB, Blocks.SHORT_GRASS, Blocks.GLASS, Blocks.OAK_STAIRS, Blocks.POWDER_SNOW, Blocks.CHEST};
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-6, 0, -6), o.offset(6, 6, 6)))
            if (random.nextInt(4) == 0) level.setBlock(p, kinds[random.nextInt(kinds.length)].defaultBlockState(), 2);
        var list = new java.util.ArrayList<PrimedTnt>();
        for (int i = 0; i < 60; i++) {
            var e = new PrimedTnt(level, o.getX() + random.nextDouble() * 12 - 6, o.getY() + random.nextDouble() * 6, o.getZ() + random.nextDouble() * 12 - 6, null);
            e.setFuse(30000);
            e.setNoGravity(true);
            level.addFreshEntity(e);
            list.add(e);
        }
        sleep(2);
        int wrong = 0, partly = 0;
        for (int n = 0; n < 20; n++) {
            Vec3 c = new Vec3(o.getX() + random.nextDouble() * 6 - 3, o.getY() + random.nextDouble() * 5, o.getZ() + random.nextDouble() * 6 - 3);
            float[] plain = new float[list.size()];
            for (int i = 0; i < plain.length; i++) plain[i] = Explosion.getSeenPercent(c, list.get(i));   // 不在爆炸里：原版的算法
            com.gaodynasty.gdynworld.internal.world.BlastCache.begin(level, c.x, c.y, c.z, 4);
            for (int i = 0; i < plain.length; i++) {
                if (Explosion.getSeenPercent(c, list.get(i)) != plain[i]) wrong++;
                if (plain[i] > 0 && plain[i] < 1) partly++;
            }
            com.gaodynasty.gdynworld.internal.world.BlastCache.end(level);
        }
        list.forEach(PrimedTnt::discard);
        t.expect("partly hidden cases", partly).above(100);
        t.expect("differences from vanilla", wrong).is(0);
    }

    private static Explosion blast(net.minecraft.world.level.Level level, double x, double y, double z) {
        return new Explosion(level, null, x, y, z, 4, false, Explosion.BlockInteraction.DESTROY);
    }
}
