package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.content.ContentSlots;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 独立方块定义。每次重载创建一个共享实例，已有注册对象仅挂接事件。 */
public abstract class BlockScript extends ScriptBase {
    public abstract String id();
    public void configure(ScriptBlock def) {}

    public InteractionResult onUse(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return InteractionResult.PASS;
    }
    public void onPlace(BlockState state, Level level, BlockPos pos) {}
    public void onBreak(BlockState state, Level level, BlockPos pos, Player player) {}
    public void onInside(BlockState state, Level level, BlockPos pos, Entity entity) {}
    public void onStep(BlockState state, Level level, BlockPos pos, Entity entity) {}
    public int tickInterval() { return 0; }
    public boolean keepsData() { return false; }
    public void onTick(BlockState state, ServerLevel level, BlockPos pos, CompoundTag data) {}
    public void onRandomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {}
    public @Nullable List<ItemStack> drops(BlockState state) { return null; }

    public static @Nullable Block blockOf(String id) {
        if (id == null) return null;
        Block bound = ContentSlots.blockOf(id);
        if (bound != null) return bound;
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null) return null;
        Block found = BuiltInRegistries.BLOCK.get(key);
        return found == Blocks.AIR ? null : found;
    }

    public static @Nullable Holder<Block> holderOf(String id) {
        Block value = blockOf(id);
        return value == null ? null : value.builtInRegistryHolder();
    }

    public static @Nullable ResourceLocation registryIdOf(String id) {
        Block value = blockOf(id);
        return value == null ? null : BuiltInRegistries.BLOCK.getKey(value);
    }

    public final Block block() {
        Block value = blockOf(id());
        return value == null ? Blocks.AIR : value;
    }

    public final ItemStack stack(int count) {
        Block value = blockOf(id());
        return value == null || count <= 0 ? ItemStack.EMPTY : new ItemStack(value, count);
    }

    public final boolean is(BlockState state) {
        return state.getBlock() == blockOf(id());
    }
}
