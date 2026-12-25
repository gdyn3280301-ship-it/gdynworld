package render;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 无缝纹理：玻璃、玻璃板、砂岩、书架挨着的地方没有边框。 */
public class JoinedTest extends ScriptTest {
    static void joined(boolean on) {
        TerrainTest.client(() -> {
            GdynClientConfig.setJoinedTextures(on);
            return 0;
        });
    }

    /** {@code rows} 从上到下，点是空的。 */
    static List<BlockPos> wall(TestSite t, int x, int y, int z, Block block, String... rows) {
        var out = new ArrayList<BlockPos>();
        for (int r = 0; r < rows.length; r++) for (int i = 0; i < rows[r].length(); i++) if (rows[r].charAt(i) != '.') {
            t.set(x - i, y + rows.length - 1 - r, z, block.defaultBlockState());
            out.add(t.block(x - i, y + rows.length - 1 - r, z));
        }
        for (BlockPos p : out) t.level().setBlock(p, Block.updateFromNeighbourShapes(t.level().getBlockState(p), t.level(), p), 3);
        return out;
    }

    /** 这一面用了哪些贴图。 */
    static String sprites(BlockPos at, Direction side) {
        return TerrainTest.client(() -> {
            var mc = Minecraft.getInstance();
            BlockState s = mc.level.getBlockState(at);
            var model = mc.getBlockRenderer().getBlockModel(s);
            var data = model.getModelData(mc.level, at, s, mc.level.getModelData(at));
            return model.getQuads(s, side, RandomSource.create(42), data, null).stream().map(q -> q.getSprite().contents().name().getPath()).sorted().collect(Collectors.joining(" "));
        });
    }

    @Test(sizeX = 40, sizeZ = 40, timeout = 4000)
    @Coroutine
    public void walls(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        t.level().setDayTime(5000);
        sleep(20);
        wall(t, 9, 0, 0, Blocks.GLASS, "#####", "##.##", "#####", "####.");
        wall(t, 3, 0, 0, Blocks.LIGHT_BLUE_STAINED_GLASS, "###", "###", "##.", "###");
        wall(t, 0, 0, 0, Blocks.RED_STAINED_GLASS, "###", "###", "###", "###");
        wall(t, -4, 0, 0, Blocks.GLASS_PANE, "#####", "##.##", "#####", "####.");
        wall(t, 9, 5, 0, Blocks.SANDSTONE, "#####", "##.##", "#####");
        wall(t, 3, 5, 0, Blocks.RED_SANDSTONE, "####", "####", "####");
        wall(t, -2, 5, 0, Blocks.BOOKSHELF, "####", "####", "#.##");
        wall(t, -7, 5, 0, Blocks.TINTED_GLASS, "###", "###", "###");
        // 拐角：两面玻璃墙、两面砂岩墙
        for (int y = 0; y < 3; y++) for (int i = 0; i < 4; i++) {
            t.set(5 - i, y, -8, Blocks.GLASS.defaultBlockState());
            t.set(5, y, -8 - i, Blocks.GLASS.defaultBlockState());
            t.set(-1 - i, y, -8, Blocks.SANDSTONE.defaultBlockState());
            t.set(-1, y, -8 - i, Blocks.SANDSTONE.defaultBlockState());
        }
        sleep(20);
        for (int i = 0; i < 2; i++) {
            boolean on = i == 0;
            joined(on);
            String n = on ? "joined " : "vanilla ";
            t.shot(n + "glass", t.at(4, 2, -6.5), t.at(4, 2, 0));
            t.shot(n + "panes", t.at(-6, 2, -5), t.at(-6, 2, 0));
            t.shot(n + "stone", t.at(4, 6.5, -6.5), t.at(4, 6.5, 0));
            t.shot(n + "shelves", t.at(-5, 6.5, -6), t.at(-5, 6.5, 0));
            t.shot(n + "corner", t.at(1.5, 4.5, -14), t.at(1.5, 1, -8));
            t.shot(n + "far", t.at(1, 6, -26), t.at(0, 4, 0));
        }
        t.expect("off is vanilla", sprites(t.block(8, 3, 0), Direction.NORTH).equals("block/glass"));
        joined(true);
        // 朝北看，贴图左边是世界的东
        t.note("top left", sprites(t.block(9, 3, 0), Direction.NORTH));
        t.note("inner corner", sprites(t.block(8, 1, 0), Direction.NORTH));
        t.expect("inner corner keeps its dot", sprites(t.block(8, 1, 0), Direction.NORTH).contains("joined/16/"));
        t.expect("middle of a wall", sprites(t.block(-1, 1, 0), Direction.NORTH).equals("joined/15/minecraft/block/red_stained_glass"));
        t.expect("other colours do not join", sprites(t.block(0, 1, 0), Direction.NORTH).equals("joined/14/minecraft/block/red_stained_glass"));
        t.expect("sandstone under sandstone", sprites(t.block(9, 5, 0), Direction.NORTH).equals("joined/4/minecraft/block/sandstone"));
        t.expect("sandstone on top", sprites(t.block(9, 7, 0), Direction.NORTH).equals("block/sandstone"));
        t.expect("bookshelf between two", sprites(t.block(-3, 7, 0), Direction.NORTH).equals("joined/3/minecraft/block/bookshelf"));
        CelestialTest.set("enabled", 1);
        sleep(60);
        t.shot("celestial glass", t.at(4, 2, -6.5), t.at(4, 2, 0));
        t.shot("celestial stone", t.at(4, 6.5, -6.5), t.at(4, 6.5, 0));
        CelestialTest.set("enabled", 0);
    }

    /** 拿起来、歪着放的一块也一样。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 2000)
    @Coroutine
    public void carried(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        joined(true);
        t.level().setDayTime(5000);
        var cells = wall(t, 4, 3, 0, Blocks.GLASS, "####", "#.##", "####");
        cells.addAll(wall(t, 0, 3, 0, Blocks.SANDSTONE, "###", "###", "###"));
        cells.addAll(wall(t, -3, 3, 0, Blocks.BOOKSHELF, "###", "###", "###"));
        sleep(20);
        t.shot("before", t.at(0, 4.5, -8), t.at(0, 4.5, 0));
        var body = Bodies.lift(this, t.level(), cells, b -> b.keep("test:joined")).getFirst();
        sleep(3);
        t.shot("lifted", t.at(0, 4.5, -8), t.at(0, 4.5, 0));
        sleep(60);
        t.shot("fallen", t.at(0, 6, -9), body.position());
    }

    /** 建一个区段多花多少。整段都是会连的方块是最坏的情况。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 4000)
    @Coroutine
    public void cost(TestSite t) {
        if (t.eye() == null) return;
        var corner = SectionPos.of(t.block(0, 0, 0)).offset(0, 1, 0);
        var mixes = List.of(new Object[]{"stone", Blocks.STONE, 3}, new Object[]{"sandstone", Blocks.SANDSTONE, 3}, new Object[]{"glass", Blocks.GLASS, 2}, new Object[]{"glass full", Blocks.GLASS, 1});
        for (var mix : mixes) {
            var o = corner.origin();
            for (int i = 0; i < 4096; i++) {
                int x = i & 15, y = i >> 8, z = i >> 4 & 15;
                boolean put = (int) mix[2] == 1 || (x / 3 + y / 4 + z / 3) % (int) mix[2] == 0;
                t.level().setBlock(o.offset(x, y, z), (put ? (Block) mix[1] : Blocks.AIR).defaultBlockState(), 2);
            }
            sleep(20);
            joined(false);
            time(corner, 60);
            joined(true);
            time(corner, 60);
            double off = 1E9, on = 1E9;
            for (int r = 0; r < 4; r++) {
                joined(false);
                off = Math.min(off, time(corner, 60));
                joined(true);
                on = Math.min(on, time(corner, 60));
            }
            t.note("section of " + mix[0], String.format(java.util.Locale.ROOT, "%.3f -> %.3f ms", off, on));
        }
        for (int i = 0; i < 4096; i++) t.level().setBlock(corner.origin().offset(i & 15, i >> 8, i >> 4 & 15), Blocks.AIR.defaultBlockState(), 2);
    }

    static double time(SectionPos at, int times) {
        return TerrainTest.client(() -> {
            var mc = Minecraft.getInstance();
            var compiler = new SectionCompiler(mc.getBlockRenderer(), mc.getBlockEntityRenderDispatcher());
            var region = new RenderRegionCache().createRegion(mc.level, at);
            var pack = new SectionBufferBuilderPack();
            double[] all = new double[times];
            for (int i = 0; i < times; i++) {
                long from = System.nanoTime();
                var made = compiler.compile(at, region, VertexSorting.DISTANCE_TO_ORIGIN, pack);
                all[i] = (System.nanoTime() - from) / 1.0E6;
                made.release();
                pack.clearAll();
            }
            pack.close();
            java.util.Arrays.sort(all);
            return all[0];   // 机器上常有别的活，最快的那次最说明问题
        });
    }
}
