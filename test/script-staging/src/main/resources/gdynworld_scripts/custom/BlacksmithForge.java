package custom;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Interaction;
import com.gaodynasty.gdynworld.api.script.Ring;
import com.gaodynasty.gdynworld.api.script.Spot;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.ArrayList;
import java.util.List;

public class BlacksmithForge extends BuildingScript {
    private static final ResourceLocation BLACKSMITH = ResourceLocation.fromNamespaceAndPath("gdynworld", "builtin/blacksmith");
    private static final String HUNGER_TAG = "Hunger";
    private static final float HUNGER_COST = 1.0F;
    private static final int FORGE_COLOR = 0xFFFF8A45;
    private static final BlockPos ANVIL = new BlockPos(6, 1, 3);
    private static final List<Spot> WORKSTATION = List.of(Spot.stand(5.45, 1, 3.5, -90));

    private ServerLevel level;

    @Override
    public void onAttach(ServerLevel level, BuildingInstance building) {
        this.level = level;
    }

    @Override
    public boolean canResidentEnter(ServerLevel level, BuildingInstance building, GdynNpc npc) {
        return npc.hunger() > 0.0F;
    }

    @Override
    public List<Spot> residentSpots(BuildingInstance building) {
        return BLACKSMITH.equals(building.typeId()) ? WORKSTATION : List.of();
    }

    @Override
    public List<Bar> bars(BuildingInstance building) {
        return List.of(Bar.of("bar.gdynworld.blacksmith.workers", building.residents().size(),
                Housing.capacity(level, building), FORGE_COLOR));
    }

    @Override
    public Ring residentRing(BuildingInstance building, CompoundTag resident) {
        return Ring.of(hungerOf(resident) / GdynNpc.MAX_HUNGER, FORGE_COLOR);
    }

    @Effect(interval = 200, when = "isWorking")
    public void forgeSword(BuildingInstance building) {
        // 留在铺内的工匠以实体存档保存。扣完最后一点后从门口离开。
        var worker = building.residents().getFirst();
        float hunger = hungerOf(worker);
        if (hunger <= 0.0F) {
            Housing.evict(level, building, 0);
            return;
        }
        if (craftSword(building)) {
            float remaining = Math.max(0.0F, hunger - HUNGER_COST);
            worker.putFloat(HUNGER_TAG, remaining);
            if (remaining == 0.0F) {
                Housing.evict(level, building, 0);
            } else {
                BuildingManager.get(level).setDirty();
            }
            showForging(building);
        }
    }

    private static float hungerOf(CompoundTag worker) {
        return worker.contains(HUNGER_TAG, Tag.TAG_ANY_NUMERIC)
                ? worker.getFloat(HUNGER_TAG) : GdynNpc.MAX_HUNGER;
    }

    private void showForging(BuildingInstance building) {
        if (!BLACKSMITH.equals(building.typeId())) {
            return;
        }
        BlockPos anvil = building.origin().offset(ANVIL.rotate(building.rotation()));
        if (!level.isLoaded(anvil) || !level.getBlockState(anvil).is(Blocks.ANVIL)) {
            return;
        }
        Vec3 sparks = Vec3.atBottomCenterOf(anvil).add(0, 0.95, 0);
        level.sendParticles(ParticleTypes.CRIT, sparks.x, sparks.y, sparks.z, 7, 0.18, 0.1, 0.18, 0.14);
        level.playSound(null, anvil, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.45F, 1.2F);
    }

    private boolean craftSword(BuildingInstance building) {
        IItemHandler storage = building.storage();
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        if (!ItemHandlerHelper.insertItemStacked(storage, sword, true).isEmpty()) {
            return false;
        }
        if (available(storage, Items.IRON_INGOT, 2) < 2 || available(storage, Items.STICK, 1) < 1) {
            return false;
        }

        List<ItemStack> ingredients = new ArrayList<>();
        if (take(storage, Items.IRON_INGOT, 2, ingredients) && take(storage, Items.STICK, 1, ingredients)
                && ItemHandlerHelper.insertItemStacked(storage, sword, false).isEmpty()) {
            return true;
        }
        // 容器拒绝取放时，把已经扣过的料退回去。
        var origin = building.origin();
        for (ItemStack stack : ingredients) {
            ItemStack remainder = ItemHandlerHelper.insertItemStacked(storage, stack, false);
            if (!remainder.isEmpty()) {
                Containers.dropItemStack(level, origin.getX() + 0.5, origin.getY() + 1, origin.getZ() + 0.5, remainder);
            }
        }
        return false;
    }

    com.gaodynasty.gdynworld.api.script.Usable isWorking(BuildingInstance building) {
        return com.gaodynasty.gdynworld.api.script.Usable.when(
                building.functional() && !building.demolishing() && !building.residents().isEmpty(), "");
    }

    @Interaction(order = 10, when = "hasWeapons")
    public NpcTask collectWeapons(GdynNpc npc, BuildingInstance building) {
        return Tasks.visit(building, "smithy_collecting_weapons", (visitor, storage) -> {
            if (available(storage, Items.IRON_SWORD, 1) == 0) {
                visitor.fail("fail.gdynworld.blacksmith.no_weapons");
            } else if (Tasks.withdraw(visitor, storage, stack -> stack.is(Items.IRON_SWORD), Integer.MAX_VALUE) == 0) {
                visitor.fail("fail.gdynworld.backpack_full");
            }
        });
    }

    Usable hasWeapons(BuildingInstance building) {
        return Usable.when(available(building.storage(), Items.IRON_SWORD, 1) > 0, "fail.gdynworld.blacksmith.no_weapons");
    }

    @Interaction(order = 20, when = "canStoreMaterials")
    public NpcTask deliverMaterials(GdynNpc npc, BuildingInstance building) {
        if (!hasMaterials(npc.backpack())) {
            npc.fail("fail.gdynworld.blacksmith.no_materials");
            return null;
        }
        return Tasks.visit(building, "smithy_delivering_materials", BlacksmithForge::depositMaterials);
    }

    Usable canStoreMaterials(BuildingInstance building) {
        var storage = building.storage();
        if (storage.getSlots() == 0) {
            return Usable.disabled("fail.gdynworld.blacksmith.no_storage");
        }
        boolean fits = ItemHandlerHelper.insertItemStacked(storage, new ItemStack(Items.IRON_INGOT), true).isEmpty()
                || ItemHandlerHelper.insertItemStacked(storage, new ItemStack(Items.STICK), true).isEmpty();
        return Usable.when(fits, "fail.gdynworld.blacksmith.storage_full");
    }

    private static void depositMaterials(GdynNpc npc, IItemHandler storage) {
        var backpack = npc.backpack();
        if (!hasMaterials(backpack)) {
            npc.fail("fail.gdynworld.blacksmith.no_materials");
            return;
        }
        if (storage.getSlots() == 0) {
            npc.fail("fail.gdynworld.blacksmith.no_storage");
            return;
        }
        boolean remainderLeft = false;
        for (int slot = 0; slot < backpack.getSlots(); slot++) {
            ItemStack stack = backpack.getStackInSlot(slot);
            if (!isMaterial(stack)) {
                continue;
            }
            ItemStack taken = backpack.extractItem(slot, stack.getCount(), false);
            ItemStack remainder = ItemHandlerHelper.insertItemStacked(storage, taken, false);
            if (!remainder.isEmpty()) {
                backpack.insertItem(slot, remainder, false);
                remainderLeft = true;
            }
        }
        if (remainderLeft) {
            npc.fail("fail.gdynworld.blacksmith.storage_full");
        }
    }

    private static boolean hasMaterials(IItemHandler backpack) {
        for (int slot = 0; slot < backpack.getSlots(); slot++) {
            if (isMaterial(backpack.getStackInSlot(slot))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMaterial(ItemStack stack) {
        return stack.is(Items.IRON_INGOT) || stack.is(Items.STICK);
    }

    private static int available(IItemHandler storage, Item item, int needed) {
        int count = 0;
        for (int slot = 0; slot < storage.getSlots() && count < needed; slot++) {
            if (storage.getStackInSlot(slot).is(item)) {
                count += storage.extractItem(slot, needed - count, true).getCount();
            }
        }
        return count;
    }

    private static boolean take(IItemHandler storage, Item item, int needed, List<ItemStack> ingredients) {
        for (int slot = 0; slot < storage.getSlots() && needed > 0; slot++) {
            if (storage.getStackInSlot(slot).is(item)) {
                ItemStack taken = storage.extractItem(slot, needed, false);
                if (!taken.isEmpty()) {
                    ingredients.add(taken);
                    needed -= taken.getCount();
                }
            }
        }
        return needed == 0;
    }
}
