package com.gaodynasty.gdynworld.internal.client.physics;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 钉住不动的方块（错开 1/16 格的层）按世界的区段合着画：同一段里不管有多少层，每种绘制类型只画一次，
 * 和原版画自己的区段一样贵。世界的光在重画时就算进顶点，世界这一段变了再重画。
 */
final class StillMeshes {
    record Placed(ClientPieces.Piece piece, BlockPos at) {}

    static final class Section {
        final Vec3 origin;
        final PieceMesh mesh;
        final Map<ClientPieces.Piece, LongOpenHashSet> cells = new IdentityHashMap<>();
        final List<Placed> entities = new ArrayList<>(0);

        Section(long key) {
            var at = SectionPos.of(key).origin();
            origin = Vec3.atLowerCornerOf(at);
            mesh = new PieceMesh(at);
        }

        void build(ClientSpace space, Vec3 cam) {
            entities.clear();
            var light = new Light(space.real);
            mesh.build(space, cam.subtract(origin), put -> cells.forEach((p, all) -> {
                Vec3 to = p.corner().subtract(origin);
                for (long c : all) {
                    BlockPos cell = BlockPos.of(c), at = p.base.offset(cell);
                    if (put.block(at, to.x + cell.getX(), to.y + cell.getY(), to.z + cell.getZ())) entities.add(new Placed(p, at));
                }
            }), (x, y, z) -> light.at(origin.x + x, origin.y + y, origin.z + z), null);
        }
    }

    static final Long2ObjectOpenHashMap<Section> ALL = new Long2ObjectOpenHashMap<>();

    private StillMeshes() {}

    private static long key(ClientPieces.Piece p, long cell) {
        Vec3 o = p.corner();
        return SectionPos.asLong(SectionPos.blockToSectionCoord(Math.floor(o.x + BlockPos.getX(cell))), SectionPos.blockToSectionCoord(Math.floor(o.y + BlockPos.getY(cell))),
                SectionPos.blockToSectionCoord(Math.floor(o.z + BlockPos.getZ(cell))));
    }

    static void add(ClientPieces.Piece p, long cell) {
        Section s = ALL.computeIfAbsent(key(p, cell), Section::new);
        s.cells.computeIfAbsent(p, k -> new LongOpenHashSet()).add(cell);
        s.mesh.dirty = true;
    }

    static void remove(ClientPieces.Piece p, long cell) {
        long k = key(p, cell);
        Section s = ALL.get(k);
        var in = s == null ? null : s.cells.get(p);
        if (in == null || !in.remove(cell)) return;
        s.mesh.dirty = true;
        if (in.isEmpty()) s.cells.remove(p);
        if (s.cells.isEmpty()) ALL.remove(k).mesh.close();
    }

    /** 这一格要重画。 */
    static void touch(ClientPieces.Piece p, long cell) {
        Section s = ALL.get(key(p, cell));
        if (s != null) s.mesh.dirty = true;
    }

    /** 世界的这一段变了，光可能不一样了。 */
    public static void world(int x, int y, int z) {
        if (ALL.isEmpty()) return;
        Section s = ALL.get(SectionPos.asLong(x, y, z));
        if (s != null) s.mesh.dirty = true;
    }

    static void clear() {
        for (Section s : ALL.values()) s.mesh.close();
        ALL.clear();
    }

    /** 顶点周围八格里不是实心的，光取平均。重画一段时同一个角会问很多次，记着。 */
    private static final class Light {
        final ClientLevel level;
        final Long2IntOpenHashMap known = new Long2IntOpenHashMap();

        Light(ClientLevel level) {
            this.level = level;
        }

        int at(double x, double y, double z) {
            // 八格的中心把这一点围在中间，按远近分
            int bx = (int) Math.floor(x - 0.5), by = (int) Math.floor(y - 0.5), bz = (int) Math.floor(z - 0.5);
            double u = x - 0.5 - bx, v = y - 0.5 - by, w = z - 0.5 - bz, sum = 0, block = 0, sky = 0;
            for (int i = 0; i < 8; i++) {
                int l = cell(bx + (i & 1), by + (i >> 1 & 1), bz + (i >> 2));
                if (l == -1) continue;
                double k = ((i & 1) == 0 ? 1 - u : u) * ((i & 2) == 0 ? 1 - v : v) * ((i & 4) == 0 ? 1 - w : w) + 1e-4;
                sum += k;
                block += k * (l & 0xFFFF);
                sky += k * (l >>> 16);
            }
            if (sum == 0) return WorldLight.max(WorldLight.sample(level, new Vec3(x, y, z)), 0);
            return (int) Math.round(block / sum) | (int) Math.round(sky / sum) << 16;
        }

        private int cell(int x, int y, int z) {
            long k = BlockPos.asLong(x, y, z);
            if (known.containsKey(k)) return known.get(k);
            BlockPos at = new BlockPos(x, y, z);
            int l = level.getBlockState(at).isSolidRender(level, at) ? -1 : net.minecraft.client.renderer.LevelRenderer.getLightColor(level, at);
            known.put(k, l);
            return l;
        }
    }

    static int light(ClientLevel level, Vec3 at) {
        return new Light(level).at(at.x, at.y, at.z);
    }
}
