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
 * Client side of scripts: opens the editor the server asked for, and tells the server which units'
 * skills to report (the current selection in control mode; nothing otherwise).
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ScriptClient {
    private static List<Integer> lastWatch = List.of();

    private ScriptClient() {}

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ScriptNet.OpenEditorPayload editor = ScriptNet.pendingEditor;
        if (editor != null) {
            ScriptNet.pendingEditor = null;
            mc.setScreen(new ScriptEditorScreen(editor));
        }
        if (mc.getConnection() == null) {
            lastWatch = List.of();
            return;
        }
        List<Integer> watch = ControlCamera.isActive() ? ControlSelection.ids() : List.of();
        if (watch.size() > ScriptNet.MAX_WATCH) {
            watch = watch.subList(0, ScriptNet.MAX_WATCH);
        }
        if (!watch.equals(lastWatch)) {
            lastWatch = List.copyOf(watch);
            PacketDistributor.sendToServer(new ScriptNet.WatchPayload(lastWatch));
        }
    }
}
