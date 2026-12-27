package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ScriptBlock.Port;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

/** No script callbacks or loaders are retained by the capability cache. */
@EventBusSubscriber(modid=GdynWorld.MOD_ID,bus=EventBusSubscriber.Bus.MOD)
public final class BlockPorts {
    @SubscribeEvent
    static void register(RegisterCapabilitiesEvent event) {
        var type=ContentSlots.BLOCK_ENTITY.get();
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK,type,(be,side)->{
            var ports=be.ports();
            return ports==null || !ports.exposed(Port.ITEMS,side) ? null : ports.items;
        });
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,type,(be,side)->{
            var ports=be.ports();
            return ports==null || !ports.exposed(Port.FLUID,side) ? null : ports.tank;
        });
        event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK,type,(be,side)->{
            var ports=be.ports();
            return ports==null || !ports.exposed(Port.ENERGY,side) ? null : ports.energy;
        });
    }

    private int faces;
    private boolean exposed(Port port,Direction side) {
        // Null side is internal/unsided access, not a directional pipe.
        return side==null || (faces & (1<<(6*port.ordinal()+side.ordinal())))!=0;
    }
    public final SimpleContainer inventory;
    private final InvWrapper items;
    private final FluidTank tank;
    private final EnergyStorage energy;

    BlockPorts(SlotBlockEntity be,com.gaodynasty.gdynworld.api.script.ScriptBlock definition) {
        this(be,definition.inventoryRows(),definition.tankCapacity(),definition.energyCapacity());
        for(var port:Port.values()) faces|=definition.portMask(port)<<(6*port.ordinal());
    }

    private BlockPorts(SlotBlockEntity be,int rows,int fluid,int fe) {
        inventory=rows<=0 ? null : new SimpleContainer(rows*9) {
            @Override public boolean stillValid(Player player) {
                if(be.isRemoved()) return false;
                if(be.getLevel() instanceof com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel space) {
                    var at=be.getBlockPos();
                    if(space.owner()!=player.level() || space.getBlockEntity(at)!=be || space.piece(at)==null) return false;
                    double reach=player.blockInteractionRange()+4;
                    return player.getEyePosition().distanceToSqr(space.real(at.getCenter()))<=reach*reach;
                }
                return be.getLevel()==player.level() && net.minecraft.world.Container.stillValidBlockEntity(be,player);
            }
            @Override public void setChanged() {
                super.setChanged();
                be.setChanged();
            }
        };
        items=inventory==null ? null : new InvWrapper(inventory);
        tank=fluid<=0 ? null : new FluidTank(fluid) {
            @Override protected void onContentsChanged() { be.setChanged(); }
        };
        energy=fe<=0 ? null : new EnergyStorage(fe) {
            @Override public int receiveEnergy(int amount,boolean simulate) {
                int n=super.receiveEnergy(Math.max(0,amount),simulate);
                if (!simulate && n>0) be.setChanged();
                return n;
            }
            @Override public int extractEnergy(int amount,boolean simulate) {
                int n=super.extractEnergy(Math.max(0,amount),simulate);
                if (!simulate && n>0) be.setChanged();
                return n;
            }
        };
    }

    CompoundTag save(HolderLookup.Provider registries) {
        var out=new CompoundTag();
        out.putInt("faces",faces);
        if (inventory!=null) {
            out.putInt("rows",inventory.getContainerSize()/9);
            ContainerHelper.saveAllItems(out,inventory.getItems(),registries);
        }
        if (tank!=null) {
            out.putInt("capacity",tank.getCapacity());
            out.put("fluid",tank.writeToNBT(registries,new CompoundTag()));
        }
        if (energy!=null) {
            out.putInt("maxEnergy",energy.getMaxEnergyStored());
            out.put("energy",energy.serializeNBT(registries));
        }
        return out;
    }

    static BlockPorts load(SlotBlockEntity be,CompoundTag tag,HolderLookup.Provider registries) {
        // Keep the saved dimensions even if a definition changed. Never truncate occupied slots on reload.
        var ports=new BlockPorts(be,Math.clamp(tag.getInt("rows"),0,6),tag.getInt("capacity"),tag.getInt("maxEnergy"));
        ports.faces=tag.getInt("faces");
        if (ports.inventory!=null) ContainerHelper.loadAllItems(tag,ports.inventory.getItems(),registries);
        if (ports.tank!=null) ports.tank.readFromNBT(registries,tag.getCompound("fluid"));
        if (ports.energy!=null && tag.contains("energy")) ports.energy.deserializeNBT(registries,tag.get("energy"));
        return ports;
    }
}
