package com.gaodynasty.gdynworld.internal.slot.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 脚本方块共用的方块实体：3D 几何体和着色器特效靠它画（{@code SlotBlockRenderer}），定时回调靠它的 ticker，
 * 每一格自己的数据存在 {@link #data}（跟着存档、同步给客户端）。只有需要的脚本方块才有（{@link ContentSpec#entity}）。
 */
public final class SlotBlockEntity extends BlockEntity {
    public CompoundTag data = new CompoundTag();

    public SlotBlockEntity(BlockPos pos, BlockState state) {
        super(ContentSlots.BLOCK_ENTITY.get(), pos, state);
    }

    /** 数据改了：存档标脏、发给看得到的客户端。 */
    public void changed() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("data", data.copy());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        data = tag.getCompound("data");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.put("data", data.copy());
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
