package creation.industry;

import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.Map;

/**
 * 高温电热熔炼炉交互脚本（通电通过 {@link Heat} 升至 1000°C+，解锁粗钴/粗钛/粗铝高温电热冶炼）。
 */
public final class ElectricFurnaceScript extends BlockScript {
    private static final Map<String, String> HIGH_TEMP_SMELT = Map.of(
            "lordera_creation:raw_cobalt", "lordera_creation:cobalt_ingot",
            "lordera_creation:raw_titanium", "lordera_creation:titanium_ingot",
            "lordera_creation:raw_aluminum", "lordera_creation:aluminum_ingot",
            "lordera_creation:raw_lithium", "lordera_creation:lithium_ingot",
            "lordera_creation:raw_lead", "lordera_creation:lead_ingot",
            "minecraft:raw_iron", "lordera_creation:steel_ingot"
    );

    @Override public String id() { return ElectricRuntime.FURNACE_ID.toString(); }

    @Before("place")
    public void onPlaced(BlockState state, Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) ElectricRuntime.track(sl, pos);
    }

    @Before("use")
    public InteractionResult onSmelt(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        ElectricRuntime.track(sl, pos);

        ItemStack held = sp.getMainHandItem();
        if (held.isEmpty()) return InteractionResult.PASS;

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

        Item outItem = BuiltInRegistries.ITEM.get(ResourceLocation.parse(outKey));
        if (outItem == Items.AIR) return InteractionResult.PASS;

        if (!sp.isCreative()) held.shrink(1);
        ItemStack result = new ItemStack(outItem, 1);
        if (!sp.getInventory().add(result)) sp.drop(result, false);
        sl.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 1.55F);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5, 8, 0.25, 0.2, 0.25, 0.04);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.elec.furnace_done",
                result.getHoverName()), true);
        return InteractionResult.SUCCESS;
    }
}
