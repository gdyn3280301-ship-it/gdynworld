package com.gaodynasty.gdynworld.internal.physics.space;

import net.minecraft.world.phys.Vec3;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.backend.PartDig;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** 服务端：哪一格是哪个物体的第几个盒子。 */
public final class PartCells {
    private static final int QUIET = Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    public final class Cell extends PartCell {
        public final BodyBase body;
        public final int index;

        private Cell(BodyBase body, int index, int at) {
            super(space, at);
            this.body = body;
            this.index = index;
        }

        @Override protected Pose body() { return body.pose(); }
        @Override public Colliders.Box box() { return body.shape().boxes().get(index); }
        @Override public @Nullable PartDig dig() { return body.digs().get(body.partName(index)); }
        @Override public Vec3 velocityAt(Vec3 real) { return body.velocityAt(real); }
        @Override public boolean feels() { return body.rules().feels(); }
        @Override protected @Nullable BlockState look() {
            var l = body.partLooks().get(body.partName(index));
            return l == null ? body.block() : l.block();
        }
        @Override public Level space() { return space; }
        @Override public com.gaodynasty.gdynworld.internal.portal.Fold fold() { return body.fold(); }
        @Override public int owner() { return body.net; }
        @Override public boolean there() { return body.active() && body.simulated() && index < body.shape().boxes().size(); }
    }

    private final SpaceLevel space;
    private final List<@Nullable Cell> cells = new ArrayList<>();
    private final IntArrayFIFOQueue free = new IntArrayFIFOQueue();

    PartCells(SpaceLevel space) {
        this.space = space;
        var land = new SpaceBlocks();
        land.land = PartCell.LAND;
        space.attach(land);
    }

    /** 给每个盒子占一格。 */
    public int[] take(BodyBase body) {
        int[] out = new int[body.shape().boxes().size()];
        for (int i = 0; i < out.length; i++) {
            int at = free.isEmpty() ? cells.size() : free.dequeueInt();
            if (at == cells.size()) cells.add(null);
            cells.set(at, new Cell(body, i, at));
            space.setBlock(PartCell.at(space, at), PartBlock.state(), QUIET);
            out[i] = at;
        }
        return out;
    }

    public void drop(int[] taken) {
        for (int i : taken) {
            cells.set(i, null);
            space.setBlock(PartCell.at(space, i), Blocks.AIR.defaultBlockState(), QUIET);
            free.enqueue(i);
        }
    }

    public Cell at(int i) {
        return cells.get(i);
    }

    @Nullable Cell get(BlockPos at) {
        int i = PartCell.index(space, at);
        return i < 0 || i >= cells.size() ? null : cells.get(i);
    }
}
