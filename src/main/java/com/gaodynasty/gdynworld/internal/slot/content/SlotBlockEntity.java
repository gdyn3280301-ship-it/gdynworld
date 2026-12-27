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
    private BlockPorts ports;

    public BlockPorts ports() {
        if (level==null || level.isClientSide || isRemoved()) return null;
        if (ports==null && getBlockState().getBlock() instanceof SlotBlock slot && slot.boundId!=null) {
            var def=ContentSlots.blockHandle(slot.boundId);
            if (def!=null && (def.inventoryRows()>0 || def.tankCapacity()>0 || def.energyCapacity()>0))
                ports=new BlockPorts(this,def);
        }
        return ports;
    }

    void dropInventory(net.minecraft.world.level.Level world,BlockPos pos) {
        if (ports!=null && ports.inventory!=null) net.minecraft.world.Containers.dropContents(world,pos,ports.inventory);
    }
    public record Surface(BlockState camo, Carving grid) {}
    public static final net.neoforged.neoforge.client.model.data.ModelProperty<Surface> SURFACE =
            new net.neoforged.neoforge.client.model.data.ModelProperty<>();
    private volatile Surface surface = new Surface(null,null);

    public BlockState camo() { return surface.camo(); }
    public Carving grid() { return surface.grid(); }

    public boolean setCamo(BlockState state) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel server) || !server.getServer().isSameThread()
                || state != null && (state.isAir() || state.getBlock() instanceof SlotBlock)
                || state == camo()) return false;
        surface = new Surface(state,grid());
        changed();
        return true;
    }

    public void setGrid(Carving value) {
        surface = new Surface(camo(),value);
        if (level instanceof com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel space)
            space.geometryChanged(worldPosition);
        else if (level instanceof net.minecraft.server.level.ServerLevel server)
            com.gaodynasty.gdynworld.internal.physics.builtin.BuiltinBackend.blockChanged(server,worldPosition);
        changed();
    }

    @Override public net.neoforged.neoforge.client.model.data.ModelData getModelData() {
        var snapshot=surface;
        return snapshot.camo()==null && snapshot.grid()==null ? net.neoforged.neoforge.client.model.data.ModelData.EMPTY
                : net.neoforged.neoforge.client.model.data.ModelData.builder().with(SURFACE,snapshot).build();
    }

    private void writeSurface(CompoundTag tag) {
        if (camo()!=null) tag.put("camo", net.minecraft.nbt.NbtUtils.writeBlockState(camo()));
        if (grid()!=null) tag.put("carving",grid().save());
    }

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
        if (ports!=null) tag.put("ports",ports.save(registries));
        tag.put("data", data.copy());
        writeSurface(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("ports")) ports=BlockPorts.load(this,tag.getCompound("ports"),registries);
        data = tag.getCompound("data");
        BlockState material=tag.contains("camo") ? net.minecraft.nbt.NbtUtils.readBlockState(
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.asLookup(),tag.getCompound("camo")) : null;
        if (material!=null && (material.isAir() || material.getBlock() instanceof SlotBlock)) material=null;
        boolean redraw = material!=null || tag.contains("carving") || camo()!=null || grid()!=null;
        surface = new Surface(material,tag.contains("carving") ? Carving.load(tag.getCompound("carving")) : null);
        if (redraw && level!=null && level.isClientSide) {
            requestModelDataUpdate();
            level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),11);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.put("data", data.copy());
        writeSurface(tag);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
