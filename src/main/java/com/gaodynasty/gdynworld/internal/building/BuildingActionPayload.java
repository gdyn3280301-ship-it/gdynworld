package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.network.NpcCommandPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import com.gaodynasty.gdynworld.internal.npc.task.EnterBuildingTask;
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
 * Client → server: housing orders for a building. ENTER: these NPCs go live there. EVICT: resident
 * {@code index} comes out. EVICT_ALL: everyone comes out.
 */
public record BuildingActionPayload(Action action, UUID buildingId, List<Integer> npcIds, int index) implements CustomPacketPayload {
    public enum Action { ENTER, EVICT, EVICT_ALL, DEMOLISH, ABANDON }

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
        switch (payload.action()) {
            case ENTER -> {
                if (!Housing.hasRoom(level, building)) {
                    player.displayClientMessage(Component.translatable(building.functional()
                            ? "message.gdynworld.housing_full" : "message.gdynworld.housing_not_working"), true);
                    return;
                }
                List<GdynNpc> npcs = NpcCommands.commandable(player, payload.npcIds());
                npcs.forEach(npc -> npc.setTask(new EnterBuildingTask(building.id())));
            }
            case EVICT -> Housing.evict(level, building, payload.index());
            case EVICT_ALL -> Housing.evictAll(level, building);
            case DEMOLISH -> demolish(player, level, building, payload.npcIds());
            case ABANDON -> abandon(level, building);
        }
    }

    /**
     * Abandon: the place stops being a building; the blocks stay as plain blocks, however far it
     * was built. Its build / demolish sites stop, residents come out, stored items drop.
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
     * Demolish: the selected NPCs dig the building's blocks down like any dig order (drops go to
     * their backpacks, vanilla loot). Residents come out; the building stays (marked as being demolished)
     * until its last block is gone, so cancelling the dig site keeps it. Needs units to do the work.
     */
    private static void demolish(ServerPlayer player, ServerLevel level, BuildingInstance building, List<Integer> ids) {
        List<GdynNpc> npcs = new java.util.ArrayList<>(NpcCommands.commandable(player, ids));
        if (npcs.isEmpty()) {
            // Ordered from the building itself: its residents come out and take it down.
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
            player.displayClientMessage(Component.translatable("message.gdynworld.demolish_need_units"), true);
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
            BuildingManager.get(level).remove(building.id()); // nothing left to take down
            return;
        }
        // Residents stay until the building stops working (then the normal check lets them out).
        building.setDemolishing(true); // the record goes when the last block does; cancelling keeps it
        var order = new com.gaodynasty.gdynworld.internal.npc.task.DigOrder(level, blocks, building.id());
        com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(level).add(order);
        npcs.forEach(npc -> npc.setTask(new com.gaodynasty.gdynworld.internal.npc.task.DigTask(order)));
    }
}
