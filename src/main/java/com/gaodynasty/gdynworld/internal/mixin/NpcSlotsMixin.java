package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.concurrent.ReactiveHopper;
import com.gaodynasty.gdynworld.internal.npc.NpcDirty;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Observe successful writes only. Plain vanilla lists retain their backing storage and get() implementation. */
@Mixin(NonNullList.class)
abstract class NpcSlotsMixin implements NpcDirty.Slots, ReactiveHopper.Inventory {
    @Unique private NpcDirty gdynworld$equipment;
    // Zero means untracked. Tracked fixed-size storage holds occupied slots plus one.
    @Unique private int gdynworld$occupancy;
    @Override public void gdynworld$observe(NpcDirty owner) { gdynworld$equipment = owner; }
    @Override public void gdynworld$countSlots(int occupied) { gdynworld$occupancy = occupied + 1; }
    @Override public boolean gdynworld$vacant() { return gdynworld$occupancy == 1; }

    @ModifyExpressionValue(method = "set(ILjava/lang/Object;)Ljava/lang/Object;", at = @At(value = "INVOKE",
            target = "Ljava/util/List;set(ILjava/lang/Object;)Ljava/lang/Object;"))
    private Object gdynworld$slotWritten(Object previous, int index, Object value) {
        if (gdynworld$equipment != null) gdynworld$equipment.dirty();
        if (gdynworld$occupancy != 0) {
            if (previous != ItemStack.EMPTY) gdynworld$occupancy--;
            if (value != ItemStack.EMPTY) gdynworld$occupancy++;
        }
        return previous;
    }
}
