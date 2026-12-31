package industry.core;

import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

/**
 * 时代 0 食物腐败与保鲜规则（低开销时间戳结算，每 10 秒检查一次玩家背包，高温/下界加速腐败，罐头与干粮免疫）。
 */
@Script(defaultOn = false)
public final class FoodSpoilageRule extends RuleScript {
    static final Param<Double> BASE_MINUTES = Param.decimal("base_minutes", 45.0)
            .range(5.0, 240.0).step(5.0)
            .label("param.lordera_industry.spoilage.base_minutes");

    private static final String TAG_EXPIRE = "lordera_industry_expire_tick";

    @Update(interval = 200)
    public void tickSpoilage(MinecraftServer server) {
        long baseTicks = (long) (BASE_MINUTES.get(this) * 60.0 * 20.0);

        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (sp.isCreative() || sp.isSpectator() || !sp.isAlive()) continue;
            ServerLevel lv = sp.serverLevel();
            long now = lv.getGameTime();
            // 结合核心 Heat 与维度判断高温加速腐败倍率（下界/高炉旁高达 3x）
            double heatMult = 1.0;
            if (lv.dimension() == Level.NETHER) {
                heatMult = 3.0;
            } else {
                double localC = Heat.get(lv, sp.blockPosition());
                if (localC > 45.0) heatMult = Math.min(3.5, 1.0 + (localC - 45.0) / 40.0);
            }
            long extraDecay = (long) (200.0 * (heatMult - 1.0));

            var inv = sp.getInventory();
            int spoiledStacks = 0;
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack stack = inv.getItem(i);
                if (stack.isEmpty() || !isPerishable(stack)) continue;

                CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
                CompoundTag tag = cd != null ? cd.copyTag() : new CompoundTag();
                if (!tag.contains(TAG_EXPIRE)) {
                    tag.putLong(TAG_EXPIRE, now + baseTicks);
                    stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                    continue;
                }
                long expire = tag.getLong(TAG_EXPIRE) - extraDecay;
                if (now >= expire) {
                    inv.setItem(i, new ItemStack(Items.ROTTEN_FLESH, Math.min(stack.getCount(), 64)));
                    spoiledStacks++;
                } else if (extraDecay > 0) {
                    tag.putLong(TAG_EXPIRE, expire);
                    stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                }
            }
            if (spoiledStacks > 0) {
                sp.displayClientMessage(Component.translatable("message.lordera_industry.food.spoiled", spoiledStacks), true);
            }
        }
    }

    private static boolean isPerishable(ItemStack stack) {
        if (stack.get(DataComponents.FOOD) == null) return false;
        Item item = stack.getItem();
        if (item == Items.ROTTEN_FLESH || item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE
                || item == Items.GOLDEN_CARROT || item == Items.DRIED_KELP || item == Items.HONEY_BOTTLE) {
            return false;
        }
        String path = BuiltInRegistries.ITEM.getKey(item).getPath();
        return !path.contains("canned_") && !path.contains("ration") && !path.contains("dried_");
    }
}
