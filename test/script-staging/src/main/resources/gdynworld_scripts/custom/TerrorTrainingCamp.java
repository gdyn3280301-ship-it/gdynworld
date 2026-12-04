package custom;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.Needs;
import com.gaodynasty.gdynworld.api.script.NpcData;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Ring;
import com.gaodynasty.gdynworld.api.script.Spot;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.Housing;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Items;

import java.util.List;

/** 挂到可入住且有库存的建筑上，训练住户并消耗库存里的 TNT。 */
public class TerrorTrainingCamp extends BuildingScript {
    private static final ResourceLocation CAMP = ResourceLocation.fromNamespaceAndPath("gdynworld", "builtin/terror_training_camp");
    private static final List<Spot> TRAINING_SPOTS = List.of(Spot.stand(2.5, 1, 4.5, 0), Spot.stand(6.5, 1, 4.5, 0));
    private static final int TRAINING_SECONDS = 10;
    private static final String PROGRESS = "gdynworld:demolition_training";
    private static final String UNIT_SCRIPT = DemolitionTrooper.class.getSimpleName();

    @Param
    private DemolitionTrooper.Variant variant = DemolitionTrooper.Variant.RUNNER;

    @Override
    public void needs(BuildingInstance building, Needs out) {
        if (building.residents().stream().noneMatch(resident -> !isTrained(resident))) return;
        int missing = variant.tnt - Gdyn.Items.count(building.storage(), Items.TNT);
        if (missing > 0) out.need(Res.item(Items.TNT), missing).via(Channel.HAUL);
    }

    @Update(interval = 20, whileWorking = true)
    public void train(BuildingInstance building) {
        if (!(building.level() instanceof ServerLevel level)) return;
        for (int i = 0; i < building.residents().size(); i++) {
            CompoundTag resident = building.residents().get(i);
            if (isTrained(resident)) continue;
            var storage = building.storage();
            if (Gdyn.Items.count(storage, Items.TNT) < variant.tnt) return;
            CompoundTag data = NpcData.resident(resident, building).persistentData();
            int progress = data.getInt(PROGRESS) + 1;
            if (progress < TRAINING_SECONDS) {
                data.putInt(PROGRESS, progress);
                BuildingManager.get(level).setDirty();
                return;
            }

            var payment = Gdyn.Items.take(storage, Items.TNT, variant.tnt);
            if (payment.getCount() < variant.tnt) {
                var remainder = Gdyn.Items.put(storage, payment);
                var pos = building.origin();
                if (!remainder.isEmpty()) Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), remainder);
                return;
            }
            data.remove(PROGRESS);
            data.putString(DemolitionTrooper.VARIANT, variant.name());
            var scripts = resident.getList("Scripts", Tag.TAG_STRING);
            scripts.add(StringTag.valueOf(UNIT_SCRIPT));
            resident.put("Scripts", scripts);

            var trainee = Housing.evict(level, building, i);
            if (trainee == null || level.getEntity(trainee.getUUID()) != trainee) {
                // 出屋失败时保留受训完成的住户，仍可从原住户界面请出。
                building.residents().add(i, resident);
                BuildingManager.get(level).setDirty();
            }
            return;
        }
    }

    @Override
    public Ring residentRing(BuildingInstance building, CompoundTag resident) {
        float progress = isTrained(resident) ? 1.0F
                : resident.getCompound("NeoForgeData").getInt(PROGRESS) / (float) TRAINING_SECONDS;
        return Ring.of(progress, 0xFFFF7733);
    }

    @Override
    public List<Spot> residentSpots(BuildingInstance building) {
        return CAMP.equals(building.typeId()) ? TRAINING_SPOTS : List.of();
    }

    private static boolean isTrained(CompoundTag resident) {
        return resident.getList("Scripts", Tag.TAG_STRING).stream().anyMatch(tag -> UNIT_SCRIPT.equals(tag.getAsString()));
    }
}
