package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.ManagedScript;
import net.minecraft.client.gui.screens.Screen;

/** Local-only entry point. Runs outside a world. No player, server or remote assets are required. */
public abstract class MenuScript extends ManagedScript {
    public void init() {}
    public void tick() {}
    public void render(Screen screen,net.minecraft.client.gui.GuiGraphics graphics,int mouseX,int mouseY,float partialTick) {}
    /** Also called for the very first title screen before normal screen subscriptions are ready. */
    public Screen opening(Screen screen) { return screen; }
    public void close() {}
}
