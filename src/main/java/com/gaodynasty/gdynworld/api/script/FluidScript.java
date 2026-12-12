package com.gaodynasty.gdynworld.api.script;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

public abstract class FluidScript extends ScriptBase {
    public abstract String id();
    public void configure(ScriptFluid def) {}
    public void onInside(Level level, BlockPos pos, FluidState state, Entity entity) {}
    public int tickInterval() { return 0; }
    public void onTick(ServerLevel level, BlockPos pos, FluidState state) {}

    public static @Nullable Fluid fluidOf(String id) {
        if (id == null) return null;
        var bound = ScriptFluid.fluidOf(id);
        if (bound != null) return bound;
        var key = ResourceLocation.tryParse(id);
        var fluid = key == null ? null : BuiltInRegistries.FLUID.get(key);
        return fluid == Fluids.EMPTY ? null : fluid;
    }

    public static @Nullable LiquidBlock blockOf(String id) {
        if (id == null) return null;
        var bound = ScriptFluid.blockOf(id);
        if (bound != null) return bound;
        var fluid = fluidOf(id);
        if (fluid == null) return null;
        return fluid.defaultFluidState().createLegacyBlock().getBlock() instanceof LiquidBlock liquid ? liquid : null;
    }

    public static @Nullable Item bucketOf(String id) {
        if (id == null) return null;
        var bound = ScriptFluid.bucketOf(id);
        if (bound != null) return bound;
        var fluid = fluidOf(id);
        if (fluid == null) return null;
        var bucket = fluid.getBucket();
        return bucket == Items.AIR ? null : bucket;
    }

    public final @Nullable Fluid fluid() { return fluidOf(id()); }
    public final @Nullable Item bucket() { return bucketOf(id()); }

    public final boolean is(FluidState state) {
        var source = fluid();
        return source != null && state.getType().isSame(source);
    }
}
