package com.gaodynasty.lordera.creation.block;

import com.gaodynasty.gdynworld.api.script.BlockPorts;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.function.Supplier;

/**
 * 第三阶段（时代 III）：电气化与真直流电网核心真方块（零动态槽，接入 {@code core.electric.ElectricGrid} 与 {@code creation.energy}）。
 */
public final class ElectricMachines {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreationExpansion.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreationExpansion.MOD_ID);

    /** 蓄电池输出档（0=0V, 1=12V, 2=24V, 3=48V）或变压器变比档（0=1:4, 1=1:10, 2=4:1, 3=10:1）。 */
    public static final IntegerProperty MODE = IntegerProperty.create("mode", 0, 3);
    public static final BooleanProperty BLOWN = BooleanProperty.create("blown");

    public static final DeferredBlock<Block> DYNAMO = register("dynamo", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.COPPER).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15)));

    public static final DeferredBlock<Block> ELECTRIC_MOTOR = register("electric_motor", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15)));

    public static final DeferredBlock<Block> INSULATED_CABLE = register("insulated_cable", () ->
            new Block(BlockBehaviour.Properties.of()
                    .strength(1.5F, 3.0F).sound(SoundType.COPPER).noOcclusion()) {
                private final VoxelShape shape = Block.box(4, 4, 4, 12, 12, 12);
                @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return shape; }
            });

    public static final DeferredBlock<Block> BATTERY_BOX = register("battery_box", () ->
            new ModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15), 2));

    public static final DeferredBlock<Block> KNIFE_SWITCH = register("knife_switch", () ->
            new SwitchBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.STONE).noOcclusion()));

    public static final DeferredBlock<Block> FUSE_BOX = register("fuse_box", () ->
            new FuseBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.GLASS).noOcclusion()));

    public static final DeferredBlock<Block> TRANSFORMER = register("transformer", () ->
            new ModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 7.0F).requiresCorrectToolForDrops().sound(SoundType.COPPER).noOcclusion(),
                    Block.box(1, 0, 1, 15, 16, 15), 0));

    public static final DeferredBlock<Block> INDUSTRIAL_LAMP = register("industrial_lamp", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.GLASS).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 15 : 0),
                    Block.box(2, 0, 2, 14, 14, 14)));

    public static final DeferredBlock<Block> ELECTRIC_FURNACE = register("electric_furnace", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 8.0F).requiresCorrectToolForDrops().sound(SoundType.NETHERITE_BLOCK).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 14 : 0),
                    Block.box(0, 0, 0, 16, 16, 16)));

    /** 创造模式无限电源（12V / 48V / 220V / 1000V 稳定无限直流电源，右键切档）。 */
    public static final DeferredBlock<Block> CREATIVE_POWER_SOURCE = register("creative_power_source", () ->
            new ModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(-1.0F, 3600000.0F).sound(SoundType.AMETHYST).noOcclusion()
                    .lightLevel(s -> 12),
                    Block.box(1, 0, 1, 15, 15, 15), 1));

    /** Create 风格电力万用表（3 档：0=电流表 A / 1=电压表 V / 2=欧姆表 Ω）。 */
    public static final DeferredBlock<Block> ELECTRIC_METER = register("electric_meter", () ->
            new LitModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 5 : 0),
                    Block.box(1, 0, 1, 15, 15, 15), 0));

    /** 可调电阻箱（4 档精密阻值：5Ω / 20Ω / 100Ω / 500Ω，限流分压保护导线）。 */
    public static final DeferredBlock<Block> RESISTOR_BOX = register("resistor_box", () ->
            new ModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 5.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15), 1));

    /** 电热丝组件（8Ω，通电发热并分 4 级由铁灰→暗红→炽红→亮橙发光，烤热周围方块与生物）。 */
    public static final DeferredBlock<Block> HEATING_COIL = register("heating_coil", () ->
            new ModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 5.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion()
                    .lightLevel(s -> s.getValue(MODE) * 4),
                    Block.box(1, 0, 1, 15, 15, 15), 0));

    /** 电力电鸣器（24Ω，通电持续发出蜂鸣警报，音调随电压高低变化）。 */
    public static final DeferredBlock<Block> ELECTRIC_BUZZER = register("electric_buzzer", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 4.0F).sound(SoundType.METAL).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 6 : 0),
                    Block.box(2, 0, 2, 14, 15, 14)));

    /** 电力电容箱（4 档电容量：0.5F / 1.0F / 2.0F / 5.0F，储能滤波，与电感组成 LC 震荡回路）。 */
    public static final DeferredBlock<Block> CAPACITOR_BOX = register("capacitor_box", () ->
            new ModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 5.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15), 1));

    /** 电力电感线圈（4 档电感量：0.5H / 1.0H / 2.0H / 5.0H，阻碍电流突变，与电容组成 LC 震荡回路）。 */
    public static final DeferredBlock<Block> INDUCTOR_COIL = register("inductor_coil", () ->
            new ModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 5.0F).requiresCorrectToolForDrops().sound(SoundType.COPPER).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15), 1));

    /** 电力电磁炉（10Ω，无明火高速烹熟食物与烧炼矿石）。 */
    public static final DeferredBlock<Block> INDUCTION_COOKER = register("induction_cooker", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 5.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 8 : 0),
                    Block.box(1, 0, 1, 15, 14, 15)));

    /** 电力冷藏机 / 热泵（12Ω，将前方/上方热量转移至背面散热口，严格守恒热力学而非凭空造冷）。 */
    public static final DeferredBlock<Block> COLD_STORAGE = register("cold_storage", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 4 : 0),
                    Block.box(0, 0, 0, 16, 16, 16)));

    /** 电力闪光器（16Ω，通电周期高频闪烁，接入 LC 回路可直观可视化电压震荡波峰）。 */
    public static final DeferredBlock<Block> ELECTRIC_STROBE = register("electric_strobe", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.GLASS).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 15 : 0),
                    Block.box(2, 0, 2, 14, 14, 14)));

    /** 电力继电器（3 端子：红+/蓝- 主通路 + 绿G 控制极；Mode 0=常开NO, 1=常闭NC，搭逻辑门与遥控高压闸）。 */
    public static final DeferredBlock<Block> ELECTRIC_RELAY = register("electric_relay", () ->
            new LitModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 4.5F).sound(SoundType.METAL).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 6 : 0),
                    Block.box(1, 0, 1, 15, 14, 15), 0));

    /** 电力二极管（单向导电，阳极红+进阴极蓝-出，防倒灌与全波整流）。 */
    public static final DeferredBlock<Block> ELECTRIC_DIODE = register("electric_diode", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.GLASS).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 5 : 0),
                    Block.box(2, 0, 2, 14, 13, 14)));

    /** 电力滑动变阻器（8 档平滑限流分压：1/3/8/15/30/60/150/400 Ω）。 */
    public static final DeferredBlock<Block> ELECTRIC_POTENTIOMETER = register("electric_potentiometer", () ->
            new LitModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 4.5F).sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 0, 1, 15, 14, 15), 1));

    /** 电力空气开关 / 断路器（4 档过流跳闸：6A / 12A / 25A / 50A，跳闸后右键复位复用）。 */
    public static final DeferredBlock<Block> CIRCUIT_BREAKER = register("circuit_breaker", () ->
            new LitModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 5.0F).sound(SoundType.METAL).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 4 : 0),
                    Block.box(2, 0, 2, 14, 14, 14), 1));

    /** 电力热敏电阻（NTC：温度越高阻值越低，2Ω~2000Ω，搭自动温控与火灾警报）。 */
    public static final DeferredBlock<Block> THERMISTOR_SENSOR = register("thermistor_sensor", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.COPPER).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 5 : 0),
                    Block.box(2, 0, 2, 14, 13, 14)));

    /** 电力光敏电阻（Mode 0=光照导通 / Mode 1=暗夜导通，自动路灯传感器）。 */
    public static final DeferredBlock<Block> PHOTOCELL_SENSOR = register("photocell_sensor", () ->
            new LitModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.GLASS).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 5 : 0),
                    Block.box(2, 0, 2, 14, 12, 14), 1));

    /** 电力温差发电器（塞贝克效应：按前后两面真实温差 ΔT 无声发电，最高 96V）。 */
    public static final DeferredBlock<Block> TEG_GENERATOR = register("teg_generator", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.COPPER).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 6 : 0),
                    Block.box(0, 0, 0, 16, 15, 16)));

    /** 电力太阳能板（按太阳高度角与天气输出 0~36V，配合二极管+蓄电池储能）。 */
    public static final DeferredBlock<Block> SOLAR_PANEL = register("solar_panel", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 4.5F).sound(SoundType.GLASS).noOcclusion(),
                    Block.box(0, 0, 0, 16, 8, 16)));

    /** 电力电磁铁（按真实电流大小与方向驱动 Magnets 磁场，反接翻 N/S 极）。 */
    public static final DeferredBlock<Block> ELECTROMAGNET_BLOCK = register("electromagnet_block", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 7 : 0),
                    Block.box(1, 0, 1, 15, 15, 15)));

    /** 电力红石转换器（将 0~60V 电压按比例输出为 0~15 级原版红石信号）。 */
    public static final DeferredBlock<Block> REDSTONE_BRIDGE = register("redstone_bridge", () ->
            new RedstoneBridgeBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.STONE).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.POWER) > 0 ? 6 : 0)));

    public static final DeferredItem<BlockItem> DYNAMO_ITEM = item("dynamo", DYNAMO);
    public static final DeferredItem<BlockItem> ELECTRIC_MOTOR_ITEM = item("electric_motor", ELECTRIC_MOTOR);
    public static final DeferredItem<BlockItem> INSULATED_CABLE_ITEM = item("insulated_cable", INSULATED_CABLE);
    public static final DeferredItem<BlockItem> BATTERY_BOX_ITEM = item("battery_box", BATTERY_BOX);
    public static final DeferredItem<BlockItem> KNIFE_SWITCH_ITEM = item("knife_switch", KNIFE_SWITCH);
    public static final DeferredItem<BlockItem> FUSE_BOX_ITEM = item("fuse_box", FUSE_BOX);
    public static final DeferredItem<BlockItem> TRANSFORMER_ITEM = item("transformer", TRANSFORMER);
    public static final DeferredItem<BlockItem> INDUSTRIAL_LAMP_ITEM = item("industrial_lamp", INDUSTRIAL_LAMP);
    public static final DeferredItem<BlockItem> ELECTRIC_FURNACE_ITEM = item("electric_furnace", ELECTRIC_FURNACE);
    public static final DeferredItem<BlockItem> CREATIVE_POWER_SOURCE_ITEM = item("creative_power_source", CREATIVE_POWER_SOURCE);
    public static final DeferredItem<BlockItem> ELECTRIC_METER_ITEM = item("electric_meter", ELECTRIC_METER);
    public static final DeferredItem<BlockItem> RESISTOR_BOX_ITEM = item("resistor_box", RESISTOR_BOX);
    public static final DeferredItem<BlockItem> HEATING_COIL_ITEM = item("heating_coil", HEATING_COIL);
    public static final DeferredItem<BlockItem> ELECTRIC_BUZZER_ITEM = item("electric_buzzer", ELECTRIC_BUZZER);
    public static final DeferredItem<BlockItem> CAPACITOR_BOX_ITEM = item("capacitor_box", CAPACITOR_BOX);
    public static final DeferredItem<BlockItem> INDUCTOR_COIL_ITEM = item("inductor_coil", INDUCTOR_COIL);
    public static final DeferredItem<BlockItem> INDUCTION_COOKER_ITEM = item("induction_cooker", INDUCTION_COOKER);
    public static final DeferredItem<BlockItem> COLD_STORAGE_ITEM = item("cold_storage", COLD_STORAGE);
    public static final DeferredItem<BlockItem> ELECTRIC_STROBE_ITEM = item("electric_strobe", ELECTRIC_STROBE);
    public static final DeferredItem<BlockItem> ELECTRIC_RELAY_ITEM = item("electric_relay", ELECTRIC_RELAY);
    public static final DeferredItem<BlockItem> ELECTRIC_DIODE_ITEM = item("electric_diode", ELECTRIC_DIODE);
    public static final DeferredItem<BlockItem> ELECTRIC_POTENTIOMETER_ITEM = item("electric_potentiometer", ELECTRIC_POTENTIOMETER);
    public static final DeferredItem<BlockItem> CIRCUIT_BREAKER_ITEM = item("circuit_breaker", CIRCUIT_BREAKER);
    public static final DeferredItem<BlockItem> THERMISTOR_SENSOR_ITEM = item("thermistor_sensor", THERMISTOR_SENSOR);
    public static final DeferredItem<BlockItem> PHOTOCELL_SENSOR_ITEM = item("photocell_sensor", PHOTOCELL_SENSOR);
    public static final DeferredItem<BlockItem> TEG_GENERATOR_ITEM = item("teg_generator", TEG_GENERATOR);
    public static final DeferredItem<BlockItem> SOLAR_PANEL_ITEM = item("solar_panel", SOLAR_PANEL);
    public static final DeferredItem<BlockItem> ELECTROMAGNET_BLOCK_ITEM = item("electromagnet_block", ELECTROMAGNET_BLOCK);
    public static final DeferredItem<BlockItem> REDSTONE_BRIDGE_ITEM = item("redstone_bridge", REDSTONE_BRIDGE);
    /** 电力绝缘套：右键任意电器端点，给该端点与相连导线套上防触电绝缘套。 */
    public static final DeferredItem<Item> INSULATION_SLEEVE = ITEMS.register("insulation_sleeve",
            () -> new Item(new Item.Properties().stacksTo(64)) {
                @Override
                public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tips, TooltipFlag flag) {
                    tips.add(Component.translatable("tooltip.lordera_creation.insulation_sleeve").withStyle(ChatFormatting.GRAY));
                }
            });
    /** 手持铜导线卷轴（低阻 0.04Ω/m，载流上限 35A）。 */
    public static final DeferredItem<Item> COPPER_WIRE_SPOOL = ITEMS.register("copper_wire_spool",
            () -> new Item(new Item.Properties().stacksTo(16)) {
                @Override
                public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tips, TooltipFlag flag) {
                    tips.add(Component.translatable("tooltip.lordera_creation.copper_wire_spool").withStyle(ChatFormatting.GRAY));
                }
            });
    /** 手持铁导线卷轴（高阻 0.18Ω/m，载流上限 12A，便宜易熔断）。 */
    public static final DeferredItem<Item> IRON_WIRE_SPOOL = ITEMS.register("iron_wire_spool",
            () -> new Item(new Item.Properties().stacksTo(16)) {
                @Override
                public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tips, TooltipFlag flag) {
                    tips.add(Component.translatable("tooltip.lordera_creation.iron_wire_spool").withStyle(ChatFormatting.GRAY));
                }
            });
    /** 手持金导线卷轴（低阻 0.05Ω/m，载流上限 60A，耐高温大电流）。 */
    public static final DeferredItem<Item> GOLD_WIRE_SPOOL = ITEMS.register("gold_wire_spool",
            () -> new Item(new Item.Properties().stacksTo(16)) {
                @Override
                public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tips, TooltipFlag flag) {
                    tips.add(Component.translatable("tooltip.lordera_creation.gold_wire_spool").withStyle(ChatFormatting.GRAY));
                }
            });

    private static DeferredBlock<Block> register(String name, Supplier<Block> factory) {
        return BLOCKS.register(name, factory);
    }

    private static DeferredItem<BlockItem> item(String name, DeferredBlock<Block> block) {
        String tipKey = "tooltip.lordera_creation." + name;
        return ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()) {
            @Override
            public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tips, TooltipFlag flag) {
                tips.add(Component.translatable(tipKey).withStyle(ChatFormatting.GRAY));
            }
        });
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(ElectricMachines::ports);
    }

    private static void ports(net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            var red=new BlockPorts.Port("+",new Vec3(4.5/16,1,.5),new AABB(3./16,14./16,6./16,6./16,16.3/16,10./16));
            var blue=new BlockPorts.Port("-",new Vec3(11.5/16,1,.5),new AABB(10./16,14./16,6./16,13./16,16.3/16,10./16));
            for (var machine:java.util.List.of(DYNAMO,ELECTRIC_MOTOR,BATTERY_BOX,
                    CREATIVE_POWER_SOURCE,ELECTRIC_FURNACE,ELECTRIC_METER,FUSE_BOX,INDUSTRIAL_LAMP,
                    RESISTOR_BOX,HEATING_COIL,ELECTRIC_BUZZER,CAPACITOR_BOX,INDUCTOR_COIL,
                    INDUCTION_COOKER,COLD_STORAGE,ELECTRIC_STROBE,ELECTRIC_DIODE,ELECTRIC_POTENTIOMETER,
                    CIRCUIT_BREAKER,THERMISTOR_SENSOR,PHOTOCELL_SENSOR,TEG_GENERATOR,SOLAR_PANEL,
                    ELECTROMAGNET_BLOCK,REDSTONE_BRIDGE))
                BlockPorts.register(machine.get(),red,blue);
            // 电力继电器：3 独立端子（主通路红+/蓝- + 绿色控制极 g）
            BlockPorts.register(ELECTRIC_RELAY.get(),
                    new BlockPorts.Port("+", new Vec3(4.5/16, 1, 5.0/16),  new AABB(3./16, 14./16, 3.5/16, 6./16, 16.3/16, 6.5/16)),
                    new BlockPorts.Port("-", new Vec3(11.5/16, 1, 5.0/16), new AABB(10./16, 14./16, 3.5/16, 13./16, 16.3/16, 6.5/16)),
                    new BlockPorts.Port("g", new Vec3(8.0/16, 1, 11.5/16), new AABB(6.5/16, 14./16, 10./16, 9.5/16, 16.3/16, 13./16)));
            // 电力变压器：4 独立端子（一次绕组红+/蓝- 在前排，二次绕组橙s+/青s- 在后排）
            BlockPorts.register(TRANSFORMER.get(),
                    new BlockPorts.Port("+",  new Vec3(4.5/16, 1, 4.5/16),  new AABB(3./16, 14./16, 3./16,  6./16, 16.3/16, 6./16)),
                    new BlockPorts.Port("-",  new Vec3(11.5/16, 1, 4.5/16), new AABB(10./16, 14./16, 3./16, 13./16, 16.3/16, 6./16)),
                    new BlockPorts.Port("s+", new Vec3(4.5/16, 1, 11.5/16), new AABB(3./16, 14./16, 10./16, 6./16, 16.3/16, 13./16)),
                    new BlockPorts.Port("s-", new Vec3(11.5/16, 1, 11.5/16),new AABB(10./16, 14./16, 10./16, 13./16, 16.3/16, 13./16)));
            BlockPorts.register(KNIFE_SWITCH.get(),
                    new BlockPorts.Port("+",new Vec3(.72,.4,.5),new AABB(.64,.32,.42,.80,.48,.58)),
                    new BlockPorts.Port("-",new Vec3(.28,.4,.5),new AABB(.20,.32,.42,.36,.48,.58)));
        });
    }

    public static class ModeHorizontalBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        private final VoxelShape shape;

        public ModeHorizontalBlock(Properties props, VoxelShape shape, int defaultMode) {
            super(props);
            this.shape = shape;
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(MODE, defaultMode));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, MODE); }
        @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        }
        @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return shape; }
    }

    public static class LitModeHorizontalBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        public static final BooleanProperty LIT = BlockStateProperties.LIT;
        private final VoxelShape shape;

        public LitModeHorizontalBlock(Properties props, VoxelShape shape, int defaultMode) {
            super(props);
            this.shape = shape;
            registerDefaultState(stateDefinition.any()
                    .setValue(FACING, Direction.NORTH)
                    .setValue(LIT, false)
                    .setValue(MODE, defaultMode));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, LIT, MODE); }
        @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        }
        @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return shape; }
    }

    public static class SwitchBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
        private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 10, 14);

        public SwitchBlock(Properties props) {
            super(props);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, true));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, POWERED); }
        @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite()).setValue(POWERED, true);
        }
        @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return SHAPE; }
    }

    public static class FuseBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 12, 14);

        public FuseBlock(Properties props) {
            super(props);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(BLOWN, false));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, BLOWN); }
        @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite()).setValue(BLOWN, false);
        }
        @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return SHAPE; }
    }

    public static class RedstoneBridgeBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        public static final IntegerProperty POWER = BlockStateProperties.POWER;
        private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 13, 15);

        public RedstoneBridgeBlock(Properties props) {
            super(props);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWER, 0));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, POWER); }
        @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        }
        @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return SHAPE; }
        @Override protected boolean isSignalSource(BlockState s) { return true; }
        @Override protected int getSignal(BlockState s, BlockGetter l, BlockPos p, Direction dir) { return s.getValue(POWER); }
    }

    private ElectricMachines() {}
}
