package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.npc.NpcDirty;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AttributeMap.class)
abstract class AttributeRevisionMixin implements NpcDirty.AttributesVersion {
    @Unique private long gdynworld$revision;
    @Override public long gdynworld$attributesVersion() { return gdynworld$revision; }
    @Inject(method = "onAttributeModified", at = @At("HEAD"))
    private void gdynworld$changed(CallbackInfo ci) { gdynworld$revision++; }
}
