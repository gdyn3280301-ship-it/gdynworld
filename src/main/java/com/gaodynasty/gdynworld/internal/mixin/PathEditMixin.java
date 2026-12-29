package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.npc.ai.path.NavigationIndex;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Path.class)
abstract class PathEditMixin implements NavigationIndex.PathWatch {
    @Unique private boolean gdynworld$tracked;
    @Override public void gdynworld$track() { gdynworld$tracked = true; }
    @Inject(method = {"truncateNodes", "replaceNode"}, at = @At("HEAD"))
    private void gdynworld$edited(CallbackInfo ci) {
        if (gdynworld$tracked) { gdynworld$tracked = false; NavigationIndex.pathEdited(); }
    }
}
