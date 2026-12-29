package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.movement.FlatGround;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.stream.Stream;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class NpcAirProbeMixin {
    // Vanilla only asks this stream for FIRE and lava. Respect data packs changing the tag.
    @WrapOperation(method = "move", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockStatesIfLoaded(Lnet/minecraft/world/phys/AABB;)Ljava/util/stream/Stream;"))
    private Stream<BlockState> gdynworld$fire(Level level, AABB box, Operation<Stream<BlockState>> original) {
        if ((Object)this instanceof GdynNpc npc && !level.isClientSide && GdynServerConfig.npcAirProbe()
                && FlatGround.onlyAir(npc, box) && !Blocks.AIR.defaultBlockState().is(BlockTags.FIRE)
                && !Blocks.CAVE_AIR.defaultBlockState().is(BlockTags.FIRE)
                && !Blocks.VOID_AIR.defaultBlockState().is(BlockTags.FIRE)) return Stream.empty();
        return original.call(level, box);
    }

    // Keep unloaded-chunk checks and the NPC's isPushedByFluid hook before the empty scan.
    @Inject(method = "updateFluidHeightAndDoFluidPushing()V", cancellable = true, require = 0,
            at = @At(value = "NEW", target = "()Lnet/minecraft/core/BlockPos$MutableBlockPos;"))
    private void gdynworld$dry(CallbackInfo ci, @Local AABB box) {
        if ((Object)this instanceof GdynNpc npc && !npc.level().isClientSide
                && GdynServerConfig.npcAirProbe() && FlatGround.onlyAir(npc, box)) ci.cancel();
    }

    @Inject(method = "isInWall", cancellable = true, require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;betweenClosedStream(Lnet/minecraft/world/phys/AABB;)Ljava/util/stream/Stream;"))
    private void gdynworld$clearEyes(CallbackInfoReturnable<Boolean> ci, @Local AABB box) {
        if ((Object)this instanceof GdynNpc npc && !npc.level().isClientSide
                && GdynServerConfig.npcAirProbe() && FlatGround.onlyAir(npc, box)) ci.setReturnValue(false);
    }
}
