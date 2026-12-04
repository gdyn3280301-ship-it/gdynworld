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
 * 原版的行走寻路器加上改变世界的三种步骤，只有在原版找不到路的地方提供，并且只有在NPC的{@link PathPolicy}允许的情况下提供：
 * <ul>
 * <li><b>挖掘</b>：脚部或头部的下一个格位被自然方块挡住。代价取决于 NPC 使用当前工具挖开方块所需的时间，因此 A* 仍会优先选择短距离绕路。</li>
 * <li><b>桥</b>: 间隙——将块放在下一个格位下方(需要桥块); </li>
 * <li><b>Pillor</b>:直上——跳跃并自己放置一个块(需要桥块). </li>
 * </ul>
 * 原版A* 之后，它们与行走相对应。 额外检查只针对被拒绝的邻居，因此平庸的步行成本总是很高。
 */
public class NpcNodeEvaluator extends WalkNodeEvaluator {
    private static final float BRIDGE_COST = 4.0F;
    private static final float PILLAR_COST = 6.0F;
    private static final float MAX_DIG_COST = 40.0F;

    /** 需要采取行动的步骤，按包装方块位置 (计划后导航阅读). */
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
        doorOk.clear();
        policy = mob instanceof GdynNpc npc ? npc.pathPolicy() : PathPolicy.NONE;
        hasBridgeBlock = mob instanceof GdynNpc npc && Clearing.bridgeBlock(npc) != null;
        server = mob.level() instanceof ServerLevel s ? s : null;
    }

    /** 这次寻路里查过的门：能不能过（别人建筑的门当成墙）。 */
    private final it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap doorOk = new it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap();

    /** 规划时就复核门的权限：能开门时，别人建筑的木门当成走不通（执行时开门也再查一遍）。 */
    @Override
    public net.minecraft.world.level.pathfinder.PathType getPathType(net.minecraft.world.level.pathfinder.PathfindingContext context, int x, int y, int z) {
        var type = super.getPathType(context, x, y, z);
        if (type == net.minecraft.world.level.pathfinder.PathType.DOOR_WOOD_CLOSED && server != null && mob instanceof GdynNpc npc) {
            long key = BlockPos.asLong(x, y, z);
            if (!doorOk.containsKey(key)) {
                var b = com.gaodynasty.gdynworld.internal.building.BuildingManager.get(server).at(new BlockPos(x, y, z));
                boolean ok = true;
                if (b != null) {
                    var factions = com.gaodynasty.gdynworld.internal.faction.Factions.get(server.getServer());
                    var rel = factions.relation(npc.ownerKey(), b.ownerKey(factions));
                    ok = rel.friendly() || rel == com.gaodynasty.gdynworld.api.script.Relation.NONE;
                }
                doorOk.put(key, ok);
            }
            if (!doorOk.get(key)) {
                return net.minecraft.world.level.pathfinder.PathType.BLOCKED;
            }
        }
        return type;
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
        // 如果节点站在这条路径将放置的方块上，例如桥面或柱顶，则将其视为已有地面。
        // 尽管世界还没有它，原版 无法看到，所以我们自己从它上走。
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
                        count++; // 简单的步骤到真正的地面
                    }
                    continue;
                }
                BlockPos upFeet = head, upHead = head.above();
                if (!feetFree && Clearing.solidFloor(level, feet) && Clearing.passable(level, upFeet) && Clearing.passable(level, upHead)
                        && Clearing.passable(level, new BlockPos(node.x, node.y + 2, node.z))) {
                    if (add(out, count, x, node.y + 1, z, 0.5F, null)) {
                        count++; // 一个跳上它 (e.g. 一个屋顶边缘)
                    }
                    continue;
                }
            }
            if (has(out, count, x, node.y, z) || has(out, count, x, node.y + 1, z)) {
                continue; // 原版已经在这个水平上行走了 (跌倒的选项不算)
            }
            if (feetFree && headFree) {
                // 开放，但没有地板：桥梁。
                if (place && !Clearing.solidFloor(level, feet.below()) && Clearing.placeable(level, server, feet.below())) {
                    if (add(out, count, x, node.y, z, BRIDGE_COST, Clearing.Action.BRIDGE)) {
                        count++;
                    }
                }
            } else if (policy.dig && (Clearing.solidFloor(level, feet.below()))) {
                // 遇到障碍时挖开方块。脚部与头部的两个格位都必须为空或可挖。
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
        // 往下挖：挖开脚下那格下去。安全规则：那格是可挖的自然方块（旁边没有液体），再下面一格是实地（不会一挖掉下去很深）。
        if (policy.dig && count < out.length && !plannedFloor(node) && !has(out, count, node.x, node.y - 1, node.z)) {
            BlockPos below = new BlockPos(node.x, node.y - 1, node.z);
            if (!Clearing.passable(level, below) && Clearing.diggable(level, server, below)
                    && Clearing.solidFloor(level, below.below())) {
                float cost = 1.0F + digCost(npc, below, level.getBlockState(below));
                if (cost <= MAX_DIG_COST && add(out, count, node.x, node.y - 1, node.z, cost, Clearing.Action.DIG_DOWN)) {
                    count++;
                }
            }
        }
        // 直接跳起来，把一个方块放在下面。
        // 起于悬崖(eaves)下。数个连续攀登悬崖或墙壁。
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

    /** 节点站在一个方块上，这个计划的桥梁/支柱阶段将它放在那里。 */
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

    /** 挖掘方块的路径成本：与 NPC 工具( 在每个状态下被标记) 的游戏刻器一起生长。 */
    private float digCost(GdynNpc npc, BlockPos pos, BlockState state) {
        return digCost.computeIfAbsent(state, s -> {
            float perTick = DigTask.progressPerTick(npc, server, pos, s);
            return perTick <= 0.0F ? MAX_DIG_COST + 1.0F : Math.min(MAX_DIG_COST, 1.0F + 0.15F / perTick);
        });
    }
}
