package com.gaodynasty.gdynworld.internal.npc.ai.path;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

/**
 * 原版寻路要的「寻路区域」（{@code PathNavigationRegion}），但读的是主线程拍下的区块段拷贝（{@link SectionSnapshots}），
 * 所以后台线程能放心读。也是公开的 {@code BlockSnapshot}（{@code Async.snapshot}）。范围外和没加载的区块按原版当空气；没有方块实体、实体碰撞，性能采样器是空的（原版的不能跨线程用）。
 */
public final class SnapshotRegion extends PathNavigationRegion implements com.gaodynasty.gdynworld.api.script.BlockSnapshot {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private final BoundingBox box;
    private final int sx0, sy0, sz0, nx, ny, nz;
    private final Object[] sections;

    /** 最多拍多少段（防止一次拍太大）。 */
    public static final int MAX_SECTIONS = 4096;

    /** 主线程拍一块区域（超过 {@link #MAX_SECTIONS} 段抛 {@code IllegalArgumentException}）。 */
    public SnapshotRegion(ServerLevel level, BoundingBox box) {
        this(level, box.getCenter(), box);
    }

    /** 主线程拍：把 {@code box} 碰到的每一段都取一份拷贝（多半在缓存里）。 */
    SnapshotRegion(ServerLevel level, BlockPos center, BoundingBox box) {
        super(level, center, center);   // 原版构造只抓中心那一个区块，读全走下面的拷贝
        this.box = box;
        sx0 = box.minX() >> 4;
        sy0 = box.minY() >> 4;
        sz0 = box.minZ() >> 4;
        nx = (box.maxX() >> 4) - sx0 + 1;
        ny = (box.maxY() >> 4) - sy0 + 1;
        nz = (box.maxZ() >> 4) - sz0 + 1;
        if ((long) nx * ny * nz > MAX_SECTIONS) {
            throw new IllegalArgumentException("Block snapshot too large: " + nx + "x" + ny + "x" + nz + " sections");
        }
        sections = new Object[nx * ny * nz];
        for (int x = 0; x < nx; x++) {
            for (int y = 0; y < ny; y++) {
                for (int z = 0; z < nz; z++) {
                    sections[(x * ny + y) * nz + z] = SectionSnapshots.section(level, sx0 + x, sy0 + y, sz0 + z);
                }
            }
        }
    }

    int sectionCount() {
        return sections.length;
    }

    @Override
    public BoundingBox box() {
        return box;
    }

    @Override
    public boolean loaded(BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        return box.isInside(x, y, z) && sections[(((x >> 4) - sx0) * ny + ((y >> 4) - sy0)) * nz + ((z >> 4) - sz0)] != null;
    }

    @Override
    @SuppressWarnings("unchecked")
    public java.util.List<BlockPos> find(java.util.function.Predicate<BlockState> what, int limit) {
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        boolean air = what.test(AIR);
        for (int ix = 0; ix < nx; ix++) {
            for (int iy = 0; iy < ny; iy++) {
                for (int iz = 0; iz < nz; iz++) {
                    Object s = sections[(ix * ny + iy) * nz + iz];
                    PalettedContainer<BlockState> c = s instanceof PalettedContainer<?> p ? (PalettedContainer<BlockState>) p : null;
                    if (c == null ? !(air && s != null) : !c.maybeHas(what)) {
                        continue;   // 调色板里没有：整段跳过
                    }
                    int bx = (sx0 + ix) << 4, by = (sy0 + iy) << 4, bz = (sz0 + iz) << 4;
                    for (int y = Math.max(by, box.minY()); y <= Math.min(by + 15, box.maxY()); y++) {
                        for (int z = Math.max(bz, box.minZ()); z <= Math.min(bz + 15, box.maxZ()); z++) {
                            for (int x = Math.max(bx, box.minX()); x <= Math.min(bx + 15, box.maxX()); x++) {
                                BlockState st = c == null ? AIR : c.get(x & 15, y & 15, z & 15);
                                if (what.test(st)) {
                                    out.add(new BlockPos(x, y, z));
                                    if (limit > 0 && out.size() >= limit) {
                                        return out;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    @Override
    public boolean clear(net.minecraft.world.phys.Vec3 from, net.minecraft.world.phys.Vec3 to) {
        return clip(new net.minecraft.world.level.ClipContext(from, to, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()))
                .getType() == net.minecraft.world.phys.HitResult.Type.MISS;
    }

    @Override
    @SuppressWarnings("unchecked")
    public BlockState getBlockState(BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (!box.isInside(x, y, z)) {
            return AIR;
        }
        Object s = sections[(((x >> 4) - sx0) * ny + ((y >> 4) - sy0)) * nz + ((z >> 4) - sz0)];
        return s instanceof PalettedContainer<?> c ? ((PalettedContainer<BlockState>) c).get(x & 15, y & 15, z & 15) : AIR;
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return getBlockState(pos).getFluidState();
    }

    @Override
    @Nullable
    public BlockEntity getBlockEntity(BlockPos pos) {
        return null;
    }

    @Override
    public BlockGetter getChunkForCollisions(int chunkX, int chunkZ) {
        return this;
    }

    @Override
    public ProfilerFiller getProfiler() {
        return InactiveProfiler.INSTANCE;
    }
}
