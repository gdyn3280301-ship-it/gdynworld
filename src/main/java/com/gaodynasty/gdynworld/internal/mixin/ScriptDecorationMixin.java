package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.api.script.WorldGeneration.Stage;
import com.gaodynasty.gdynworld.internal.world.Decorations;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkGenerator.class)
abstract class ScriptDecorationMixin {
    @Inject(method="applyBiomeDecoration",at=@At("HEAD"),require=0)
    private void lordera$before(WorldGenLevel level,ChunkAccess chunk,StructureManager structures,CallbackInfo ci) {
        Decorations.run(Stage.BEFORE_FEATURES,level,chunk,(ChunkGenerator)(Object)this);
    }
    @Inject(method="applyBiomeDecoration",at=@At("RETURN"),require=0)
    private void lordera$after(WorldGenLevel level,ChunkAccess chunk,StructureManager structures,CallbackInfo ci) {
        Decorations.run(Stage.AFTER_FEATURES,level,chunk,(ChunkGenerator)(Object)this);
    }
}
