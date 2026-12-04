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
 * 单位视图的服务器侧：用请求的NPC打开{@link ControlMenu},每个tick通过重新打开菜单而不再能够查看的NPC(死亡，卸下，超出范围，背包调整大小)。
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

    /** 为指定的 NPC 和建筑打开控制菜单。列表都为空时，回到普通玩家物品栏。 */
    static void open(ServerPlayer player, List<GdynNpc> npcs, List<BuildingInstance> buildings) {
        if (npcs.isEmpty() && buildings.isEmpty()) {
            if (player.containerMenu instanceof ControlMenu) {
                player.closeContainer();
            }
            return;
        }
        if (player.containerMenu instanceof ControlMenu) {
            // 客户直接从
            // 旧控制屏幕到新屏幕(不闪烁，鼠标留在原处)。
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
