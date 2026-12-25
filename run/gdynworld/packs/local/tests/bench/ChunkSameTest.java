package bench;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.chunk.SectionPack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;

import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 区块的各个开关打开以后：地形和原版一样，存下去的和原版一样，读回来还是那些。 */
public class ChunkSameTest extends ScriptTest {
    static final int R = 6, SIDE = 2 * R + 1;
    static final String FAST = "n32+par+noise+io+ahead";

    /** 一片地做到某一步，每格的方块编号。 */
    static int[][] blocks(ChunkTest.Lab lab, ChunkStatus status) {
        var source = lab.level.getChunkSource();
        var all = new ArrayList<CompletableFuture<ChunkResult<ChunkAccess>>>();
        for (int i = 0; i < SIDE * SIDE; i++) all.add(source.getChunkFuture(i % SIDE - R, i / SIDE - R, status, true));
        lab.server.managedBlock(() -> {
            source.pollTask();
            return all.stream().allMatch(CompletableFuture::isDone);
        });
        var out = new int[all.size()][];
        for (int i = 0; i < out.length; i++) out[i] = read(all.get(i).join().orElse(null));
        return out;
    }

    static int[] read(ChunkAccess c) {
        var out = new int[c.getSectionsCount() * 4096 + 256];
        int n = 0;
        for (var s : c.getSections()) for (int i = 0; i < 4096; i++) out[n++] = Block.getId(s.getBlockState(i & 15, i >> 8, i >> 4 & 15));
        for (int i = 0; i < 256; i++) out[n++] = c.getNoiseBiome(i & 3, i >> 2, 0).unwrapKey().orElseThrow().location().hashCode();
        return out;
    }

    /** 有几格不一样。 */
    static long diff(int[][] a, int[][] b) {
        long n = 0;
        for (int i = 0; i < a.length; i++) for (int j = 0; j < a[i].length; j++) if (a[i][j] != b[i][j]) n++;
        return n;
    }

    static int[][] world(TestSite t, String mode, ChunkStatus status) {
        ChunkModes.set(mode);
        var lab = new ChunkTest.Lab(t, 20261224);
        ChunkModes.apply();
        var out = blocks(lab, status);
        lab.close();
        ChunkModes.set("vanilla");
        ChunkModes.apply();
        return out;
    }

    /** 装饰以前的每一步不看先后，必须一格不差。 */
    @Test(sizeX = 4, sizeZ = 4, timeout = 4000)
    public void terrain(TestSite t) {
        t.expect("different blocks", diff(world(t, "vanilla", ChunkStatus.CARVERS), world(t, FAST, ChunkStatus.CARVERS))).is(0);
    }

    /** 装饰会伸进邻居，几个一起做也要和排着队做的一样。先后不同偶尔会差几格，原版也会。 */
    @Test(sizeX = 4, sizeZ = 4, timeout = 4000)
    public void decoration(TestSite t) {
        long fast = diff(world(t, "vanilla", ChunkStatus.FEATURES), world(t, FAST, ChunkStatus.FEATURES));
        t.note("different blocks", fast);
        t.expect("share of blocks", (double) fast / (SIDE * SIDE * 98304L)).below(0.0001);
    }

    /** 存：后台打包的和原版的一模一样。读：卸掉再从盘里读回来还是那些方块。 */
    @Test(sizeX = 4, sizeZ = 4, timeout = 4000)
    @Coroutine
    public void saves(TestSite t) {
        ChunkModes.set("n16+io");
        ChunkModes.apply();
        var lab = new ChunkTest.Lab(t, 20261224);
        var before = blocks(lab, ChunkStatus.FULL);
        int wrong = 0;
        for (int x = -R; x <= R; x++) {
            var chunk = lab.level.getChunk(x, 0);
            chunk.setBlockState(new BlockPos(x * 16 + 3, 100, 3), net.minecraft.world.level.block.Blocks.GOLD_BLOCK.defaultBlockState(), false);
            before[(0 + R) * SIDE + x + R] = read(chunk);
            CompoundTag plain = ChunkSerializer.write(lab.level, chunk);
            SectionPack.begin();
            CompoundTag packed = ChunkSerializer.write(lab.level, chunk);
            SectionPack.send(packed);
            SectionPack.end();
            SectionPack.finish(packed);
            if (!plain.equals(packed)) wrong++;
        }
        t.expect("chunks packed differently", wrong).is(0);
        var source = lab.level.getChunkSource();
        for (int i = 0; i < 200 && source.getLoadedChunksCount() > 0; i++) sleep(1);
        t.expect("chunks still loaded", source.getLoadedChunksCount()).is(0);
        lab.clear();
        t.expect("different blocks after reading back", diff(before, blocks(lab, ChunkStatus.FULL))).is(0);
        t.note("read back", lab.read);
        lab.close();
        ChunkModes.set("vanilla");
    }

    /** 单项各省多少：地形噪声这一步的总时间，主线程存一个区块、读一个区块的时间。 */
    @Test(sizeX = 4, sizeZ = 4, timeout = 4000)
    public void parts(TestSite t) {
        if (!t.benching()) return;
        var noise = new double[2];
        world(t, "vanilla", ChunkStatus.NOISE);
        for (int i = 0; i < 8; i++) {
            int on = i % 4 == 1 || i % 4 == 2 ? 1 : 0;
            ChunkModes.set(on == 1 ? "n4+noise" : "vanilla");
            ChunkModes.apply();
            var lab = new ChunkTest.Lab(t, 5);
            blocks(lab, ChunkStatus.BIOMES);
            long from = System.nanoTime();
            blocks(lab, ChunkStatus.NOISE);
            noise[on] += (System.nanoTime() - from) / 4e6;
            lab.close();
        }
        t.note("noise step, 169 chunks", "%.0f -> %.0f ms".formatted(noise[0], noise[1]));
        ChunkModes.set("n4+io");
        ChunkModes.apply();
        var lab = new ChunkTest.Lab(t, 5);
        blocks(lab, ChunkStatus.FULL);
        var time = new double[4];
        var chunks = new ArrayList<ChunkAccess>();
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) chunks.add(lab.level.getChunk(x, z));
        for (int round = 0; round < 12; round++) for (var c : chunks) {
            long a = System.nanoTime();
            CompoundTag plain = ChunkSerializer.write(lab.level, c);
            long b = System.nanoTime();
            SectionPack.begin();
            CompoundTag packed = ChunkSerializer.write(lab.level, c);
            SectionPack.send(packed);
            SectionPack.end();
            long d = System.nanoTime();
            SectionPack.finish(packed);
            if (round >= 6) {
                time[0] += (b - a) / 6e3 / chunks.size();
                time[1] += (d - b) / 6e3 / chunks.size();
            }
        }
        t.note("main thread per saved chunk", "%.0f -> %.0f us".formatted(time[0], time[1]));
        lab.close();
        ChunkModes.set("vanilla");
    }
}
