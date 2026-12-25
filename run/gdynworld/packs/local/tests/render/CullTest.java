package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.fx.terrain.Unseen;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 箱子合批、墙后不画：开和关画出来一样，再比谁快。 */
public class CullTest extends ScriptTest {
    @Test(sizeX = 48, sizeZ = 48, timeout = 3000)
    @Coroutine
    public void chests(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        t.level().setDayTime(5000);
        TerrainTest.client(() -> { net.minecraft.client.Minecraft.getInstance().options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF); return 0; });
        Direction[] ways = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        for (int x = 0; x < 24; x++) for (int z = 0; z < 24; z++) {
            BlockState s = switch ((x + z) % 4) {
                case 0 -> Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, ways[x % 4]);
                case 1 -> Blocks.ENDER_CHEST.defaultBlockState().setValue(EnderChestBlock.FACING, ways[z % 4]);
                case 2 -> Blocks.PURPLE_SHULKER_BOX.defaultBlockState();
                default -> Blocks.DECORATED_POT.defaultBlockState();
            };
            t.set(x - 12, 0, z - 12, s);
        }
        t.set(0, 0, -15, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.LEFT));
        t.set(1, 0, -15, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.RIGHT));
        t.set(4, 0, -14, Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.HEAD));
        t.set(4, 0, -13, Blocks.RED_BED.defaultBlockState());
        sleep(40);
        int[][] seen = new int[2][];
        for (int on = 0; on < 2; on++) {
            boolean want = on == 1;
            TerrainTest.client(() -> { GdynClientConfig.setStillBlocks(want); return 0; });
            sleep(20);
            t.shot(want ? "kept" : "vanilla", t.at(2, 9, -22), t.at(2, 0, -8));
            sleep(10);
            seen[on] = TerrainTest.pixels();
            RenderTest.time(t, want ? "kept" : "vanilla", 3);
        }
        t.expect("differs %", TerrainTest.differs(seen[0], seen[1])).below(1);
        var chest = (net.minecraft.world.level.block.entity.ChestBlockEntity) t.level().getBlockEntity(net.minecraft.core.BlockPos.containing(t.at(0, 0.5, -15)));
        t.level().blockEvent(chest.getBlockPos(), Blocks.CHEST, 1, 1);
        sleep(20);
        t.shot("open", t.at(2, 5, -21), t.at(1, 0, -15));
        t.level().blockEvent(chest.getBlockPos(), Blocks.CHEST, 1, 0);
        java.util.function.Supplier<Double> lid = () -> (double) ((net.minecraft.world.level.block.entity.LidBlockEntity) net.minecraft.client.Minecraft.getInstance().level.getBlockEntity(chest.getBlockPos())).getOpenNess(1);
        for (int i = 0; i < 60 && (i < 2 || TerrainTest.client(lid) > 0); i++) sleep(10);   // 客户端的钟比测试的慢
        t.expect("lid shut", TerrainTest.<Double>client(lid)).is(0);
        t.shot("shut", t.at(2, 5, -21), t.at(1, 0, -15));
    }

    @Test(sizeX = 48, sizeZ = 48, timeout = 3000)
    @Coroutine
    public void walls(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        t.level().setDayTime(5000);
        t.fill(-20, 0, 0, 20, 8, 0, Blocks.STONE.defaultBlockState());
        for (int i = 0; i < 150; i++) {
            var e = t.spawn(EntityType.PIG, i % 15 * 2 - 14, 0, 4 + i / 15 * 1.5);
            ((net.minecraft.world.entity.Mob) e).setNoAi(true);
        }
        t.spawn(EntityType.COW, 0, 0, -4);
        sleep(30);
        for (int on = 0; on < 2; on++) {
            boolean want = on == 1;
            TerrainTest.client(() -> { GdynClientConfig.setCullHidden(want); return 0; });
            t.shot(want ? "culled" : "vanilla", t.at(0, 2, -14), t.at(0, 1, 0));
            sleep(10);
            RenderTest.time(t, want ? "culled" : "vanilla", 3);
        }
        t.expect("left out each tick", TerrainTest.<Integer>client(Unseen::skipped)).above(100);
        t.set(3, 1, 0, Blocks.AIR.defaultBlockState());   // 开个洞
        sleep(10);
        t.shot("hole", t.at(3, 1.6, -5), t.at(3, 1.2, 4));
    }
}
