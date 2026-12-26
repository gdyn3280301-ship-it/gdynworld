package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 方块在世界和物体之间搬来搬去：状态、方块实体的数据、正等着的红石刻一起走。 */
public final class Moving {
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private record Cell(BlockState state, CompoundTag data, boolean waiting, double damage) {}

    private Moving() {}

    private static Cell read(ServerLevel level, BlockPos at) {
        BlockState s = level.getBlockState(at);
        BlockEntity e = level.getBlockEntity(at);
        return new Cell(s, e == null ? null : e.saveWithFullMetadata(level.registryAccess()),
                level.getBlockTicks().hasScheduledTick(at, s.getBlock()), Damages.get(level, at));
    }

    /** 先全摆好，再填里面的东西。 */
    private static void fill(ServerLevel level, BlockPos at, Cell c) {
        BlockEntity e = c.data == null ? null : level.getBlockEntity(at);
        if (e != null) {
            e.loadWithComponents(c.data, level.registryAccess());
            e.setChanged();
        }
        if (c.waiting) level.scheduleTick(at, c.state.getBlock(), 2);
        if (c.damage > 0) Damages.add(level, at, Math.min(c.damage, 0.999), false);
    }

    /** 拿掉，不掉东西，也不会把箱子里的撒出来。 */
    private static void clear(ServerLevel level, Collection<BlockPos> cells) {
        for (BlockPos p : cells) level.removeBlockEntity(p);
        for (BlockPos p : cells) {
            BlockState s = level.getBlockState(p);
            level.setBlock(p, s.getFluidState().createLegacyBlock(), QUIET | Block.UPDATE_MOVE_BY_PISTON);
        }
    }

    private static void tell(ServerLevel level, Set<BlockPos> cells) {
        for (BlockPos p : cells) {
            boolean edge = false;
            for (Direction d : Direction.values()) edge |= !cells.contains(p.relative(d));
            if (!edge) continue;
            BlockState s = level.getBlockState(p);
            s.updateNeighbourShapes(level, p, Block.UPDATE_ALL);
            level.blockUpdated(p, s.getBlock());
        }
    }

    public static List<RigidBody> lift(ScriptBase owner, ServerLevel level, Collection<BlockPos> cells, java.util.function.Consumer<Bodies.Builder> setup) {
        if (level instanceof SpaceLevel) throw new IllegalArgumentException("These blocks are already on a body");
        Map<BlockPos, Cell> all = new LinkedHashMap<>();
        var buildings = BuildingManager.get(level);
        for (BlockPos p : cells) {
            if (!level.isLoaded(p)) continue;
            BlockState s = level.getBlockState(p);
            if (s.isAir() || s.getBlock() instanceof LiquidBlock || s.getDestroySpeed(level, p) < 0 || buildings.at(p) != null) continue;
            all.put(p.immutable(), read(level, p));
        }
        List<RigidBody> out = new ArrayList<>();
        Set<BlockPos> seen = new LinkedHashSet<>();
        for (BlockPos start : List.copyOf(all.keySet())) {
            if (!seen.add(start)) continue;
            Set<BlockPos> part = new LinkedHashSet<>();
            var todo = new ArrayDeque<BlockPos>();
            part.add(start);
            todo.add(start);
            while (!todo.isEmpty()) {
                BlockPos c = todo.poll();
                for (Direction d : Direction.values()) {
                    BlockPos n = c.relative(d);
                    if (!all.containsKey(n) || !seen.add(n)) continue;
                    part.add(n);
                    todo.add(n);
                }
            }
            // 光是花草火把没有实心的，拿起来也站不住
            if (part.stream().allMatch(p -> all.get(p).state.getCollisionShape(level, p).isEmpty())) continue;
            double x = 0, y = 0, z = 0;
            for (BlockPos p : part) {
                x += p.getX();
                y += p.getY();
                z += p.getZ();
            }
            BlockPos o = BlockPos.containing(x / part.size(), y / part.size(), z / part.size());
            // 船里的格子从区块正中间排起，小东西就只占一个区块，不会骑在四个的角上
            BlockPos zero = o.offset(-8, -8, -8);
            Map<BlockPos, BlockState> states = new HashMap<>();
            for (BlockPos p : part) {
                BlockState s = all.get(p).state;
                states.put(p.subtract(zero), s.hasProperty(BlockStateProperties.WATERLOGGED) ? s.setValue(BlockStateProperties.WATERLOGGED, false) : s);
            }
            var spec = Bodies.create(owner, level).at(Vec3.atLowerCornerOf(o)).blocks(new Pose(new Vec3(-8, -8, -8)), states);
            setup.accept(spec);
            var body = (BodyBase) spec.spawn();
            Piece piece = body.pieces().getFirst();
            piece.skin = zero;
            for (BlockPos p : part) fill(piece.level(), piece.at(p.subtract(zero)), all.get(p));
            clear(level, part);
            tell(level, part);
            out.add(body);
        }
        return out;
    }

    public static Bodies.Landing land(RigidBody body) {
        if (!body.active() || !body.shape().boxes().isEmpty()) return Bodies.Landing.MODEL;
        ServerLevel level = body.level();
        for (int[] off : new int[][]{{0, 0, 0}, {0, 1, 0}, {0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}}) {
            Map<BlockPos, Cell> to = new LinkedHashMap<>();
            Map<Piece, List<BlockPos>> from = new HashMap<>();
            boolean fits = true;
            for (var raw : body.pieces()) {
                Piece p = (Piece) raw;
                Pose pose = p.pose();
                if (pose.rotate(new Vec3(0, 1, 0)).y < 0.7) return Bodies.Landing.TILTED;
                Vec3 f = pose.rotate(new Vec3(0, 0, 1));
                Direction way = Direction.getNearest(f.x, 0, f.z);
                Rotation turn = Rotation.NONE;
                for (Rotation r : Rotation.values()) if (r.rotate(Direction.SOUTH) == way) turn = r;
                // 拿离质心最近的一格对齐，歪着的时候两头差得一样多
                List<BlockPos> mine = new ArrayList<>();
                p.each((c, s) -> mine.add(c.immutable()));
                Vec3 mid = pose.local(body.center());
                BlockPos ref = mine.stream().min(java.util.Comparator.comparingDouble(c -> Vec3.atCenterOf(c).distanceToSqr(mid))).orElseThrow();
                BlockPos base = BlockPos.containing(pose.world(Vec3.atCenterOf(ref))).offset(off[0], off[1], off[2]);
                from.put(p, mine);
                for (BlockPos c : mine) {
                    BlockPos at = base.offset(c.subtract(ref).rotate(turn));
                    if (!level.isLoaded(at) || level.isOutsideBuildHeight(at) || !level.getBlockState(at).canBeReplaced()) {
                        fits = false;
                        break;
                    }
                    Cell was = read(p.level(), p.at(c));
                    BlockState s = was.state.rotate(level, at, turn);
                    if (s.hasProperty(BlockStateProperties.WATERLOGGED)) s = s.setValue(BlockStateProperties.WATERLOGGED, level.getFluidState(at).isSourceOfType(net.minecraft.world.level.material.Fluids.WATER));
                    fits &= to.put(at, new Cell(s, was.data, was.waiting, was.damage)) == null;
                }
                if (!fits) break;
            }
            if (!fits) continue;
            from.forEach((p, mine) -> clear(p.level(), mine.stream().map(p::at).toList()));
            body.close();
            to.forEach((at, c) -> level.setBlock(at, c.state, QUIET));
            to.forEach((at, c) -> fill(level, at, c));
            tell(level, to.keySet());
            return Bodies.Landing.DONE;
        }
        return Bodies.Landing.BLOCKED;
    }
}
