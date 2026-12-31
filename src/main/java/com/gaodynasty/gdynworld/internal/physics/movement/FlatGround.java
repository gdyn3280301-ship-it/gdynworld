package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.portal.Holes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.Optional;

/** Prove a flat, clear sweep. Any uncertainty delegates the entire query to vanilla. */
public final class FlatGround {
    private static final double EPS = 1.0e-7;
    private FlatGround() {}

    /** A proof covers at most 2x2 chunks and two vertical sections. Publish only after
     * every slice succeeds. No mutable bounding boxes or live chunk references are stored. */
    public static final class Proof {
        private Level owner;
        private long chunks, lo, hi;
        private int halo, count;
        private GroundRows bottom, top;
        private int lower, upper;
        private GroundRows[] others;
        private int[] versions;

        private boolean valid(Level level) {
            if (owner != level || chunks != com.gaodynasty.gdynworld.internal.npc.ai.path.SectionSnapshots.chunksVersion()
                    || bottom.gdynworld$revision() != lower || top.gdynworld$revision() != upper) return false;
            for (int i = 0; i < count; i++) if (others[i].gdynworld$revision() != versions[i]) return false;
            return true;
        }

        boolean containsAir(Level level, int x, int y, int z, int right, int high, int far) {
            return x >= BlockPos.getX(lo) && y >= BlockPos.getY(lo) && z >= BlockPos.getZ(lo)
                    && right <= BlockPos.getX(hi) && high <= BlockPos.getY(hi) && far <= BlockPos.getZ(hi)
                    && valid(level);
        }

        boolean matches(Level level, long min, long max, int bounds) {
            return lo == min && hi == max && halo == bounds && valid(level);
        }

        void begin(long min, long max, int bounds) {
            owner = null;
            lo = min;
            hi = max;
            halo = bounds;
            chunks = com.gaodynasty.gdynworld.internal.npc.ai.path.SectionSnapshots.chunksVersion();
            bottom = top = null;
            if (count != 0) java.util.Arrays.fill(others, 0, count, null);
            count = 0;
        }

        void add(Level level, LevelChunk chunk, int low, int high) {
            var a = (GroundRows)chunk.getSection(level.getSectionIndex(low));
            var b = (GroundRows)chunk.getSection(level.getSectionIndex(high));
            if (bottom == null) {
                bottom = a; lower = a.gdynworld$revision();
                top = b; upper = b.gdynworld$revision();
            } else {
                if (others == null) { others = new GroundRows[6]; versions = new int[6]; }
                others[count] = a; versions[count++] = a.gdynworld$revision();
                if (a != b) { others[count] = b; versions[count++] = b.gdynworld$revision(); }
            }
        }
    }

    private static boolean enabled(Entity e, Level level, boolean support) {
        if (!(e instanceof Mob) || !(level instanceof ServerLevel server) || e.level() != level
                || !server.getServer().isSameThread()) return false;
        if (e instanceof GdynNpc) {
            if (!GdynServerConfig.fastGround(true, support)) return false;
        } else if (!GdynServerConfig.fastGround(false, support)
                || !BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace().equals("minecraft")) return false;
        return !Movement.remote(e) && Movement.eligible(e) && !Movement.carrying(e);
    }

    public static Vec3 move(Entity e, Level level, AABB box, Vec3 v, MotionReuse reuse) {
        if (!enabled(e, level, false) || !e.onGround() || box.minY != Math.floor(box.minY)
                || !(v.y <= 0 && v.y > -1 && Math.abs(v.x) <= 1 && Math.abs(v.z) <= 1)
                || Math.abs(v.x) > 0 && Math.abs(v.x) < EPS
                || Math.abs(v.z) > 0 && Math.abs(v.z) < EPS
                || level.getWorldBorder().getDistanceToBorder(e) < 16) return null;
        AABB sweep = reuse == null ? box.expandTowards(v) : reuse.sweep(box, v);
        if (!clear(level, e, sweep, (int)box.minY)) return null;
        if (v.y == 0) return v;
        return reuse == null ? new Vec3(v.x, 0, v.z) : reuse.horizontal(v);
    }

    public static Optional<BlockPos> support(Entity e, Level level, AABB box) {
        if (!enabled(e, level, true) || box.maxY != Math.floor(box.maxY)
                || !(box.minY < box.maxY && box.minY > box.maxY - 1)) return null;
        // Vanilla breaks equal-distance ties in favour of the larger BlockPos.
        int x = Mth.floor(e.getX()), z = Mth.floor(e.getZ()), y = (int)box.maxY - 1;
        if (!box.intersects(x, y, z, x + 1, y + 1, z + 1) || !clear(level, e, box, y + 1)) return null;
        Optional<BlockPos> last = e.mainSupportingBlockPos;
        if (last.isPresent() && last.get().getX() == x && last.get().getY() == y && last.get().getZ() == z) return last;
        return Optional.of(new BlockPos(x, y, z));
    }

    /** Conservative candidate for automatic melee spacing. No chunk loads or movement. */
    public static boolean standingSpace(GdynNpc npc, Vec3 pos) {
        if (!enabled(npc, npc.level(), true) || pos.y != Math.floor(pos.y)) return false;
        double half = npc.getBbWidth() * .5;
        AABB box = new AABB(pos.x-half, pos.y-.001, pos.z-half, pos.x+half, pos.y+npc.getBbHeight(), pos.z+half);
        return npc.level().getWorldBorder().isWithinBounds(box) && clear(npc.level(), npc, box, (int)pos.y);
    }

    private static boolean clear(Level level, Entity e, AABB box, int feet) {
        if (!(box.getXsize() >= .01 && box.getXsize() <= 4 && box.getZsize() >= .01 && box.getZsize() <= 4
                && box.getYsize() <= 6) || Holes.of(e, box) != null) return false;
        if (!(level instanceof ServerLevel server)) return false;
        var source = server.getChunkSource();
        int left = Mth.floor(box.minX), right = Mth.ceil(box.maxX) - 1;
        int near = Mth.floor(box.minZ), far = Mth.ceil(box.maxZ) - 1;
        // Same halo as BlockCollisions, including extended shapes and moving pistons.
        int x0 = Mth.floor(box.minX - EPS) - 1, x1 = Mth.floor(box.maxX + EPS) + 1;
        int z0 = Mth.floor(box.minZ - EPS) - 1, z1 = Mth.floor(box.maxZ + EPS) + 1;
        int top = Mth.ceil(box.maxY) - 1, high = Mth.floor(box.maxY + EPS) + 1;
        int low = Mth.floor(box.minY - EPS) - 1;
        if (level.isOutsideBuildHeight(low) || level.isOutsideBuildHeight(high)) return false;
        Proof memo = null;
        if (e instanceof GdynNpc npc && GdynServerConfig.reactiveOptimization()) {
            if (box.maxY == feet && box.minY > feet - 1) memo = npc.floorProof;
            else {
                if (npc.sweepProof == null) npc.sweepProof = new Proof();
                memo = npc.sweepProof;
            }
            // Inner support columns and clearance height can change independently of the
            // EPS-expanded halo. Include all six margins, even at exact integer seams.
            long min = BlockPos.asLong(left, feet, near), max = BlockPos.asLong(right, top, far);
            int margins = (left-x0) | ((x1-right)<<3) | ((near-z0)<<6) | ((z1-far)<<9)
                    | ((feet-low)<<12) | ((high-top)<<16);
            if (memo.matches(level,min,max,margins)) return true;
            memo.begin(min,max,margins);
        }
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            int base = cx << 4;
            int halo = mask(x0, x1, base), inside = mask(left, right, base);
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                LevelChunk chunk = source.getChunkNow(cx, cz);
                if (chunk == null || chunk.getClass() != LevelChunk.class) return false;
                int start = Math.max(z0, cz << 4), end = Math.min(z1, (cz << 4) + 15);
                int zBase = cz << 4;
                int hitNear = Math.max(near, start), hitFar = Math.min(far, end);
                int columns = hitNear <= hitFar ? inside : 0;
                for (int y = low; y <= high; ) {
                    LevelChunkSection section = chunk.getSection(level.getSectionIndex(y));
                    int baseY = y & ~15, last = Math.min(high, baseY + 15);
                    if (section.hasOnlyAir()) {
                        if (columns != 0 && feet - 1 >= y && feet - 1 <= last) return false;
                    } else if (!((GroundRows)section).gdynworld$clear(halo, columns,
                            start - zBase, end - zBase, columns == 0 ? 0 : hitNear - zBase,
                            columns == 0 ? 0 : hitFar - zBase, y - baseY, last - baseY,
                            feet - baseY, top - baseY)) return false;
                    y = last + 1;
                }
                if (memo != null) memo.add(level,chunk,low,high);
            }
        }
        if (memo != null) memo.owner = level;
        return true;
    }

    /** Conservative inclusive bounds for both vanilla eye and fluid probes. Never load a chunk. */
    public static boolean onlyAir(GdynNpc npc, AABB box) {
        if (!(npc.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !Movement.eligible(npc) || Movement.remote(npc) || Movement.carrying(npc)) return false;
        int x = Mth.floor(box.minX), y = Mth.floor(box.minY), z = Mth.floor(box.minZ);
        int right = Mth.floor(box.maxX), top = Mth.floor(box.maxY), far = Mth.floor(box.maxZ);
        if (right - x > 15 || far - z > 15 || top - y > 6
                || level.isOutsideBuildHeight(y) || level.isOutsideBuildHeight(top)) return false;
        Proof memo = GdynServerConfig.reactiveOptimization() ? npc.airProof : null;
        if (memo != null && memo.containsAir(level,x,y,z,right,top,far)) return true;
        // At most four chunks and two vertical sections each. Publish only after
        // every slice is proven clear, including the inclusive edge at a seam.
        if (memo != null) memo.begin(BlockPos.asLong(x,y,z), BlockPos.asLong(right,top,far), 0);
        for (int cx = x >> 4; cx <= right >> 4; cx++) {
            int row = mask(x, right, cx << 4);
            int occupied = row | (row << 16);
            for (int cz = z >> 4; cz <= far >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null || chunk.getClass() != LevelChunk.class) return false;
                int first = Math.max(z, cz << 4), end = Math.min(far, (cz << 4) + 15);
                for (int h = y; h <= top; h++) {
                    LevelChunkSection section = chunk.getSection(level.getSectionIndex(h));
                    if (section.hasOnlyAir()) continue;
                    for (int k = first; k <= end; k++) {
                        if ((((GroundRows)section).gdynworld$groundRow(h & 15, k & 15) & occupied) != 0) return false;
                    }
                }
                if (memo != null) memo.add(level,chunk,y,top);
            }
        }
        if (memo != null) memo.owner = level;
        return true;
    }

    private static int mask(int first, int last, int base) {
        if (last < base || first > base + 15) return 0;
        return (0xffff << Math.max(0, first - base)) & (0xffff >>> Math.max(0, base + 15 - last));
    }
}
