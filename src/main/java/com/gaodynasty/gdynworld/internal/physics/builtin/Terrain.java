package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.internal.physics.backend.Surfaces;
import com.gaodynasty.gdynworld.internal.physics.solver.Shape;
import com.gaodynasty.gdynworld.internal.physics.solver.Grid;
import com.gaodynasty.gdynworld.internal.physics.backend.Materials;
import com.gaodynasty.gdynworld.internal.physics.damage.DamageStore;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import net.minecraft.server.level.ServerLevel;
import com.gaodynasty.gdynworld.internal.physics.solver.World;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 求解器看到的地形：只有刚体附近的区块段。整格方块进位图，半砖、楼梯、栅栏这些是一个个不动的小盒子。
 * 段第一次用到时抄一遍，之后只跟方块变化改那一格。全在主线程、两步之间做。服务端的刚体和客户端的装饰物体各有一份。
 */
public final class Terrain {
    private static final Object FULL = new Object(), EMPTY = new Object();
    /** 没有刚体靠近这么多次清扫（每次 100 刻）就丢掉。 */
    private static final int KEEP = 3;

    private static final class Section {
        int idle;
        /** 段内格子编号 → 求解器里的静态物体。 */
        final Int2IntOpenHashMap parts = new Int2IntOpenHashMap(0);
    }

    private final World solver;
    private final Level level;
    private final Long2ObjectOpenHashMap<Section> sections = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet changed = new LongOpenHashSet();
    private final Map<BlockState, Grid.Bearing> bearings = new IdentityHashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    private boolean yielding() {
        return level instanceof ServerLevel && GdynServerConfig.yieldingTerrain()
                && PhysicsRule.IMPACT.on() && PhysicsRule.TERRAIN.on();
    }

    private int surfaces = Surfaces.version();
    private final Map<BlockState, Object> kinds = new IdentityHashMap<>();

    public Terrain(World solver, Level level) {
        this.solver = solver;
        this.level = level;
    }

    public int sections() {
        return sections.size();
    }

    public void blockChanged(BlockPos pos) {
        if (sections.containsKey(SectionPos.asLong(pos))) changed.add(pos.asLong());
    }

    /** 这个范围要用。有区块没加载时返回 false，下一刻再来。 */
    public boolean need(double x0, double y0, double z0, double x1, double y1, double z1) {
        boolean all = true;
        for (int sx = floor(x0); sx <= floor(x1); sx++) for (int sz = floor(z0); sz <= floor(z1); sz++) for (int sy = floor(y0); sy <= floor(y1); sy++) {
            Section s = sections.get(SectionPos.asLong(sx, sy, sz));
            if (s == null) s = load(sx, sy, sz);
            if (s == null) all = false;
            else s.idle = 0;
        }
        return all;
    }

    static int floor(double v) {
        return (int) Math.floor(v / 16);
    }

    private Section load(int sx, int sy, int sz) {
        var chunk = level.getChunkSource().getChunkNow(sx, sz);
        if (chunk == null) return null;
        Section s = new Section();
        sections.put(SectionPos.asLong(sx, sy, sz), s);
        int i = level.getSectionIndexFromSectionY(sy);
        if (i < 0 || i >= chunk.getSectionsCount()) return s;
        LevelChunkSection from = chunk.getSection(i);
        if (from.hasOnlyAir()) return s;
        int bx = sx << 4, by = sy << 4, bz = sz << 4;
        var at = new BlockPos.MutableBlockPos();
        BlockState last = null;
        Object kind = EMPTY;
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            BlockState state = from.getBlockState(x, y, z);
            if (state != last || state.getBlock().hasDynamicShape() || Materials.snow(state)) kind = kind(last = state, at.set(bx + x, by + y, bz + z));
            if (kind == EMPTY) continue;
            if (kind == FULL) {
                solver.terrain.set(bx + x, by + y, bz + z, true);
                skin(state, bx + x, by + y, bz + z);
            } else place(s, bx + x, by + y, bz + z, (Shape) kind, state);
        }
        return s;
    }

    private void place(Section s, int x, int y, int z, Shape shape, BlockState state) {
        double[] c = shape.centerOfMass();
        int i = solver.addStatic(shape, x + c[0], y + c[1], z + c[2]);
        solver.material(i, Surfaces.friction(state), Surfaces.bounce(state));
        if (solver.yielding) solver.yieldingPart(i, bearing(state,x,y,z));
        s.parts.put(index(x, y, z), i);
    }

    /** 整格方块的材质，普通的不占地方。 */
    private boolean bearing(BlockState state, int x, int y, int z) {
        if (!bearings.containsKey(state)) {
            Grid.Bearing material = Materials.bearing(state);
            bearings.put(state, material != null && !state.hasBlockEntity()
                    && Double.isFinite(DamageStore.cost(state)) ? material : null);
        }
        Grid.Bearing material = bearings.get(state);
        if (material != null && !DamageStore.fair((ServerLevel) level, cursor.set(x, y, z))) material = null;
        solver.terrain.bearing(x, y, z, material);
        return material != null;
    }

    private void skin(BlockState state, int x, int y, int z) {
        float f = Surfaces.friction(state), b = Surfaces.bounce(state);
        if (solver.yielding) bearing(state,x,y,z);
        else if (solver.terrain.hasMedia()) solver.terrain.bearing(x,y,z,null);
        solver.terrain.surface(x, y, z, f == Surfaces.FRICTION && b == 0 ? -1 : f, b);
    }

    /** 脚本改了哪种方块的材质：把抄过的段全过一遍。 */
    private void reskin() {
        surfaces = Surfaces.version();
        for (var e : sections.long2ObjectEntrySet()) {
            long k = e.getLongKey();
            int sx = SectionPos.x(k), sy = SectionPos.y(k), sz = SectionPos.z(k), i = level.getSectionIndexFromSectionY(sy);
            var chunk = level.getChunkSource().getChunkNow(sx, sz);
            if (chunk == null || i < 0 || i >= chunk.getSectionsCount() || chunk.getSection(i).hasOnlyAir()) continue;
            var from = chunk.getSection(i);
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int bx = (sx << 4) + x, by = (sy << 4) + y, bz = (sz << 4) + z, part = e.getValue().parts.getOrDefault(index(x, y, z), 0);
                BlockState current = from.getBlockState(x,y,z);
                if (Materials.snow(current)) {
                    changed.add(BlockPos.asLong(bx,by,bz));
                    continue;
                }
                if (part != 0) {
                    BlockState state = from.getBlockState(x,y,z);
                    solver.material(part, Surfaces.friction(state), Surfaces.bounce(state));
                    solver.yieldingPart(part, solver.yielding && bearing(state,bx,by,bz));
                }
                else if (solver.terrain.solid(bx, by, bz)) skin(from.getBlockState(x, y, z), bx, by, bz);
            }
        }
    }

    private static int index(int x, int y, int z) {
        return (y & 15) << 8 | (z & 15) << 4 | x & 15;
    }

    private Object kind(BlockState state, BlockPos at) {
        if (state.isAir()) return EMPTY;
        // Powder and the thinnest snow layer have no ordinary collision shape.
        // Add the medium only to the rigid-body snapshot when it is actually destructible.
        if (solver.yielding && Materials.snow(state) && DamageStore.fair((ServerLevel)level,at)) {
            if (state.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)) return FULL;
            if (state.is(net.minecraft.world.level.block.Blocks.SNOW))
                return kinds.computeIfAbsent(state, key -> boxes(key.getShape(level,at).toAabbs()));
        }
        if (state.getBlock() instanceof com.gaodynasty.gdynworld.internal.slot.content.SlotBlock block) {
            var hull = block.hull(state);
            if (hull != null) return hull.terrain;
        }
        boolean dynamic = state.getBlock().hasDynamicShape() || Materials.snow(state);
        if (!dynamic) {
            Object k = kinds.get(state);
            if (k != null) return k;
        }
        var shape = state.getCollisionShape(level, at);
        Object k = shape.isEmpty() ? EMPTY : state.isCollisionShapeFullBlock(level, at) ? FULL : boxes(shape.toAabbs());
        if (!dynamic) kinds.put(state, k);
        return k;
    }

    private static Object boxes(List<AABB> list) {
        Shape s = Shape.compound();
        boolean any = false;
        for (AABB b : list) {
            double top = Math.min(1, b.maxY);   // 栅栏的 1.5 格高只用来拦生物
            double hx = b.getXsize() / 2, hy = (top - b.minY) / 2, hz = b.getZsize() / 2;
            if (hx < 0.005 || hy < 0.005 || hz < 0.005) continue;
            s.add(b.minX + hx, b.minY + hy, b.minZ + hz, hx, hy, hz, null, 1);
            any = true;
        }
        return any ? s.seal() : EMPTY;
    }

    /** 把这一刻变了的格子改进去，叫醒旁边的。 */
    public void apply() {
        boolean enabled = yielding();
        if (surfaces != Surfaces.version() || enabled != solver.yielding) {
            if (enabled != solver.yielding) kinds.clear();
            solver.yielding = enabled;
            bearings.clear();
            reskin();
        }
        if (changed.isEmpty()) return;
        var at = new BlockPos.MutableBlockPos();
        var it = changed.iterator();
        while (it.hasNext()) {
            at.set(it.nextLong());
            Section s = sections.get(SectionPos.asLong(at));
            if (s == null) continue;
            int x = at.getX(), y = at.getY(), z = at.getZ(), i = index(x, y, z);
            var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            BlockState state = chunk.getBlockState(at);
            Object kind = kind(state, at);
            if (s.parts.containsKey(i)) solver.remove(s.parts.remove(i));
            solver.setTerrain(x, y, z, kind == FULL);
            if (kind == FULL) skin(state, x, y, z);
            if (kind instanceof Shape shape) {
                place(s, x, y, z, shape, state);
                solver.wakeTouching(x - 0.1, y - 0.1, z - 0.1, x + 1.1, y + 1.1, z + 1.1);
            }
        }
        changed.clear();
    }

    /** 每 100 刻一次，调之前所有刚体都重新 {@link #need} 过。 */
    public void sweep() {
        boolean expired = false;
        var it = sections.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            Section s = it.next().getValue();
            if (++s.idle <= KEEP) continue;
            for (int b : s.parts.values()) solver.remove(b);
            it.remove();
            expired = true;
        }
        if (expired) solver.terrain.retainTerrain((x,y,z) -> sections.containsKey(SectionPos.asLong(x,y,z)));
    }
}
