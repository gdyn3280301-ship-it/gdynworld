package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.text.Pinyin;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.world.level.storage.LevelSummary;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 选择世界的搜索框没用搜索表。 */
@Mixin(WorldSelectionList.class)
abstract class WorldSearchMixin {
    @ModifyReturnValue(method = "filterAccepts", at = @At("RETURN"))
    private boolean gdynworld$pinyin(boolean found, String filter, LevelSummary level) { return found || Pinyin.matches(level.getLevelName(), filter); }
}
