package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.npc.task.TaskManager;
import com.gaodynasty.gdynworld.internal.network.NpcCommandPayload;
import com.gaodynasty.gdynworld.internal.npc.task.MoveTask;
import com.gaodynasty.gdynworld.internal.npc.task.DigOrder;
import com.gaodynasty.gdynworld.internal.npc.task.DigTask;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSite;
import com.gaodynasty.gdynworld.internal.npc.task.BuildOrder;
import com.gaodynasty.gdynworld.internal.npc.task.BuildTask;
import com.gaodynasty.gdynworld.internal.npc.task.QuickBuild;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import com.gaodynasty.gdynworld.internal.npc.task.Veins;
import com.gaodynasty.gdynworld.internal.network.DigSitePayload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 服务器一方的玩家指令，指令成为任务，任务也会变成同样的事情。
 * <p>
 * 验证：NPC必须存在于玩家的维度，并且在指令范围内。TODO:一旦派系存在，则要求 NPC也属于玩家的派系。
 */
public final class NpcCommands {
    public static final double COMMAND_RANGE = 512.0;
    /** 在一个点发送一个组时，在NPC之间进行间距。 */
    private static final double FORMATION_SPACING = 1.4;

    private NpcCommands() {}

    /** 最大的挖掘顺序 (盒子中的块). */
    public static final int MAX_DIG_VOLUME = 4096;

    /** 每个玩家「接下来的命令」（客户端在每个命令前用 OrderModePayload 告诉；规则脚本可以改）。 */
    private static final Map<java.util.UUID, com.gaodynasty.gdynworld.api.script.Command> COMMANDS = new HashMap<>();

    public static void setCommand(ServerPlayer player, com.gaodynasty.gdynworld.api.script.Command command) {
        COMMANDS.put(player.getUUID(), com.gaodynasty.gdynworld.internal.script.ScriptRuntime.prepareCommand(command));
    }

    /** 这个玩家现在的命令（入队方式、修饰、批次）。 */
    public static com.gaodynasty.gdynworld.api.script.Command command(ServerPlayer player) {
        return COMMANDS.getOrDefault(player.getUUID(), com.gaodynasty.gdynworld.api.script.Command.player(player.getUUID(),
                com.gaodynasty.gdynworld.api.script.Command.Enqueue.REPLACE, java.util.Set.of(), 0));
    }

    /** 排队（队尾或队首），不是替换。 */
    public static boolean queued(ServerPlayer player) {
        return command(player).enqueue() != com.gaodynasty.gdynworld.api.script.Command.Enqueue.REPLACE;
    }

    /** 给 NPC 一个命令：这个玩家现在是排队模式就排到队尾，否则替换当前的。所有命令都走这里，所以都能排队。 */
    public static void order(ServerPlayer player, GdynNpc npc, com.gaodynasty.gdynworld.internal.npc.task.NpcTask task) {
        order(player, npc, task, null);
    }

    /** 同上，{@code where} 是这一步排队时在地图上画在哪（比如挖掘框的第一块）。 */
    public static void order(ServerPlayer player, GdynNpc npc, com.gaodynasty.gdynworld.internal.npc.task.NpcTask task,
                             @org.jetbrains.annotations.Nullable BlockPos where) {
        npc.markTask(task, command(player).modifiers());   // 客户端按修饰画目标点样式
        switch (command(player).enqueue()) {   // 三种入队方式共用这一个入口
            case APPEND -> npc.queueByBody(task, where);   // 按身体部位排：和前面的不冲突就马上做
            case FRONT -> npc.queueFront(task);
            default -> npc.setTask(task);
        }
    }

    /** 指令范围内活着的这些 NPC（不管是哪一方的；能不能用由调用的人按 {@code Use} 判断）。 */
    public static List<GdynNpc> inRange(ServerPlayer player, List<Integer> ids) {
        List<GdynNpc> npcs = new ArrayList<>();
        for (int id : ids) {
            if (player.serverLevel().getEntity(id) instanceof GdynNpc npc && npc.isAlive()
                    && npc.distanceToSqr(player) < COMMAND_RANGE * COMMAND_RANGE) {
                npcs.add(npc);
            }
        }
        return npcs;
    }

    public static List<GdynNpc> commandable(ServerPlayer player, List<Integer> ids) {
        ServerLevel level = player.serverLevel();
        List<GdynNpc> npcs = new ArrayList<>();
        for (int id : ids) {
            Entity entity = level.getEntity(id);
            if (entity instanceof GdynNpc npc && npc.isAlive() && npc.distanceToSqr(player) < COMMAND_RANGE * COMMAND_RANGE
                    && canCommand(player, npc)) {
                npcs.add(npc);
            }
        }
        if (npcs.isEmpty() && !ids.isEmpty()) {
            com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, "fail.gdynworld.no_commandable");
        }
        return npcs;
    }

    /** 能不能指挥这个 NPC：OP 都能；无主的谁都能；否则要和它同一方（同阵营，或者没阵营时是它的主人）。 */
    public static boolean canCommand(ServerPlayer player, GdynNpc npc) {
        if (npc.disobeying()) {
            return false;   // 临时不听令：谁都下不了命令（队列保留，恢复后接着做）
        }
        if (player.hasPermissions(2)) {
            return true;
        }
        String key = npc.ownerKey();
        return key.isEmpty() || key.equals(com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server).ownerKey(player.getUUID()));
    }

    /** 加入已有的挖掘地点或取消网站。 */
    public static void digSite(DigSitePayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        WorkSites sites = WorkSites.get(player.serverLevel());
        WorkSite site = sites.get(payload.siteId());
        if (site == null) {
            return;
        }
        switch (payload.action()) {
            case JOIN -> TaskManager.orderJoin(player, commandable(player, payload.npcIds()), (com.gaodynasty.gdynworld.internal.npc.task.Task) site, null);
            case CANCEL -> sites.cancel(payload.siteId());
        }
    }

    public static void handle(NpcCommandPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        List<GdynNpc> npcs = commandable(player, payload.npcIds());
        if (npcs.isEmpty()) {
            return;
        }

        switch (payload.kind()) {
            case STOP -> npcs.forEach(npc -> npc.setTask(null));
            case UNQUEUE -> npcs.forEach(GdynNpc::removeLastQueued);
            case SKIP -> npcs.forEach(GdynNpc::skipCurrent);
            case PATROL_LOOP -> npcs.forEach(npc -> {
                // 把现在的路线（当前任务 + 排队的）变成一圈巡逻。
                List<Vec3> points = new ArrayList<>();
                points.add(npc.position());
                for (var t : npc.plannedTasks()) {
                    if (t.displayTarget() != null) {
                        points.add(Vec3.atBottomCenterOf(t.displayTarget()));
                    }
                }
                if (points.size() < 2) {
                    npc.fail("fail.gdynworld.patrol_no_route");
                    return;
                }
                npc.setTask(new com.gaodynasty.gdynworld.internal.npc.task.PatrolTask(points));
            });
            // 听令开关（H）：有一个没在听令就全部听令，否则全部解除。不排队，马上生效。
            case OBEY -> {
                boolean on = npcs.stream().anyMatch(npc -> !npc.obeying());
                npcs.forEach(npc -> npc.setObeying(on));
            }
        }
    }

}
