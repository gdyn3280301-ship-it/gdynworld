package com.gaodynasty.gdynworld.internal.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.registries.RegistryManager;

/** 仅由客户端主线程推进。服务器始终在自己的线程保存，直到线程退出才恢复注册表。 */
public final class WorldExit {
    private static IntegratedServer server;
    private static boolean revert;
    private static Screen target;
    private static Screen saving;

    public static void begin(IntegratedServer current) {
        server = current;
    }

    public static boolean pending() { return server != null; }
    public static void deferRegistryRestore() { revert = true; }

    public static Screen route(Screen next) {
        if (!pending() || next == saving) return next;
        target = next;
        if (saving == null) saving = new GenericMessageScreen(Component.translatable("menu.savingLevel"));
        return saving;
    }

    public static void poll(Minecraft mc) {
        if (pending() && server.isShutdown()) complete(mc, true);
    }

    public static void await(Minecraft mc) {
        if (!pending()) return;
        while (!server.isShutdown()) {
            if (!mc.pollTask()) java.util.concurrent.locks.LockSupport.parkNanos(500_000L);
        }
        complete(mc, false);
    }

    private static void complete(Minecraft mc, boolean show) {
        Screen next = target;
        target = saving = null;
        server = null;
        if (revert) {
            revert = false;
            RegistryManager.revertToFrozen();
        }
        if (show) mc.setScreen(next);
    }

    private WorldExit() {}
}
