package com.gaodynasty.gdynworld.internal.npc.menu;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.network.SetNpcViewsPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Server side of unit views: opens the {@link ControlMenu} with the requested NPCs, and every tick
 * drops NPCs that can no longer be viewed (died, unloaded, out of range, backpack resized) by
 * reopening the menu without them.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class NpcViews {
    private NpcViews() {}

    public static void handle(SetNpcViewsPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        List<GdynNpc> npcs = new ArrayList<>();
        boolean tooFar = false;
        for (int id : new LinkedHashSet<>(payload.npcIds())) {
            if (player.serverLevel().getEntity(id) instanceof GdynNpc npc && npc.isAlive()) {
                if (ControlMenu.canView(player, npc)) {
                    npcs.add(npc);
                } else {
                    tooFar = true;
                }
            }
        }
        if (tooFar) {
            player.displayClientMessage(Component.translatable("message.gdynworld.npc_too_far"), true);
        }
        List<BuildingInstance> buildings = new ArrayList<>();
        BuildingManager manager = BuildingManager.get(player.serverLevel());
        for (java.util.UUID id : new LinkedHashSet<>(payload.buildingIds())) {
            BuildingInstance b = manager.get(id);
            if (b != null) {
                buildings.add(b);
            }
        }
        open(player, npcs, buildings);
    }

    /** Opens the control menu with these NPCs and buildings, or goes back to the plain inventory if there are none. */
    static void open(ServerPlayer player, List<GdynNpc> npcs, List<BuildingInstance> buildings) {
        if (npcs.isEmpty() && buildings.isEmpty()) {
            if (player.containerMenu instanceof ControlMenu) {
                player.closeContainer();
            }
            return;
        }
        if (player.containerMenu instanceof ControlMenu) {
            // Swap menus without a close packet in between, so the client goes straight from the
            // old control screen to the new one (no flicker, mouse stays where it is).
            player.doCloseContainer();
        }
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new ControlMenu(id, inventory, npcs, buildings),
                        Component.translatable("screen." + GdynWorld.MOD_ID + ".control_mode")),
                buf -> ControlMenu.writeOpenData(buf, npcs, buildings, player));
    }

    @SubscribeEvent
    static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && player.containerMenu instanceof ControlMenu menu) {
            List<GdynNpc> valid = menu.validNpcs(player);
            if (valid.size() != menu.npcCount() || (player.tickCount % 10 == 0 && menu.buildingsStale(player))) {
                open(player, valid, menu.liveBuildings(player));
            }
        }
    }
}
