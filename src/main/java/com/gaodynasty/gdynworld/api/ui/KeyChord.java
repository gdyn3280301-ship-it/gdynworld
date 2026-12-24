package com.gaodynasty.gdynworld.api.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/** 一个键加上 Ctrl、Shift、Alt。{@code key} 是 GLFW 键码，没设是 -1。 */
public record KeyChord(int key, int mods) {
    public static final KeyChord NONE = new KeyChord(-1, 0);

    public String label() {
        if (key < 0) return "";
        return ((mods & GLFW.GLFW_MOD_CONTROL) != 0 ? "Ctrl+" : "") + ((mods & GLFW.GLFW_MOD_SHIFT) != 0 ? "Shift+" : "") + ((mods & GLFW.GLFW_MOD_ALT) != 0 ? "Alt+" : "")
                + InputConstants.Type.KEYSYM.getOrCreate(key).getDisplayName().getString();
    }

    /** 和游戏里已有的哪个按键撞了，返回它的名字。带 Ctrl、Alt 的不算。 */
    public @Nullable String clash() {
        if (key < 0 || (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) != 0) return null;
        for (var k : Minecraft.getInstance().options.keyMappings) if (k.getKey().getType() == InputConstants.Type.KEYSYM && k.getKey().getValue() == key) return net.minecraft.client.resources.language.I18n.get(k.getName());
        return null;
    }
}
