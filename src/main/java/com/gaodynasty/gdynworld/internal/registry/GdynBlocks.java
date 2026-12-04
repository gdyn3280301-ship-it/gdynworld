package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.block.StorageCrateBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GdynBlocks {
    public static final DeferredRegister.Blocks REGISTER = DeferredRegister.createBlocks(GdynWorld.MOD_ID);

    public static final DeferredBlock<StorageCrateBlock> STORAGE_CRATE = REGISTER.register("storage_crate",
            () -> new StorageCrateBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.5F).sound(SoundType.WOOD)));

    private GdynBlocks() {}
}
