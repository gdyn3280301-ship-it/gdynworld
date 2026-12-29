package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.state.Burning;
import net.minecraft.world.level.block.state.BlockBehaviour;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateMixin implements Burning.Known {
    @Unique private int gdynworld$burning;
    // Generation, three known bits and three value bits. Concurrent misses can only lose a cache hit.
    @Unique private int gdynworld$movementTags;

    @WrapOperation(method = "is(Lnet/minecraft/tags/TagKey;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Holder$Reference;is(Lnet/minecraft/tags/TagKey;)Z"))
    private boolean gdynworld$movementTag(Holder.Reference<Block> holder, TagKey<Block> tag, Operation<Boolean> original) {
        int bit = tag == BlockTags.CLIMBABLE ? 1 : tag == BlockTags.FENCES ? 2 : tag == BlockTags.WALLS ? 4 : 0;
        if (bit == 0 || !GdynServerConfig.blockTagCache()) return original.call(holder, tag);
        int generation = Burning.age() << 6;
        int packed = gdynworld$movementTags;
        if ((packed & ~63) != generation) packed = generation;
        if ((packed & bit) != 0) return (packed & (bit << 3)) != 0;
        boolean value = original.call(holder, tag);
        gdynworld$movementTags = packed | bit | (value ? bit << 3 : 0);
        return value;
    }

    @Override
    public int gdynworld$burning() {
        return gdynworld$burning;
    }

    @Override
    public void gdynworld$setBurning(int known) {
        gdynworld$burning = known;
    }
}
