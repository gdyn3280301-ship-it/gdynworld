package custom;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Interaction;
import com.gaodynasty.gdynworld.api.script.NpcData;
import com.gaodynasty.gdynworld.api.script.Ring;
import com.gaodynasty.gdynworld.api.script.Spot;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.content.Hospital;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.EnterBuildingTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;

import java.util.List;

public class HospitalCare extends BuildingScript {
    private static final int CARE_COLOR = 0xFF42CFA5;
    private static final float HEAL_PER_PULSE = 2.0F;
    private static final String FULL = "fail.gdynworld.hospital.full";
    private static final String HEALTHY = "fail.gdynworld.hospital.healthy";
    private static final String CLOSED = "message.gdynworld.housing_not_working";
    // 两侧病房各两张床。躺姿的原点放在床头、床尾之间，头朝外墙。
    private static final List<Spot> BEDS = List.of(
            Spot.sleep(3, 1.35, 6.5, 90), Spot.sleep(12, 1.35, 6.5, -90),
            Spot.sleep(3, 1.35, 9.5, 90), Spot.sleep(12, 1.35, 9.5, -90));

    private ServerLevel level;

    @Override
    public void onAttach(ServerLevel level, BuildingInstance building) {
        this.level = level;
    }

    @Override
    public boolean canResidentEnter(ServerLevel level, BuildingInstance building, GdynNpc npc) {
        return npc.getHealth() < npc.getMaxHealth();
    }

    @Override
    public List<Spot> residentSpots(BuildingInstance building) {
        return Hospital.ID.equals(building.typeId()) ? BEDS : List.of();
    }

    @Override
    public List<Bar> bars(BuildingInstance building) {
        return List.of(Bar.of("bar.gdynworld.hospital.beds", building.residents().size(),
                Housing.capacity(level, building), CARE_COLOR));
    }

    @Override
    public Ring residentRing(BuildingInstance building, CompoundTag resident) {
        return Ring.of(NpcData.resident(resident, building).health() / maxHealth(resident), CARE_COLOR);
    }

    @Interaction(isDefault = true, when = "hasBed", color = CARE_COLOR)
    public NpcTask seekTreatment(GdynNpc npc, BuildingInstance building) {
        if (!canResidentEnter(level, building, npc)) {
            npc.fail(HEALTHY);
            return null;
        }
        return new EnterBuildingTask(building.id()) {
            @Override
            public boolean tick(GdynNpc patient) {
                // 前往医院时，伤员可能已在途中被治好，也可能被其他伤员占去最后一张床。
                if (!canResidentEnter(level, building, patient)) {
                    patient.fail(HEALTHY);
                    return true;
                }
                if (building.functional() && !building.demolishing() && !Housing.hasRoom(level, building)) {
                    patient.fail(FULL);
                    return true;
                }
                return super.tick(patient);
            }

            @Override
            public String phase() {
                return "phase.gdynworld.hospital_admission";
            }
        };
    }

    Usable hasBed(BuildingInstance building) {
        if (!building.functional() || building.demolishing()) {
            return Usable.disabled(CLOSED);
        }
        return Usable.when(Housing.hasRoom(level, building), FULL);
    }

    @Effect(interval = 40, when = "hasPatients")
    public void treatPatients(BuildingInstance building) {
        boolean changed = false;
        for (int index = building.residents().size() - 1; index >= 0; index--) {
            CompoundTag resident = building.residents().get(index);
            NpcData patient = NpcData.resident(resident, building);
            float max = maxHealth(resident);
            float health = patient.health();
            float healed = Math.min(max, health + HEAL_PER_PULSE);
            if (healed > health) {
                patient.setHealth(healed);
                changed = true;
            }
            if (healed >= max) {
                Housing.evict(level, building, index);
            }
        }
        if (changed) {
            BuildingManager.get(level).setDirty();
        }
    }

    Usable hasPatients(BuildingInstance building) {
        if (!building.functional() || building.demolishing()) {
            return Usable.disabled(CLOSED);
        }
        return Usable.when(!building.residents().isEmpty(), "fail.gdynworld.hospital.no_patients");
    }

    private static float maxHealth(CompoundTag resident) {
        var attributes = new AttributeMap(DefaultAttributes.getSupplier(GdynEntities.NPC.get()));
        attributes.load(resident.getList("attributes", Tag.TAG_COMPOUND));
        for (var entry : resident.getList("active_effects", Tag.TAG_COMPOUND)) {
            MobEffectInstance effect = MobEffectInstance.load((CompoundTag) entry);
            if (effect != null) {
                effect.getEffect().value().addAttributeModifiers(attributes, effect.getAmplifier());
            }
        }
        return (float) attributes.getValue(Attributes.MAX_HEALTH);
    }
}
