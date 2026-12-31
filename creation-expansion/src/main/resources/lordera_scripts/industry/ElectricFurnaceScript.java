package creation.industry;

import core.kit.Held;
import core.kit.Inv;
import core.kit.Ids;
import core.kit.BlockFx;
import com.gaodynasty.gdynworld.api.physics.Heat;
import core.kit.BlockUsePart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.Map;

/**
 * 高温电热熔炼炉交互脚本（通电通过 {@link Heat} 升至 1000°C+，解锁粗钴/粗钛/粗铝高温电热冶炼）。
 */
public final class ElectricFurnaceScript extends MachineBlockScript {
    private static final Map<String, String> HIGH_TEMP_SMELT = Map.of(
            "lordera_creation:raw_cobalt", "lordera_creation:cobalt_ingot",
            "lordera_creation:raw_titanium", "lordera_creation:titanium_ingot",
            "lordera_creation:raw_aluminum", "lordera_creation:aluminum_ingot",
            "lordera_creation:raw_lithium", "lordera_creation:lithium_ingot",
            "lordera_creation:raw_lead", "lordera_creation:lead_ingot",
            "minecraft:raw_iron", "lordera_creation:steel_ingot",
            "minecraft:raw_copper", "minecraft:copper_ingot",
            "minecraft:raw_gold", "minecraft:gold_ingot"
    );

    @Override public String id() { return ElectricRuntime.FURNACE_ID.toString(); }

    private final BlockUsePart interactionHook = new BlockUsePart(this::operate);

    private InteractionResult operate(BlockState state, ServerLevel sl, BlockPos pos, ServerPlayer sp, BlockHitResult hit) {
        ElectricRuntime.track(sl, pos);

        ItemStack held = sp.getMainHandItem();
        if (held.isEmpty()) {
            double temp = Heat.get(sl, pos);
            sp.displayClientMessage(Component.literal(String.format("⚡ [电力熔炼炉] 当前炉温 %.0f°C（≥650°C 可熔炼原矿，≥950°C 熔炼钴/钛）", temp)), true);
            return InteractionResult.SUCCESS;
        }

        String inKey = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        String outKey = HIGH_TEMP_SMELT.get(inKey);
        if (outKey == null) return InteractionResult.PASS;

        double temp = Heat.get(sl, pos);
        double need = (inKey.contains("cobalt") || inKey.contains("titanium")) ? 950.0 : 650.0;
        if (temp < need) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.elec.furnace_need_power",
                    need, temp), true);
            return InteractionResult.SUCCESS;
        }

        Item outItem = Ids.item(outKey);
        if (outItem == Items.AIR) return InteractionResult.PASS;

        if (!Held.consume(sp, 1)) return InteractionResult.PASS;
        ItemStack result = new ItemStack(outItem, 1);
        Inv.give(sp, result);
        BlockFx.sound(sl, pos, SoundEvents.LAVA_EXTINGUISH, 0.5F, 1.55F);
        BlockFx.particle(sl, pos, ParticleTypes.ELECTRIC_SPARK, 0.9, 8, 0.25, 0.2, 0.25, 0.04);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.elec.furnace_done",
                result.getHoverName()), true);
        return InteractionResult.SUCCESS;
    }
}
