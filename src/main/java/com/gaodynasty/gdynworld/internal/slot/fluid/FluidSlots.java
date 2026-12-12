package com.gaodynasty.gdynworld.internal.slot.fluid;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ScriptFluid;
import com.gaodynasty.gdynworld.internal.registry.GdynCreativeTabs;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.Givables;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** 每组空位只有源流体参加 SlotAssignments 分配，其余注册项共享它的索引。 */
public final class FluidSlots {
    private static final DeferredRegister<FluidType> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, GdynWorld.MOD_ID);
    private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, GdynWorld.MOD_ID);
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, GdynWorld.MOD_ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, GdynWorld.MOD_ID);

    public static final SlotPool<Fluid> POOL = SlotPool.create(FLUIDS, "fluid", "fluid_slot_", 16,
            slot -> new SlotFlowingFluid.Source(slot, properties(slot)));
    private static final List<DeferredHolder<FluidType, SlotFluidType>> FLUID_TYPES = new ArrayList<>();
    private static final List<DeferredHolder<Fluid, SlotFlowingFluid.Flowing>> FLOWING = new ArrayList<>();
    private static final List<DeferredHolder<Block, SlotLiquidBlock>> LIQUIDS = new ArrayList<>();
    private static final List<DeferredHolder<Item, SlotBucketItem>> BUCKETS = new ArrayList<>();

    public record Settings(@Nullable String id, int color, int fog, ResourceLocation still, ResourceLocation flowing,
                           int light, int viscosity, int density, int tickRate, int distance,
                           boolean infinite, boolean flammable, int temperature) {
        int dropOff() { return Math.max(1, 8 / distance); }
        int horizontalSupply() { return distance * dropOff(); }
    }

    private static final Settings DEFAULT = new Settings(null, ScriptFluid.WATER_COLOR, ScriptFluid.WATER_COLOR & 0xFFFFFF,
            ResourceLocation.parse(ScriptFluid.WATER_STILL), ResourceLocation.parse(ScriptFluid.WATER_FLOW),
            0, 1000, 1000, 5, 8, false, false, 300);

    private static volatile Settings[] settings = new Settings[0];

    static {
        for (int i = 0; i < POOL.size(); i++) {
            int slot = i;
            String name = name(slot);
            FLUID_TYPES.add(TYPES.register(name, () -> new SlotFluidType(slot, FluidType.Properties.create()
                    .sound(SoundActions.BUCKET_FILL, SoundEvents.BUCKET_FILL)
                    .sound(SoundActions.BUCKET_EMPTY, SoundEvents.BUCKET_EMPTY))));
            FLOWING.add(FLUIDS.register(name + "_flowing", () -> new SlotFlowingFluid.Flowing(slot, properties(slot))));
            LIQUIDS.add(BLOCKS.register(name, () -> new SlotLiquidBlock(slot, (BaseFlowingFluid) POOL.get(slot),
                    BlockBehaviour.Properties.of().noCollission().strength(100).noLootTable().liquid().replaceable().noOcclusion())));
            BUCKETS.add(ITEMS.register(name + "_bucket", () -> new SlotBucketItem(slot, POOL.get(slot),
                    new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1))));
        }
        Givables.register("fluid_bucket", () -> AdditionalSlots.ids(AdditionalSlots.Kind.FLUID), FluidSlots::bucketStackOf);
    }

    private FluidSlots() {}

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        FLUIDS.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener(FluidSlots::creativeContents);
    }

    private static BaseFlowingFluid.Properties properties(int slot) {
        return new BaseFlowingFluid.Properties(() -> type(slot), () -> POOL.get(slot), () -> flowing(slot))
                .block(() -> LIQUIDS.get(slot).get()).bucket(() -> bucket(slot));
    }

    private static void creativeContents(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().equals(GdynCreativeTabs.SCRIPT_CONTENT.getKey())) return;
        for (int i = 0; i < POOL.size(); i++) {
            if (settings(i).id() != null) event.accept(bucket(i));
        }
    }

    public static String name(int slot) { return POOL.prefix + slot; }
    public static FluidType type(int slot) { return FLUID_TYPES.get(slot).get(); }
    public static Fluid flowing(int slot) { return FLOWING.get(slot).get(); }
    public static Item bucket(int slot) { return BUCKETS.get(slot).get(); }

    public static Settings settings(int slot) {
        Settings[] snapshot = settings;
        return slot < snapshot.length ? snapshot[slot] : DEFAULT;
    }

    public static void refresh() {
        Settings[] next = new Settings[POOL.size()];
        for (int slot = 0; slot < next.length; slot++) {
            var row = AdditionalSlots.data(AdditionalSlots.Kind.FLUID, slot);
            next[slot] = !row.contains("id") ? DEFAULT : new Settings(row.getString("id"), ScriptFluid.withAlpha(row.getInt("color")),
                    row.getInt("fog"), ResourceLocation.parse(row.getString("still")), ResourceLocation.parse(row.getString("flowing")),
                    row.getInt("light"), row.getInt("viscosity"), row.getInt("density"),
                    row.getInt("tickRate"), row.getInt("distance"), row.getBoolean("infinite"), row.getBoolean("flammable"), row.getInt("temperature"));
        }
        settings = next;
    }

    public static void bindServer(MinecraftServer server, ScriptFluid[] scripts, Runnable publish) {
        Settings[] previous = settings;
        publish.run();
        FluidUpdates.bind(server, scripts, previous, settings);
    }

    @Nullable public static Fluid sourceOf(String id) {
        int slot = AdditionalSlots.index(AdditionalSlots.Kind.FLUID, id);
        return slot < 0 ? null : POOL.get(slot);
    }

    @Nullable public static Fluid flowingOf(String id) {
        int slot = AdditionalSlots.index(AdditionalSlots.Kind.FLUID, id);
        return slot < 0 ? null : flowing(slot);
    }

    @Nullable public static Item bucketOf(String id) {
        int slot = AdditionalSlots.index(AdditionalSlots.Kind.FLUID, id);
        return slot < 0 ? null : bucket(slot);
    }

    @Nullable public static LiquidBlock blockOf(String id) {
        int slot = AdditionalSlots.index(AdditionalSlots.Kind.FLUID, id);
        return slot < 0 ? null : LIQUIDS.get(slot).get();
    }

    @Nullable public static String idOf(Fluid fluid) {
        if (fluid instanceof SlotFlowingFluid.Source source) return settings(source.slot).id();
        if (fluid instanceof SlotFlowingFluid.Flowing flowing) return settings(flowing.slot).id();
        return null;
    }

    public static String fluidKey(String id) { return "fluid." + id.replace(':', '.').replace('/', '.'); }
    public static String bucketKey(String id) { return "item." + id.replace(':', '.').replace('/', '.') + "_bucket"; }

    private static ItemStack bucketStackOf(String id) {
        Item item = bucketOf(id);
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }
}
