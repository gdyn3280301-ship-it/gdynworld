package custom;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.Needs;
import com.gaodynasty.gdynworld.api.script.NpcData;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Ring;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.Housing;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;

/** 按住户分别推进训练，完成时使用库存的铁装备给住户换装。 */
public class BasicTrainingCamp extends BuildingScript {
    private static final int TRAINING_TICKS = 400;
    private static final int TRAINING_INTERVAL = 20;
    private static final String PROGRESS = "gdynworld:basic_training_ticks";
    private static final String TRAINED = "gdynworld:basic_training_complete";
    // 原版存档的盔甲顺序为脚、腿、胸、头。
    private static final List<Item> KIT = List.of(Items.IRON_BOOTS, Items.IRON_LEGGINGS, Items.IRON_CHESTPLATE,
            Items.IRON_HELMET, Items.IRON_SWORD);

    @Override
    public void needs(BuildingInstance building, Needs out) {
        long trainees = building.residents().stream().filter(resident -> !isTrained(resident)).count();
        if (trainees == 0) return;
        var storage = building.storage();
        for (Item item : KIT) {
            long missing = trainees - Gdyn.Items.count(storage, item);
            if (missing > 0) out.need(Res.item(item), missing).via(Channel.HAUL);
        }
    }

    @Update(interval = TRAINING_INTERVAL, whileWorking = true)
    public void train(BuildingInstance building) {
        if (building.residents().isEmpty() || !(building.level() instanceof ServerLevel level)) return;
        var storage = building.storage();
        int sets = building.residents().size();
        for (Item item : KIT) {
            sets = Math.min(sets, Gdyn.Items.count(storage, item));
            if (sets == 0) return;
        }

        for (int i = 0; i < building.residents().size() && sets > 0; i++) {
            CompoundTag resident = building.residents().get(i);
            if (isTrained(resident)) continue;
            sets--;
            var data = NpcData.resident(resident, building).persistentData();
            int progress = data.contains(PROGRESS) ? data.getInt(PROGRESS) + TRAINING_INTERVAL : 0;
            if (progress < TRAINING_TICKS) {
                data.putInt(PROGRESS, progress);
                BuildingManager.get(level).setDirty();
                continue;
            }

            List<ItemStack> kit = new ArrayList<>(KIT.size());
            for (Item item : KIT) {
                ItemStack piece = Gdyn.Items.take(storage, item, 1);
                if (piece.isEmpty()) break;
                kit.add(piece);
            }
            if (kit.size() < KIT.size()) {
                for (ItemStack piece : kit) returnGear(level, building, storage, piece);
                return;
            }

            ListTag armor = new ListTag();
            for (int slot = 0; slot < 4; slot++) armor.add(kit.get(slot).save(level.registryAccess()));
            ListTag oldArmor = resident.getList("ArmorItems", Tag.TAG_COMPOUND);
            ListTag oldHands = resident.getList("HandItems", Tag.TAG_COMPOUND);
            ListTag hands = new ListTag();
            hands.add(kit.getLast().save(level.registryAccess()));
            hands.add(oldHands.getCompound(1).copy());
            resident.put("ArmorItems", armor);
            resident.put("HandItems", hands);
            for (int slot = 0; slot < 4; slot++) {
                returnGear(level, building, storage, ItemStack.parseOptional(level.registryAccess(), oldArmor.getCompound(slot)));
            }
            returnGear(level, building, storage, ItemStack.parseOptional(level.registryAccess(), oldHands.getCompound(0)));
            data.remove(PROGRESS);
            data.putBoolean(TRAINED, true);
            var trainee = Housing.evict(level, building, i);
            if (trainee == null || level.getEntity(trainee.getUUID()) != trainee) {
                building.residents().add(i, resident);
                BuildingManager.get(level).setDirty();
            } else {
                i--;
            }
        }
    }

    @Override
    public Ring residentRing(BuildingInstance building, CompoundTag resident) {
        float progress = isTrained(resident) ? 1.0F
                : resident.getCompound("NeoForgeData").getInt(PROGRESS) / (float) TRAINING_TICKS;
        return Ring.of(progress, 0xFF5797DD);
    }

    private static boolean isTrained(CompoundTag resident) {
        return resident.getCompound("NeoForgeData").getBoolean(TRAINED);
    }

    private static void returnGear(ServerLevel level, BuildingInstance building, IItemHandler storage, ItemStack gear) {
        if (gear.isEmpty()) return;
        var remainder = Gdyn.Items.put(storage, gear);
        var pos = building.origin();
        if (!remainder.isEmpty()) Containers.dropItemStack(level, pos.getX(), pos.getY() + 1, pos.getZ(), remainder);
    }
}
