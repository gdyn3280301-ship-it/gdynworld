package com.gaodynasty.gdynworld.internal.client.npc;

import net.minecraft.client.Minecraft;

import java.util.List;

/** 客户端入口：法杖对着空气右键时打开复制库（不在控制模式，放出来的放在看着的地方）。 */
public final class NpcLibraryClient {
    private NpcLibraryClient() {}

    public static void openStandalone() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new NpcLibraryScreen(mc.screen, List::of, null));
    }
}
