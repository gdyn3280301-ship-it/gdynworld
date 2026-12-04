package custom;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Needs;
import com.gaodynasty.gdynworld.api.script.Offers;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Spot;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 工坊负责配料和出餐，寻找供给方及派单由现有 Market 完成。 */
public class SlimeCakeWorkshop extends BuildingScript {
    private static final ResourceLocation WORKSHOP_ID =
            ResourceLocation.fromNamespaceAndPath("gdynworld_crystal_test", "slime_workshop");
    private static final ResourceLocation CAKE_ID =
            ResourceLocation.fromNamespaceAndPath("gdynworld_crystal_test", "slime_cake");
    private static final List<Spot> WORKSTATION = List.of(Spot.stand(3.5, 1, 3.5, 0));
    private static final int TARGET_CAKES = 8;
    private static final int INGREDIENT_BATCHES = 4;
    private static final int WORK_COLOR = 0xFF85C856;
    private static final int WAIT_COLOR = 0xFFE5AE62;
    private static final String WAITING = "bar.SlimeCakeWorkshop.waiting";
    private static final String BAKING = "bar.SlimeCakeWorkshop.baking";
    private static final List<Ingredient> RECIPE = List.of(
            new Ingredient(Items.SLIME_BALL, 2, "bar.SlimeCakeWorkshop.slime",
                    0xFF319B4E, 0xFF8ADD63),
            new Ingredient(Items.WHEAT, 1, "bar.SlimeCakeWorkshop.wheat",
                    0xFFB16B29, 0xFFEEC272),
            new Ingredient(Items.SUGAR, 1, "bar.SlimeCakeWorkshop.sugar",
                    0xFF548FC4, 0xFFB5EEFF));

    private record Ingredient(Item item, int count, String stockLabel, int colorFrom, int colorTo) {}

    // 由烘焙循环更新，建筑面板只读取状态。
    private String bakeStatus = WAITING;
    private long stockWindow = Long.MIN_VALUE;
    private List<Bar> stockBars = List.of();

    @Override
    public List<Spot> residentSpots(BuildingInstance building) {
        return WORKSHOP_ID.equals(building.typeId()) ? WORKSTATION : List.of();
    }

    @Override
    public List<Bar> bars(BuildingInstance building) {
        refreshStockBars(building);
        if (building.residents().isEmpty() || bakeStatus == null) {
            return stockBars;
        }
        String status = !building.functional() || building.demolishing() ? "bar.SlimeCakeWorkshop.closed" : bakeStatus;
        boolean baking = BAKING.equals(status);
        List<Bar> bars = new ArrayList<>(stockBars.size() + 1);
        bars.add(Bar.of(status, baking ? 1.0F : 0.0F, baking ? WORK_COLOR : WAIT_COLOR));
        bars.addAll(stockBars);
        return bars;
    }

    private void refreshStockBars(BuildingInstance building) {
        var level = building.level();
        if (level == null) {
            return;
        }
        long window = level.getGameTime() / 20;
        if (window == stockWindow) {
            return;
        }
        Map<Item, Integer> counts = new HashMap<>();
        IItemHandler storage = building.storage();
        for (int slot = 0; slot < storage.getSlots(); slot++) {
            ItemStack stack = storage.getStackInSlot(slot);
            if (!stack.isEmpty()) {
                counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }

        List<Bar> refreshed = new ArrayList<>(4);
        for (Ingredient ingredient : RECIPE) {
            int have = counts.getOrDefault(ingredient.item(), 0);
            float filled = Math.min(1.0F, have / (float) (ingredient.count() * INGREDIENT_BATCHES));
            refreshed.add(Bar.gradient(ingredient.stockLabel(), filled, ingredient.colorFrom(), ingredient.colorTo())
                    .withText(Integer.toString(have)));
        }
        Item cake = BuiltInRegistries.ITEM.get(CAKE_ID);
        int cakes = counts.getOrDefault(cake, 0);
        refreshed.add(Bar.gradient("bar.SlimeCakeWorkshop.cakes", Math.min(1.0F, cakes / (float) TARGET_CAKES),
                        0xFF7B4BC7, 0xFFF19CE2)
                .withText(cakes + "/" + TARGET_CAKES));
        stockBars = refreshed;
        stockWindow = window;
    }

    @Override
    public boolean shareStorage(BuildingInstance building) {
        // 原料留给烘焙，蛋糕通过上门服务发放。
        return false;
    }

    @Override
    public void needs(BuildingInstance building, Needs out) {
        Item cake = BuiltInRegistries.ITEM.get(CAKE_ID);
        if (cake == Items.AIR) {
            return;
        }
        IItemHandler storage = building.storage();
        int batches = Math.min(INGREDIENT_BATCHES, TARGET_CAKES - count(storage, cake));
        if (batches <= 0 || !fits(storage, new ItemStack(cake))) {
            return;
        }
        for (Ingredient ingredient : RECIPE) {
            int missing = ingredient.count() * batches - count(storage, ingredient.item());
            out.need(Res.item(ingredient.item()), missing).urgency(Urgency.NORMAL).via(Channel.HAUL);
        }
    }

    @Override
    public void provides(BuildingInstance building, Offers out) {
        Item cake = BuiltInRegistries.ITEM.get(CAKE_ID);
        ItemStack stack = new ItemStack(cake);
        var food = stack.get(DataComponents.FOOD);
        if (food != null) {
            long available = count(building.storage(), cake) * (long) food.nutrition();
            out.offer(Res.HUNGER, available).via(Channel.VISIT)
                    .serve((npc, amount) -> giveCake(building, npc, cake, amount));
        }
    }

    @Effect(interval = 80)
    public void bake(BuildingInstance building) {
        if (building.residents().isEmpty()) {
            bakeStatus = WAITING;
            return;
        }
        Item cake = BuiltInRegistries.ITEM.get(CAKE_ID);
        if (!building.functional() || building.demolishing() || cake == Items.AIR) {
            return;
        }
        IItemHandler storage = building.storage();
        ItemStack output = new ItemStack(cake);
        if (storage.getSlots() == 0) {
            bakeStatus = "bar.SlimeCakeWorkshop.noStorage";
            return;
        }
        if (count(storage, cake) >= TARGET_CAKES) {
            bakeStatus = "bar.SlimeCakeWorkshop.enoughCake";
            return;
        }
        if (!fits(storage, output)) {
            bakeStatus = "bar.SlimeCakeWorkshop.noSpace";
            return;
        }
        for (Ingredient ingredient : RECIPE) {
            if (count(storage, ingredient.item()) < ingredient.count()) {
                bakeStatus = null; // 原料不足直接看库存条。
                return;
            }
        }

        List<ItemStack> taken = new ArrayList<>();
        for (Ingredient ingredient : RECIPE) {
            if (!take(storage, ingredient.item(), ingredient.count(), taken)) {
                taken.forEach(stack -> returnToStorage(building, storage, stack));
                bakeStatus = null;
                return;
            }
        }
        if (!ItemHandlerHelper.insertItemStacked(storage, output, false).isEmpty()) {
            taken.forEach(stack -> returnToStorage(building, storage, stack));
            bakeStatus = "bar.SlimeCakeWorkshop.noSpace";
            return;
        }
        bakeStatus = BAKING;
    }

    private static long giveCake(BuildingInstance building, GdynNpc npc, Item cake, long requested) {
        if (requested <= 0 || npc.hunger() >= GdynNpc.MAX_HUNGER
                || !building.functional() || building.demolishing()) {
            return 0;
        }
        IItemHandler storage = building.storage();
        for (int slot = 0; slot < storage.getSlots(); slot++) {
            if (!storage.getStackInSlot(slot).is(cake)) {
                continue;
            }
            ItemStack sample = storage.extractItem(slot, 1, true);
            var food = sample.get(DataComponents.FOOD);
            if (food == null || !fits(npc.backpack(), sample)) {
                continue;
            }
            ItemStack portion = storage.extractItem(slot, 1, false);
            if (portion.isEmpty()) {
                continue;
            }
            ItemStack remainder = npc.storeLoot(portion);
            if (remainder.isEmpty()) {
                // 交付一份实际的食物，NPC 通过原有自动进食技能获得营养和跳跃提升。
                return Math.min(requested, food.nutrition());
            }
            returnToStorage(building, storage, remainder);
        }
        return 0;
    }

    private static int count(IItemHandler inventory, Item item) {
        int count = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            if (inventory.getStackInSlot(slot).is(item)) {
                count += inventory.extractItem(slot, inventory.getSlotLimit(slot), true).getCount();
            }
        }
        return count;
    }

    private static boolean take(IItemHandler inventory, Item item, int count, List<ItemStack> taken) {
        for (int slot = 0; slot < inventory.getSlots() && count > 0; slot++) {
            if (inventory.getStackInSlot(slot).is(item)) {
                ItemStack stack = inventory.extractItem(slot, count, false);
                if (!stack.isEmpty()) {
                    taken.add(stack);
                    count -= stack.getCount();
                }
            }
        }
        return count == 0;
    }

    private static boolean fits(IItemHandler inventory, ItemStack item) {
        return ItemHandlerHelper.insertItemStacked(inventory, item, true).isEmpty();
    }

    private static void returnToStorage(BuildingInstance building, IItemHandler storage, ItemStack stack) {
        ItemStack rest = ItemHandlerHelper.insertItemStacked(storage, stack, false);
        if (!rest.isEmpty()) {
            Vec3 center = Vec3.atCenterOf(building.bounds().getCenter());
            net.minecraft.world.Containers.dropItemStack(building.level(), center.x, center.y, center.z, rest);
        }
    }
}
