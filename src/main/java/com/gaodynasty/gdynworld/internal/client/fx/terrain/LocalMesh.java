package com.gaodynasty.gdynworld.internal.client.fx.terrain;

import com.gaodynasty.gdynworld.internal.client.fx.TerrainMaterials;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import java.util.LinkedHashMap;

/** Reuse CPU tessellation of ordinary, static cubes. Every compile still lets vanilla
 * visit every block, build visibility, enumerate block entities and sort transparency.
 * Cache only the raw, section-local BLOCK stream before MeshRuns applies offsets. */
public final class LocalMesh {
    public interface Stream {
        int gdynworld$mark();
        byte[] gdynworld$copy(int mark);
        void gdynworld$append(byte[] raw);
    }
    private record Mesh(Object model, int material, byte[] data) {}
    private static final class Tile {
        final BlockState[] states = new BlockState[216];
        final byte[] light = new byte[216];
        final Mesh[] meshes = new Mesh[64];
        boolean safe = true;

        // A full cube's AO samples extend one block in every direction.
        Tile(RenderChunkRegion view, BlockPos pos, Tile old) {
            int x0 = pos.getX() & ~3, y0 = pos.getY() & ~3, z0 = pos.getZ() & ~3;
            var at = new BlockPos.MutableBlockPos();
            boolean same = old != null && old.safe;
            int i = 0;
            for (int y = -1; y <= 4; y++) for (int z = -1; z <= 4; z++) for (int x = -1; x <= 4; x++) {
                at.set(x0+x, y0+y, z0+z);
                BlockState state = view.getBlockState(at);
                if (state.getBlock().hasDynamicShape() || state.hasBlockEntity()) { safe = false; return; }
                states[i] = state;
                light[i] = (byte)(view.getBrightness(LightLayer.SKY, at) << 4 | view.getBrightness(LightLayer.BLOCK, at));
                if (same && (state != old.states[i] || light[i] != old.light[i])) same = false;
                i++;
            }
            if (same) System.arraycopy(old.meshes, 0, meshes, 0, 64);
        }
    }

    private static final class Build {
        final long key;
        final int epoch;
        final Tile[] previous, next = new Tile[64];
        int bytes;
        Build(long key, int epoch, Tile[] previous) {
            this.key = key; this.epoch = epoch; this.previous = previous;
        }
    }

    private static final ThreadLocal<Build> CURRENT = new ThreadLocal<>();
    private static final LinkedHashMap<Long,Tile[]> CACHE = new LinkedHashMap<>();
    private static final Tile[] COLD = new Tile[64];
    private static int generation, atlas;
    private static boolean enabled;
    static void refresh() {
        boolean use = Regions.on() && GdynClientConfig.localMesh();
        int version = com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas.generation();
        if (use != enabled || version != atlas) {
            enabled = use;
            atlas = version;
            clear();
        }
    }

    public static synchronized void clear() { CACHE.clear(); generation++; }

    public static void begin(SectionPos section) {
        CURRENT.remove();
        if (!Regions.on() || !GdynClientConfig.localMesh() || TerrainMaterials.hasFaceRules()) return;
        long key = section.asLong();
        synchronized (LocalMesh.class) {
            Tile[] prior = CACHE.get(key);
            if (prior == null) {
                CACHE.put(key, COLD);
                if (CACHE.size() > 48) CACHE.pollFirstEntry();
            } else CURRENT.set(new Build(key, generation, prior));
        }
    }

    public static void finish() {
        Build b = CURRENT.get();
        if (b == null) return;
        CURRENT.remove();
        synchronized (LocalMesh.class) {
            if (b.epoch != generation || CACHE.get(b.key) != b.previous) return;
            CACHE.remove(b.key);
            CACHE.put(b.key, b.next);
        }
    }

    public static boolean render(BlockRenderDispatcher dispatcher, BlockState state, BlockPos pos,
            net.minecraft.world.level.BlockAndTintGetter level, com.mojang.blaze3d.vertex.VertexConsumer consumer,
            ModelData data, RenderType type, int material, Runnable draw) {
        Build b = CURRENT.get();
        if (b == null || b.bytes >= 262144 || type != RenderType.solid() || data != ModelData.EMPTY
                || !(level instanceof RenderChunkRegion view) || !(consumer instanceof Stream stream)
                || state.getBlock().getClass() != Block.class || !state.isSolidRender(view,pos)
                || SectionPos.asLong(pos) != b.key) return false;
        var model = dispatcher.getBlockModel(state);
        if (model.getClass() != SimpleBakedModel.class || state.hasOffsetFunction()) return false;
        int mark = stream.gdynworld$mark();
        if (mark < 0) return false;
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        int index = (x >> 2 & 3) | (z & 12) | ((y & 12) << 2);
        Tile tile = b.next[index];
        if (tile == null) b.next[index] = tile = new Tile(view, pos, b.previous[index]);
        if (!tile.safe) return false;
        int cell = (x & 3) | ((z & 3) << 2) | ((y & 3) << 4);
        Mesh mesh = tile.meshes[cell];
        if (mesh != null && mesh.model == model && mesh.material == material) {
            stream.gdynworld$append(mesh.data);
            b.bytes += mesh.data.length;
            return true;
        }
        draw.run();
        byte[] raw = stream.gdynworld$copy(mark);
        tile.meshes[cell] = raw == null ? null : new Mesh(model, material, raw);
        if (raw != null) b.bytes += raw.length;
        return true;
    }

    public static boolean active() { return CURRENT.get() != null; }
}
