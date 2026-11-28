package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.DigTask;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

import java.util.HashMap;
import java.util.Map;

/**
 * Vanilla's walking path finder plus three kinds of steps that change the world, offered only where
 * vanilla finds no way and only if the NPC's {@link PathPolicy} allows:
 * <ul>
 *   <li><b>dig</b>: the next cell (feet and/or head) is blocked by natural blocks — cost grows with
 *       the time it takes to dig them with the NPC's tool, so A* still prefers a short detour;</li>
 *   <li><b>bridge</b>: a gap — a block is placed below the next cell (needs a bridge block);</li>
 *   <li><b>pillar</b>: straight up — jump and place a block under itself (needs a bridge block).</li>
 * </ul>
 * Vanilla A* then weighs these against walking around. Extra checks only happen for neighbours
 * vanilla rejected, so plain walking costs what it always did.
 */
public class NpcNodeEvaluator extends WalkNodeEvaluator {
    private static final float BRIDGE_COST = 4.0F;
    private static final float PILLAR_COST = 6.0F;
    private static final float MAX_DIG_COST = 40.0F;

    /** Steps that need an action, by packed block position (read by the navigation after planning). */
    private final Long2ObjectOpenHashMap<Clearing.Action> actions = new Long2ObjectOpenHashMap<>();
    private final Map<BlockState, Float> digCost = new HashMap<>();
    private PathPolicy policy = PathPolicy.NONE;
    private boolean hasBridgeBlock;
    private ServerLevel server;

    @Override
    public void prepare(PathNavigationRegion region, Mob mob) {
        super.prepare(region, mob);
        actions.clear();
        digCost.clear();
        policy = mob instanceof GdynNpc npc ? npc.pathPolicy() : PathPolicy.NONE;
        hasBridgeBlock = mob instanceof GdynNpc npc && Clearing.bridgeBlock(npc) != null;
        server = mob.level() instanceof ServerLevel s ? s : null;
    }

    Map<Long, Clearing.Action> actions() {
        return new HashMap<>(actions);
    }

    @Override
    public int getNeighbors(Node[] out, Node node) {
        int count = super.getNeighbors(out, node);
        if (policy == PathPolicy.NONE || server == null || !(mob instanceof GdynNpc npc)) {
            return count;
        }
        BlockGetter level = currentContext.level();
        boolean place = policy.place && hasBridgeBlock;
        // A node standing on a block this path will place (bridge / pillar) has a floor already,
        // even though the world doesn't have it yet; vanilla can't see that, so we walk on from it ourselves.
        boolean plannedFloor = plannedFloor(node);
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            int x = node.x + dir.getStepX(), z = node.z + dir.getStepZ();
            if (count >= out.length) {
                break;
            }
            BlockPos feet = new BlockPos(x, node.y, z);
            BlockPos head = feet.above();
            boolean feetFree = Clearing.passable(level, feet), headFree = Clearing.passable(level, head);
            if (plannedFloor && !has(out, count, x, node.y, z) && !has(out, count, x, node.y + 1, z)) {
                if (feetFree && headFree && Clearing.solidFloor(level, feet.below())) {
                    if (add(out, count, x, node.y, z, 0.0F, null)) {
                        count++; // plain step onto real ground
                    }
                    continue;
                }
                BlockPos upFeet = head, upHead = head.above();
                if (!feetFree && Clearing.solidFloor(level, feet) && Clearing.passable(level, upFeet) && Clearing.passable(level, upHead)
                        && Clearing.passable(level, new BlockPos(node.x, node.y + 2, node.z))) {
                    if (add(out, count, x, node.y + 1, z, 0.5F, null)) {
                        count++; // jump up one onto it (e.g. a roof edge)
                    }
                    continue;
                }
            }
            if (has(out, count, x, node.y, z) || has(out, count, x, node.y + 1, z)) {
                continue; // vanilla already walks there on this level (falling options don't count)
            }
            if (feetFree && headFree) {
                // Open but no floor: bridge over it.
                if (place && !Clearing.solidFloor(level, feet.below()) && Clearing.placeable(level, server, feet.below())) {
                    if (add(out, count, x, node.y, z, BRIDGE_COST, Clearing.Action.BRIDGE)) {
                        count++;
                    }
                }
            } else if (policy.dig && (Clearing.solidFloor(level, feet.below()))) {
                // Blocked: dig through (both cells must be free or diggable).
                float cost = 1.0F;
                boolean ok = true;
                for (BlockPos p : new BlockPos[] {feet, head}) {
                    if (!Clearing.passable(level, p)) {
                        if (!Clearing.diggable(level, server, p)) {
                            ok = false;
                            break;
                        }
                        cost += digCost(npc, p, level.getBlockState(p));
                    }
                }
                if (ok && cost <= MAX_DIG_COST) {
                    if (add(out, count, x, node.y, z, cost, Clearing.Action.DIG)) {
                        count++;
                    }
                }
            }
        }
        // Straight up: jump and place a block underneath. Needs head room for the jump, so it never
        // starts under an overhang (eaves); several in a row climb a cliff or a wall.
        if (place && count < out.length) {
            BlockPos up = new BlockPos(node.x, node.y + 1, node.z);
            if (Clearing.passable(level, up.above()) && Clearing.passable(level, up)
                    && Clearing.placeable(level, server, new BlockPos(node.x, node.y, node.z))
                    && (plannedFloor || Clearing.solidFloor(level, new BlockPos(node.x, node.y - 1, node.z)))) {
                if (add(out, count, node.x, node.y + 1, node.z, PILLAR_COST, Clearing.Action.PILLAR)) {
                    count++;
                }
            }
        }
        return count;
    }

    /** The node stands on a block a bridge / pillar step of this plan puts there. */
    private boolean plannedFloor(Node node) {
        Clearing.Action a = actions.get(BlockPos.asLong(node.x, node.y, node.z));
        return a == Clearing.Action.BRIDGE || a == Clearing.Action.PILLAR;
    }

    private static boolean has(Node[] out, int count, int x, int y, int z) {
        for (int i = 0; i < count; i++) {
            if (out[i].x == x && out[i].y == y && out[i].z == z) {
                return true;
            }
        }
        return false;
    }

    private boolean add(Node[] out, int index, int x, int y, int z, float cost, @org.jetbrains.annotations.Nullable Clearing.Action action) {
        Node n = getNode(x, y, z);
        if (n.closed) {
            return false;
        }
        n.type = PathType.WALKABLE;
        n.costMalus = Math.max(n.costMalus, cost);
        if (action != null) {
            actions.put(BlockPos.asLong(x, y, z), action);
        }
        out[index] = n;
        return true;
    }

    /** Path cost of digging a block: grows with the ticks it takes with the NPC's tool (cached per state). */
    private float digCost(GdynNpc npc, BlockPos pos, BlockState state) {
        return digCost.computeIfAbsent(state, s -> {
            float perTick = DigTask.progressPerTick(npc, server, pos, s);
            return perTick <= 0.0F ? MAX_DIG_COST + 1.0F : Math.min(MAX_DIG_COST, 1.0F + 0.15F / perTick);
        });
    }
}
