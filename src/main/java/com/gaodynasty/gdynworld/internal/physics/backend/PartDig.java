package com.gaodynasty.gdynworld.internal.physics.backend;

import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** 挖得动的零件：挖起来（硬度、工具、声音、碎屑）像 {@code like}，掉 {@code item}，中键拿到的也是它。 */
public record PartDig(BlockState like, ItemStack item) {
    void write(RegistryFriendlyByteBuf b) {
        b.writeVarInt(Block.getId(like));
        ItemStack.OPTIONAL_STREAM_CODEC.encode(b, item);
    }

    static PartDig read(RegistryFriendlyByteBuf b) {
        return new PartDig(Block.stateById(b.readVarInt()), ItemStack.OPTIONAL_STREAM_CODEC.decode(b));
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        var t = new CompoundTag();
        t.put("like", NbtUtils.writeBlockState(like));
        t.put("item", item.saveOptional(registries));
        return t;
    }

    public static PartDig load(CompoundTag t, HolderGetter<Block> blocks, HolderLookup.Provider registries) {
        return new PartDig(NbtUtils.readBlockState(blocks, t.getCompound("like")), ItemStack.parseOptional(registries, t.getCompound("item")));
    }
}
