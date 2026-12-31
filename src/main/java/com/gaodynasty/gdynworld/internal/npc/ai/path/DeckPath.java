package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.gaodynasty.gdynworld.internal.physics.movement.Platforms;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** Server thread only. Paths live in the piece's voxel coordinates, never in
 * the storage dimension or a rasterization of its current world transform. */
public final class DeckPath {
    private static final Direction[] DIRS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private static final int LIMIT = 1024;
    private static int budgetTick, left;

    public record Anchor(Piece piece, Vec3 local, BlockPos floor) {
        public boolean valid(GdynNpc npc) {
            return usable(piece, npc) && !piece.get(floor).isAir();
        }
        public Vec3 position() { return world(piece, local); }
    }

    static boolean usable(Piece p, GdynNpc npc) {
        return !p.closed() && p.there() && p.space().owner() == npc.level() && p.body().surface() != null && p.fold() == null
                && p.turn(new Vec3(0,1,0)).y > .8;
    }

    static Vec3 local(Piece piece, Vec3 position) {
        if (piece.bender() == null) return piece.pose().local(position);
        var base = piece.base();
        return piece.inside(position).subtract(base.getX(), base.getY(), base.getZ());
    }

    static Vec3 world(Piece piece, Vec3 position) {
        if (piece.bender() == null) return piece.pose().world(position);
        var base = piece.base();
        return piece.shown(position.add(base.getX(), base.getY(), base.getZ()));
    }

    /** A world order is anchored only when both feet and destination have deck support. */
    public static @Nullable Anchor bind(GdynNpc npc, Vec3 target) {
        Piece piece = standing(npc);
        if (piece == null) return null;
        Vec3 pos = local(piece, target);
        if (pos.distanceToSqr(local(piece, npc.position())) > 128 * 128) return null;
        BlockPos floor = support(piece, pos);
        return floor == null ? null : new Anchor(piece, pos, floor);
    }

    static @Nullable Piece standing(GdynNpc npc) {
        if (!(npc.level() instanceof ServerLevel) || npc.isPassenger() || npc.getBbWidth() > 1
                || npc.getBbHeight() > 2 || FarZone.ships(npc.level()).isEmpty()
                || !Platforms.mayBlockSight(npc.level(), npc.position().add(0,.2,0),
                npc.position().subtract(0,.75,0))) return null;
        BlockPos cell = FarZone.below(npc, 0);
        return cell != null && FarZone.ship(npc.level(), cell) instanceof Piece p && usable(p,npc) ? p : null;
    }

    /** Unlike bind, the destination need not share the current support. */
    public static @Nullable Anchor destination(GdynNpc npc, Vec3 target) {
        if (!(npc.level() instanceof ServerLevel) || npc.isPassenger() || npc.getBbWidth() > 1
                || npc.getBbHeight() > 2 || FarZone.ships(npc.level()).isEmpty()
                || !Platforms.mayBlockSight(npc.level(), target.add(0,.1,0), target.subtract(0,.65,0))) return null;
        Anchor result = null;
        double best = .62;
        for (var ship : FarZone.nearby(npc.level(), new net.minecraft.world.phys.AABB(target,target).inflate(2))) {
            if (!(ship instanceof Piece piece) || !usable(piece,npc)
                    || piece.middle().distanceToSqr(target) > Math.pow(piece.radius()+2,2)) continue;
            Vec3 pos = local(piece, target);
            BlockPos floor = support(piece, pos);
            if (floor == null) continue;
            double gap = Math.abs(top(piece, floor)-pos.y);
            if (gap < best) {
                result = new Anchor(piece,pos,floor);
                best = gap;
            }
        }
        return result;
    }

    static @Nullable BlockPos support(Piece piece, Vec3 feet) {
        BlockPos below = BlockPos.containing(feet.x, feet.y - .01, feet.z);
        for (int dy = 0; dy >= -1; dy--) {
            BlockPos cell = below.offset(0, dy, 0);
            if (Math.abs(top(piece, cell) - feet.y) <= .62) return cell;
        }
        return null;
    }

    static double top(Piece piece, BlockPos cell) {
        var state = piece.get(cell);
        if (state.isAir() || !state.getFluidState().isEmpty() || state.getBlock() instanceof DoorBlock
                || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE)) return Double.NaN;
        var shape = state.getCollisionShape(piece.space(), piece.at(cell));
        if (shape.isEmpty()) return Double.NaN;
        double height = shape.max(Direction.Axis.Y);
        if (!(height > 0 && height <= 1)) return Double.NaN;
        for (var box : shape.toAabbs()) {
            if (box.maxY == height && box.minX <= .5 && box.maxX >= .5 && box.minZ <= .5 && box.maxZ >= .5)
                return cell.getY() + height;
        }
        return Double.NaN;
    }

    private record Step(BlockPos cell, double y, int cost, int estimate, Step parent) {}
    // Reverse flood on a single piece. Shared values never retain a Piece, NPC or script.
    private record FieldKey(BlockPos goal, float width, float height) {}
    private static final WeakHashMap<Piece,LinkedHashMap<FieldKey,Field>> FIELDS = new WeakHashMap<>();
    private static final class Field {
        final int version, born, first;
        final Map<BlockPos,Step> cells = new HashMap<>();
        final ArrayDeque<Step> todo = new ArrayDeque<>();
        int tick, spent;
        Field(int version, int born, int first) {
            this.version=version;
            this.born=born;
            this.first=first;
        }
    }

    private Field field;
    private final BlockPos origin;
    private final Anchor goal;
    private final GdynNpc actor;
    private final boolean doors;
    private BlockPos pendingDoor;

    boolean doorPending() { return pendingDoor != null; }

    private boolean allowed(BlockPos cell) {
        var p = goal.piece;
        var state = p.get(cell);
        if (!doors || !(state.getBlock() instanceof DoorBlock door) || !door.type().canOpenByHand()) return false;
        BlockPos bottom = state.getValue(DoorBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER
                ? cell.below() : cell;
        return com.gaodynasty.gdynworld.internal.npc.ai.NpcOpenDoorGoal.mayOpen(actor,p.at(bottom))
                && com.gaodynasty.gdynworld.internal.npc.ai.NpcOpenDoorGoal.mayOpen(actor,
                    BlockPos.containing(world(p,Vec3.atCenterOf(bottom))));
    }

    boolean openDoor(GdynNpc npc) {
        BlockPos cell = pendingDoor;
        pendingDoor = null;
        if (cell == null || !goal.valid(npc) || !allowed(cell)) return false;
        Piece p = goal.piece;
        if (local(p,npc.position()).distanceToSqr(Vec3.atCenterOf(cell)) > 3.24) return false;
        var state = p.get(cell);
        if (!state.getValue(DoorBlock.OPEN))
            ((DoorBlock)state.getBlock()).setOpen(npc,p.space(),state,p.at(cell),true);
        return p.get(cell).getBlock() instanceof DoorBlock && p.get(cell).getValue(DoorBlock.OPEN);
    }
    private final double speed, height;
    private final int accuracy, version;
    private final PriorityQueue<Step> open = new PriorityQueue<>(Comparator.comparingInt(Step::estimate)
            .thenComparingInt(Step::cost).thenComparing(Step::cell));
    private final Map<BlockPos, Step> best = new HashMap<>();
    private final Deque<Step> route = new ArrayDeque<>();
    private int expanded;
    private boolean ready, completed;

    boolean searching() { return !ready; }
    boolean completed() { return completed; }

    private DeckPath(GdynNpc npc, Anchor goal, BlockPos start, int accuracy, double speed, boolean doors) {
        this.actor = npc;
        this.doors = doors;
        this.goal = goal;
        this.speed = speed;
        this.height = npc.getBbHeight();
        this.accuracy = accuracy;
        version = goal.piece.shape.version;
        origin = start;
        offer(start, top(goal.piece, start), 0, null);
        if (accuracy == 0 && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.marchFields()
                && com.gaodynasty.gdynworld.api.script.Movement.current() instanceof
                    com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree tree && tree.permitsMarchField()) {
            var fields = FIELDS.computeIfAbsent(goal.piece,k->new LinkedHashMap<>(8,.75f,true));
            var key = new FieldKey(goal.floor,npc.getBbWidth(),npc.getBbHeight());
            int tick = goal.piece.space().getServer().getTickCount();
            Field shared = fields.get(key);
            if (shared == null || shared.version != version || tick-shared.born >= 40) {
                if (fields.size()>=8) fields.remove(fields.keySet().iterator().next());
                fields.put(key,new Field(version,tick,npc.getId()));
            } else if (shared.first!=npc.getId()) field=shared;
        }
    }

    static @Nullable DeckPath start(GdynNpc npc, Anchor anchor, int accuracy, double speed, boolean doors) {
        BlockPos start = support(anchor.piece, local(anchor.piece, npc.position()));
        return start == null ? null : new DeckPath(npc, anchor, start, accuracy, speed, doors);
    }

    private void offer(BlockPos cell, double y, int cost, Step parent) {
        Step previous = best.get(cell);
        if (previous != null && previous.cost <= cost) return;
        int h = Math.abs(cell.getX()-goal.floor.getX()) + Math.abs(cell.getZ()-goal.floor.getZ());
        Step step = new Step(cell, y, cost, cost + h * 10, parent);
        best.put(cell, step);
        open.add(step);
    }

    // Reserve a full column for movement between cell centres. Open door leaves
    // are handled by the movement solver. Closed doors need permission both here and on use.
    private boolean clear(BlockPos floor, double ceiling) {
        return clear(floor,ceiling,false);
    }

    private boolean clear(BlockPos floor, double ceiling, boolean shared) {
        for (BlockPos cell = floor.above(); cell.getY() < ceiling - 1e-5; cell = cell.above()) {
            var state = goal.piece.get(cell);
            if (state.isAir()) continue;
            if (state.getBlock() instanceof net.minecraft.world.level.block.LadderBlock
                    && actor.getBbWidth() <= .75) continue;
            if (!state.getFluidState().isEmpty() || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                    || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.POWDER_SNOW)) return false;
            if (state.getBlock() instanceof DoorBlock) {
                if (state.getValue(DoorBlock.OPEN) || !shared && allowed(cell)) continue;
                return false;
            }
            var shape = state.getCollisionShape(goal.piece.space(), goal.piece.at(cell));
            if (!shape.isEmpty() && cell.getY() + shape.min(Direction.Axis.Y) < ceiling - 1e-5) return false;
        }
        return true;
    }

    private void expand(Step from) {
        for (Direction dir : DIRS) {
            BlockPos next = from.cell.relative(dir);
            for (int dy = 1; dy >= -1; dy--) {
                BlockPos cell = next.offset(0, dy, 0);
                Step old = best.get(cell);
                if (old != null && old.cost <= from.cost + 10) continue;
                double y = top(goal.piece, cell);
                if (!Double.isFinite(y) || Math.abs(y - from.y) > 1.001) continue;
                double ceiling = Math.max(from.y, y) + height;
                if (!clear(cell, ceiling) || !clear(from.cell, ceiling)) continue;
                offer(cell, y, from.cost + (y == from.y ? 10 : 14), from);
                break;
            }
        }
    }

    private void flood(int tick) {
        Field f = field;
        if (tick-f.born>=40) { field=null; return; }
        if (f.cells.isEmpty()) {
            double y = top(goal.piece,goal.floor);
            if (!Double.isFinite(y) || !clear(goal.floor,y+height,true)) { field=null; return; }
            Step seed = new Step(goal.floor,y,0,0,null);
            f.cells.put(goal.floor,seed);
            f.todo.add(seed);
        }
        if (f.tick!=tick) { f.tick=tick; f.spent=0; }
        while (!f.cells.containsKey(origin) && !f.todo.isEmpty() && f.cells.size()<LIMIT
                && f.spent<96 && left>0) {
            f.spent++;
            left--;
            Step at=f.todo.removeFirst();
            for (Direction dir:DIRS) {
                BlockPos next=at.cell.relative(dir);
                for (int dy=1;dy>=-1;dy--) {
                    BlockPos cell=next.offset(0,dy,0);
                    if (f.cells.containsKey(cell)) continue;
                    double y=top(goal.piece,cell);
                    if (!Double.isFinite(y) || Math.abs(y-at.y)>1.001) continue;
                    double ceiling=Math.max(y,at.y)+height;
                    if (!clear(cell,ceiling,true) || !clear(at.cell,ceiling,true)) continue;
                    Step step=new Step(cell,y,0,0,at);
                    f.cells.put(cell,step);
                    f.todo.addLast(step);
                }
            }
        }
        Step at=f.cells.get(origin);
        if (at!=null) {
            for (Step s=at.parent;s!=null;s=s.parent) route.addLast(s);
            if (route.isEmpty()) route.add(at);
            ready=true;
            open.clear();
            best.clear();
            field=null;
        } else if (f.todo.isEmpty() || f.cells.size()>=LIMIT) field=null;
    }

    private boolean advance(int tick) {
        if (budgetTick != tick) { budgetTick = tick; left = 1024; }
        if (field!=null) {
            flood(tick);
            if (ready || field!=null) return true;
        }
        for (int n = 0; n < 32 && left > 0; n++) {
            left--;
            Step current = open.poll();
            if (current == null || expanded >= LIMIT) return false;
            if (best.get(current.cell) != current) continue;
            expanded++;
            if (current.cell.equals(goal.floor) || accuracy > 0 && current.cell.distManhattan(goal.floor) <= accuracy) {
                for (Step s = current; s.parent != null; s = s.parent) route.addFirst(s);
                if (route.isEmpty()) route.add(current);
                ready = true;
                best.clear();
                open.clear();
                break;
            }
            expand(current);
        }
        return true;
    }

    /** False hands control back to the existing move tree for completion/replanning. */
    boolean tick(GdynNpc npc) {
        if (!goal.valid(npc) || npc.isPassenger() || npc.getBbHeight() != height || npc.getBbWidth() > 1) return false;
        if (!ready) {
            if (goal.piece.shape.version != version || !advance(goal.piece.space().getServer().getTickCount())) return false;
            if (!ready) return true;
        }
        pendingDoor = null;
        Vec3 feet = local(goal.piece, npc.position());
        while (!route.isEmpty()) {
            Step step = route.peekFirst();
            if (top(goal.piece, step.cell) != step.y || !clear(step.cell, step.y + height)) return false;
            Vec3 next = new Vec3(step.cell.getX()+.5, step.y, step.cell.getZ()+.5);
            if (route.size() == 1 && step.cell.equals(goal.floor)) next = new Vec3(goal.local.x, step.y, goal.local.z);
            double dx = feet.x-next.x, dz = feet.z-next.z;
            if (dx*dx+dz*dz < .23*.23 && Math.abs(feet.y-step.y) < .55) {
                route.removeFirst();
                continue;
            }
            // A large displacement or a missing intermediate tile must not
            // cause a direct steering shortcut over a gap.
            if (dx*dx+dz*dz > 2.56 || Math.abs(feet.y-step.y) > 1.45) return false;
            var door = goal.piece.get(step.cell.above());
            if (door.getBlock() instanceof DoorBlock && !door.getValue(DoorBlock.OPEN)) {
                pendingDoor = step.cell.above();
                return true;
            }
            Vec3 point = world(goal.piece, next);
            if (npc.onGround() && step.y-feet.y > npc.maxUpStep() && dx*dx+dz*dz < 1.6)
                npc.getJumpControl().jump();
            npc.getMoveControl().setWantedPosition(point.x, point.y, point.z, speed);
            return true;
        }
        completed = true;
        return false;
    }
}
