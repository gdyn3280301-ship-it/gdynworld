package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.HudSprites;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Gui.class)
abstract class HudGroupMixin {
    @WrapMethod(method = "renderHearts", require = 0)
    private void gdynworld$hearts(GuiGraphics g, Player p, int x, int y, int h, int index, float max,
                                  int hp, int shown, int absorb, boolean flash, Operation<Void> original) {
        boolean batch = HudSprites.begin(g);
        try { original.call(g, p, x, y, h, index, max, hp, shown, absorb, flash); }
        finally { if (batch) HudSprites.end(); }
    }

    @WrapMethod(method = "renderFood", require = 0)
    private void gdynworld$food(GuiGraphics g, Player p, int y, int x, Operation<Void> original) {
        boolean batch = HudSprites.begin(g);
        try { original.call(g, p, y, x); }
        finally { if (batch) HudSprites.end(); }
    }

    @WrapMethod(method = "renderArmor", require = 0)
    private static void gdynworld$armor(GuiGraphics g, Player p, int y, int rows, int h, int x, Operation<Void> original) {
        boolean batch = HudSprites.begin(g);
        try { original.call(g, p, y, rows, h, x); }
        finally { if (batch) HudSprites.end(); }
    }
}
