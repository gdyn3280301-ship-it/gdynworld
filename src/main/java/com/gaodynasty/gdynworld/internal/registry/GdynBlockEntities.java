package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.block.StorageCrateBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid = GdynWorld.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class GdynBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> REGISTER = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, GdynWorld.MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<StorageCrateBlockEntity>> STORAGE_CRATE = REGISTER.register("storage_crate",
            () -> BlockEntityType.Builder.of(StorageCrateBlockEntity::new, GdynBlocks.STORAGE_CRATE.get()).build(null));

    private GdynBlockEntities() {}

    /** 货箱是管道、模具和NPC的处理器(蒸汽机直接使用集装箱)。 */
    @SubscribeEvent
    static void onCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, STORAGE_CRATE.get(), (crate, side) -> new InvWrapper(crate));
    }
}
