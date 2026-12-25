package world;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.*;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;

import java.util.Random;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 红石整片计算：强度和原版一格不差，而且快。 */
public class RedstoneTest extends ScriptTest {
    private static final int W = 16;

    /** 两块一样的乱搭线路，一块原版算、一块整片算，扳同样的拉杆、挖同样的线，每次都比。 */
    @Test(sizeX = 48, sizeZ = 24, timeout = 2000, values = {1, 2, 3, 4, 5, 6})
    @Coroutine
    public void sameAsVanilla(TestSite t, double seed) {
        own(() -> GdynServerConfig.setFastRedstone(true));
        BlockPos a = t.block(-20, 0, -8), b = t.block(4, 0, -8);
        Random r = new Random((long) seed);
        BlockState[][][] plan = new BlockState[W][5][W];
        for (int x = 0; x < W; x++) for (int z = 0; z < W; z++) {
            int h = r.nextInt(3);
            for (int y = 0; y < h; y++) plan[x][y][z] = (r.nextInt(4) == 0 ? Blocks.GLASS : Blocks.STONE).defaultBlockState();
            int k = r.nextInt(40);
            plan[x][h][z] = k < 27 ? Blocks.REDSTONE_WIRE.defaultBlockState()
                    : k < 29 ? Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR)
                    : k < 31 ? Blocks.REDSTONE_LAMP.defaultBlockState()
                    : k < 33 ? Blocks.REPEATER.defaultBlockState().setValue(RepeaterBlock.FACING, Direction.from2DDataValue(r.nextInt(4)))
                    : k < 34 ? Blocks.REDSTONE_TORCH.defaultBlockState()
                    : null;
        }
        for (int side = 0; side < 2; side++) {
            GdynServerConfig.setFastRedstone(side == 1);
            BlockPos o = side == 0 ? a : b;
            for (int y = 0; y < 5; y++) for (int x = 0; x < W; x++) for (int z = 0; z < W; z++)
                if (plan[x][y][z] != null) t.level().setBlock(o.offset(x, y, z), plan[x][y][z], 3);
        }
        int wrong = 0, lit = 0;
        for (int step = 0; step < 40; step++) {
            int x = r.nextInt(W), z = r.nextInt(W), y = 4;
            while (y > 0 && t.level().getBlockState(a.offset(x, y, z)).isAir()) y--;
            boolean dig = step % 5 == 4;
            for (int side = 0; side < 2; side++) {
                GdynServerConfig.setFastRedstone(side == 1);
                BlockPos p = (side == 0 ? a : b).offset(x, y, z);
                BlockState s = t.level().getBlockState(p);
                if (s.getBlock() instanceof LeverBlock lever) lever.pull(s, t.level(), p, null);
                else if (s.is(Blocks.REDSTONE_WIRE)) t.level().setBlock(p, (dig ? Blocks.AIR : Blocks.REDSTONE_BLOCK).defaultBlockState(), 3);
                else if (s.is(Blocks.REDSTONE_BLOCK)) t.level().setBlock(p, Blocks.REDSTONE_WIRE.defaultBlockState(), 3);
                // 火把和中继器到点动的时候也要各算各的，所以一边一边等它停下来
                if (s.is(Blocks.REDSTONE_WIRE) || s.is(Blocks.LEVER) || s.is(Blocks.REDSTONE_BLOCK)) sleep(1);
            }
            int[] now = compare(t, a, b);
            wrong += now[0];
            lit += now[1];
        }
        t.note("lit wires seen", lit);
        t.expect("some wires were lit", lit).above(100);
        t.expect("wires with another strength", wrong).below(1);
    }

    /** 只比强度该由周围直接决定的那些：对着整片算的那块，问原版每根线该是多少。 */
    private static int[] compare(TestSite t, BlockPos a, BlockPos b) {
        int wrong = 0, lit = 0;
        for (int side = 0; side < 2; side++) for (int x = 0; x < W; x++) for (int y = 0; y < 5; y++) for (int z = 0; z < W; z++) {
            BlockPos p = (side == 0 ? a : b).offset(x, y, z);
            BlockState s = t.level().getBlockState(p);
            if (!s.is(Blocks.REDSTONE_WIRE)) continue;
            int power = s.getValue(RedStoneWireBlock.POWER);
            if (side == 1 && power > 0) lit++;
            if (side == 1 && power != vanilla(t, p)) wrong++;
        }
        return new int[]{wrong, lit};
    }

    private static int vanilla(TestSite t, BlockPos p) {
        try {
            var m = RedStoneWireBlock.class.getDeclaredMethod("calculateTargetStrength", net.minecraft.world.level.Level.class, BlockPos.class);
            m.setAccessible(true);
            return (int) m.invoke(Blocks.REDSTONE_WIRE, t.level(), p);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 没有火把和中继器的线路，两边从头到尾该一模一样，灯也一样。 */
    @Test(sizeX = 48, sizeZ = 24, timeout = 1000, values = {11, 12, 13, 14, 15, 16})
    @Coroutine
    public void sameWithoutDelays(TestSite t, double seed) {
        own(() -> GdynServerConfig.setFastRedstone(true));
        BlockPos[] o = {t.block(-20, 0, -8), t.block(4, 0, -8)};
        int wrong = 0;
        for (int side = 0; side < 2; side++) {
            Random r = new Random((long) seed);
            GdynServerConfig.setFastRedstone(side == 1);
            for (int x = 0; x < W; x++) for (int z = 0; z < W; z++) {
                int h = r.nextInt(3);
                for (int y = 0; y < h; y++) t.level().setBlock(o[side].offset(x, y, z), (r.nextInt(4) == 0 ? Blocks.GLASS : Blocks.STONE).defaultBlockState(), 3);
                int k = r.nextInt(20);
                t.level().setBlock(o[side].offset(x, h, z), (k < 16 ? Blocks.REDSTONE_WIRE : k < 18 ? Blocks.REDSTONE_LAMP : Blocks.AIR).defaultBlockState(), 3);
            }
        }
        Random r = new Random((long) seed + 100);
        for (int step = 0; step < 60; step++) {
            int x = r.nextInt(W), z = r.nextInt(W), y = 4;
            while (y > 0 && t.level().getBlockState(o[0].offset(x, y, z)).isAir()) y--;
            for (int side = 0; side < 2; side++) {
                GdynServerConfig.setFastRedstone(side == 1);
                BlockPos p = o[side].offset(x, y, z);
                BlockState s = t.level().getBlockState(p);
                if (s.is(Blocks.REDSTONE_WIRE)) t.level().setBlock(p, (step % 6 == 5 ? Blocks.AIR : Blocks.REDSTONE_BLOCK).defaultBlockState(), 3);
                else if (s.is(Blocks.REDSTONE_BLOCK)) t.level().setBlock(p, Blocks.REDSTONE_WIRE.defaultBlockState(), 3);
            }
            if (step % 10 == 9) sleep(6);
            for (int i = 0; i < W; i++) for (int j = 0; j < 5; j++) for (int k = 0; k < W; k++) {
                BlockState u = t.level().getBlockState(o[0].offset(i, j, k)), v = t.level().getBlockState(o[1].offset(i, j, k));
                if (u != v && (step % 10 == 9 || !u.is(Blocks.REDSTONE_LAMP))) wrong++;
            }
        }
        t.expect("cells that differ", wrong).below(1);
    }

    /** 铺满线的一层，角上的红石块放下、拿走。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 1000)
    @Coroutine
    public void speed(TestSite t) {
        own(() -> GdynServerConfig.setFastRedstone(true));
        for (int x = -15; x < 15; x++) for (int z = -15; z < 15; z++) t.set(x, 0, z, Blocks.REDSTONE_WIRE.defaultBlockState());
        double[] ms = new double[2];
        BlockPos p = t.block(0, 0, 0);
        for (int round = 0; round < 6; round++) for (int k = 0; k < 2; k++) {
            GdynServerConfig.setFastRedstone(k == 1);
            long before = System.nanoTime();
            for (int i = 0; i < 5; i++) {
                t.level().setBlock(p, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
                t.level().setBlock(p, Blocks.REDSTONE_WIRE.defaultBlockState(), 3);
            }
            if (round > 1) ms[k] += (System.nanoTime() - before) / 1e6 / 20;
            sleep(2);
        }
        t.note("one switch on and off, vanilla / together ms", String.format("%.2f / %.2f", ms[0], ms[1]));
        t.expect("times faster", ms[0] / ms[1]).above(3);
    }
}
