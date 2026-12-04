package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.gaodynasty.gdynworld.internal.client.control.ControlSelection;
import com.gaodynasty.gdynworld.internal.script.ScriptNet;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * 脚本的客户端：打开服务器要求的编辑器，并告诉服务器哪个单位报告的技能(控制模式中的当前选择。没有其他选择)。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ScriptClient {
    private static List<Integer> lastWatch = List.of();
    private static List<java.util.UUID> lastBuildings = List.of();
    private static List<java.util.UUID> lastSelectedBuildings = List.of();
    private static int watchRevision;

    private ScriptClient() {}

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        com.gaodynasty.gdynworld.internal.client.control.ControlSelection.resolveArriving(); // 刚请出来的住户
        com.gaodynasty.gdynworld.internal.client.control.ControlSelection.resolveInside();   // 进屋又出来的选中单位
        ScriptNet.OpenEditorPayload editor = ScriptNet.pendingEditor;
        if (editor != null) {
            ScriptNet.pendingEditor = null;
            var screen = com.gaodynasty.gdynworld.api.script.client.ClientUi.screen("script_editor", mc.screen, () -> new ScriptEditorScreen(editor));
            if (mc.screen instanceof com.gaodynasty.gdynworld.internal.client.control.ControlModeScreen<?> control && screen instanceof ScriptEditorScreen ed) {
                ed.closeWith(control::closeOverlay);   // 控制界面里：作为子界面打开，关了回到控制界面
                control.openOverlay(ed);
            } else {
                mc.setScreen(screen);
            }
        }
        if (mc.getConnection() == null) {
            lastWatch = List.of();
            lastBuildings = List.of();
            lastSelectedBuildings = List.of();
            if (!ScriptNet.clientGroups().isEmpty()) {
                ScriptNet.beginClientWatch(++watchRevision);
            }
            return;
        }
        List<Integer> watch = ControlCamera.isActive() ? ControlSelection.ids() : List.of();
        if (watch.size() > ScriptNet.MAX_PARTICIPANTS) {   // 技能汇总要覆盖整个选区（最多和普通命令一样多）；逐个单位的细节服务端只发前面的
            watch = watch.subList(0, ScriptNet.MAX_PARTICIPANTS);
        }
        List<java.util.UUID> buildings = ControlCamera.isActive() ? ControlSelection.watchedBuildings() : List.of();
        if (buildings.size() > ScriptNet.MAX_WATCH) {
            buildings = buildings.subList(0, ScriptNet.MAX_WATCH);
        }
        List<java.util.UUID> selectedBuildings = ControlCamera.isActive()
                ? ControlSelection.buildingViews().stream().limit(ScriptNet.MAX_WATCH).map(v -> v.id()).toList()
                : List.of();
        if (!watch.equals(lastWatch) || !buildings.equals(lastBuildings) || !selectedBuildings.equals(lastSelectedBuildings)) {
            lastWatch = List.copyOf(watch);
            lastBuildings = List.copyOf(buildings);
            lastSelectedBuildings = selectedBuildings;
            ScriptNet.beginClientWatch(++watchRevision);
            PacketDistributor.sendToServer(new ScriptNet.WatchPayload(watchRevision, lastWatch, lastBuildings, lastSelectedBuildings));
        }
    }
}
