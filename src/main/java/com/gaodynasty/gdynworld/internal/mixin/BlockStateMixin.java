package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.state.Burning;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateMixin implements Burning.Known {
    @Unique private int gdynworld$burning;

    @Override
    public int gdynworld$burning() {
        return gdynworld$burning;
    }

    @Override
    public void gdynworld$setBurning(int known) {
        gdynworld$burning = known;
    }
}
