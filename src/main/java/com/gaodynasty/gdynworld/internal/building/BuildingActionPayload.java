package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.network.NpcCommandPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.neoforge.network.codec.NeoForgeStreamCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.UUID;

/**
 * 客户端 → 服务端：建筑的管理操作。DEMOLISH 拆除，ABANDON 弃置。入住是脚本的交互（{@code core:BuildingBasics.Enter}），不在这里。
 */
public record BuildingActionPayload(Action action, UUID buildingId, List<Integer> npcIds, int index) implements CustomPacketPayload {
    /** 离屋已经是脚本技能（core:BuildingBasics.Leave），不在这里。 */
    /** APPROACH：选中的 NPC 走到这座建筑的入口（任何建筑都行，不是交互）。 */
    public enum Action { DEMOLISH, ABANDON, APPROACH }

    public static final Type<BuildingActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "building_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BuildingActionPayload> STREAM_CODEC = StreamCodec.composite(
            NeoForgeStreamCodecs.enumCodec(Action.class), BuildingActionPayload::action,
            UUIDUtil.STREAM_CODEC, BuildingActionPayload::buildingId,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(NpcCommandPayload.MAX_NPCS)), BuildingActionPayload::npcIds,
            ByteBufCodecs.VAR_INT, BuildingActionPayload::index,
            BuildingActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BuildingActionPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        BuildingInstance building = BuildingManager.get(level).get(payload.buildingId());
        if (building == null || building.bounds().getCenter().distSqr(player.blockPosition()) > NpcCommands.COMMAND_RANGE * NpcCommands.COMMAND_RANGE) {
            return;
        }
        if (payload.action() == Action.APPROACH) {
            var door = net.minecraft.world.phys.Vec3.atBottomCenterOf(Housing.exitSpot(level, building));
            for (com.gaodynasty.gdynworld.internal.npc.GdynNpc npc : NpcCommands.commandable(player, payload.npcIds())) {
                NpcCommands.order(player, npc, new com.gaodynasty.gdynworld.internal.npc.task.MoveTask(door));
            }
            return;
        }
        // 拆、弃：只有这座建筑自己这一方（无主的谁都行，OP 都行）。
        if (!player.hasPermissions(2)) {
            var f = com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server);
            var rel = f.relation(f.ownerKey(player.getUUID()), building.ownerKey(f));
            if (rel != com.gaodynasty.gdynworld.api.script.Relation.SELF && rel != com.gaodynasty.gdynworld.api.script.Relation.NONE) {
                com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, "fail.gdynworld.not_your_building");
                return;
            }
        }
        switch (payload.action()) {
            case DEMOLISH -> demolish(player, level, building, payload.npcIds());
            case ABANDON -> abandon(level, building);
            case APPROACH -> {}
        }
    }

    /**
     * 遗弃：这个地方不再是建筑物。方块仍然是平坦的方块，不管它是多远建成的。它的建造/拆毁地点停止，居民出，存储的物品掉下来。
     */
    private static void abandon(ServerLevel level, BuildingInstance building) {
        var sites = com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(level);
        for (var site : new java.util.ArrayList<>(sites.all())) {
            boolean ours = site instanceof com.gaodynasty.gdynworld.internal.npc.task.BuildOrder b && building.id().equals(b.building())
                    || site instanceof com.gaodynasty.gdynworld.internal.npc.task.DigOrder d && building.id().equals(d.building());
            if (ours) {
                sites.cancel(site.id());
            }
        }
        BuildingManager.get(level).remove(building.id());
    }

    /**
     * 拆除：选择的NPC像任何挖掘指令一样挖掘建筑物方块 (落入他们的背包，原版掠夺).居民出场。建筑物保持 (被标记为被拆除) 直到其最后一个方块消失，所以取消挖掘地点保留它。需要单位完成工作。
     */
    private static void demolish(ServerPlayer player, ServerLevel level, BuildingInstance building, List<Integer> ids) {
        List<GdynNpc> npcs = new java.util.ArrayList<>(NpcCommands.commandable(player, ids));
        if (npcs.isEmpty()) {
            // 在建筑物本身下令：居民们出来拆除它。
            List<UUID> residents = new java.util.ArrayList<>();
            building.residents().forEach(tag -> {
                if (tag.hasUUID("UUID")) {
                    residents.add(tag.getUUID("UUID"));
                }
            });
            Housing.evictAll(level, building);
            for (UUID id : residents) {
                if (level.getEntity(id) instanceof GdynNpc npc) {
                    npcs.add(npc);
                }
            }
        }
        if (npcs.isEmpty()) {
            com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, "message.gdynworld.demolish_need_units");
            return;
        }
        BuildingType type = BuildingTypes.get(player.server).get(building.typeId());
        var template = type != null ? Blueprints.get(level, type.structure()) : null;
        List<net.minecraft.core.BlockPos> blocks = new java.util.ArrayList<>();
        if (template != null) {
            BlueprintCells.placed(BlueprintCells.of(template), building.origin(), building.rotation()).forEach((pos, state) -> {
                if (!BlueprintCells.isSecondary(state) && level.isLoaded(pos) && com.gaodynasty.gdynworld.internal.building.Dyeables.matches(level.getBlockState(pos), state)
                        && com.gaodynasty.gdynworld.internal.npc.task.DigOrder.breakable(level, pos)) {
                    blocks.add(pos);
                }
            });
        }
        if (blocks.isEmpty()) {
            BuildingManager.get(level).remove(building.id()); // 没有什么可以拆掉的
            return;
        }
        // 住户留在建筑中，直到建筑停止运作，届时常规检查会让他们离开。
        building.setDemolishing(true); // 在最后一个方块结束时，记录会消失。取消将保持它
        var order = new com.gaodynasty.gdynworld.internal.npc.task.DigOrder(level, blocks, building.id());
        com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(level).add(order);
        npcs.forEach(npc -> NpcCommands.order(player, npc, new com.gaodynasty.gdynworld.internal.npc.task.DigTask(order)));
    }
}
