package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.exec.Branch;
import org.jetbrains.annotations.Nullable;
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
 * 服务端的玩家命令入口：每个命令变成 NPC 执行器命令区里的一个分支（{@link Branch}），带上发令来源和修饰，经过仲裁再提交。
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
        COMMANDS.put(player.getUUID(), command);   // 规则脚本在仲裁（RuleScript.arbitrate）里改入队方式、拒绝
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

    /** 给 NPC 一个命令：按这个玩家现在的入队方式（替换 / 排队尾 / 插队首）。所有命令都走这里，所以都能排队、都经过仲裁。 */
    public static boolean order(@Nullable ServerPlayer player, GdynNpc npc, com.gaodynasty.gdynworld.internal.npc.ai.Node task) {
        return order(player, npc, task, null);
    }

    /** 同上，{@code where} 是这一步排队时在地图上画在哪（比如挖掘框的第一块）。 */
    public static boolean order(@Nullable ServerPlayer player, GdynNpc npc, com.gaodynasty.gdynworld.internal.npc.ai.Node task,
                                @Nullable BlockPos where) {
        return order(player, npc, Branch.<GdynNpc>of(task).at(where));
    }

    /**
     * 提交一个分支：带上发令来源（玩家的命令，或者没有玩家时的脚本命令）和修饰（客户端按修饰画目标点样式），
     * 三种入队方式共用这一个入口：替换冲突的、排到队尾（和前面的部位不冲突就马上同时做）、插到队首。仲裁拒绝时返回 false。
     */
    public static boolean order(@Nullable ServerPlayer player, GdynNpc npc, Branch<GdynNpc> branch) {
        var c = player != null ? command(player) : com.gaodynasty.gdynworld.api.script.Command.script(
                com.gaodynasty.gdynworld.api.script.Command.Enqueue.REPLACE);
        boolean ok = npc.exec().submit(branch.origin(c).marks(c.modifiers()));
        if (!ok && player != null) {
            com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, npc.obeying() && !c.fromPlayer()
                    ? "fail.gdynworld.obeying" : "fail.gdynworld.order_refused");
        }
        return ok;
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
            case JOIN -> com.gaodynasty.gdynworld.internal.exec.Groups.order(player, commandable(player, payload.npcIds()),
                    (com.gaodynasty.gdynworld.internal.exec.Group) site, null);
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
            case STOP -> npcs.forEach(GdynNpc::stopAll);
            case UNQUEUE -> npcs.forEach(GdynNpc::removeLastQueued);
            case SKIP -> npcs.forEach(GdynNpc::skipCurrent);
            case PATROL_LOOP -> npcs.forEach(npc -> {
                // 把现在的路线（当前任务 + 排队的）变成一圈巡逻。
                List<Vec3> points = new ArrayList<>();
                points.add(npc.position());
                for (var b : npc.plannedTasks()) {
                    if (b.where() != null) {
                        points.add(Vec3.atBottomCenterOf(b.where()));
                    }
                }
                if (points.size() < 2) {
                    npc.fail("fail.gdynworld.patrol_no_route");
                    return;
                }
                npc.exec().submit(Branch.<GdynNpc>of(new com.gaodynasty.gdynworld.internal.npc.task.PatrolTask(points))
                        .origin(command(player).withEnqueue(com.gaodynasty.gdynworld.api.script.Command.Enqueue.REPLACE)));
            });
            // 听令开关（H）：有一个没在听令就全部听令，否则全部解除。不排队，马上生效。
            case OBEY -> {
                boolean on = npcs.stream().anyMatch(npc -> !npc.obeying());
                npcs.forEach(npc -> npc.setObeying(on));
            }
        }
    }

}
