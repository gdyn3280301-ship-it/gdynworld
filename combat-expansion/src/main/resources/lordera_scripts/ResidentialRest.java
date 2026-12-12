package lordera.combat;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Processes;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingTypes;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.data.NpcTable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.List;

@Script(defaultOn = true)
public class ResidentialRest extends BuildingScript {
    private static final String VISIT = "lordera_combat:rest_visit";
    public static final Param.Int COMFORT = Param.integer("comfort", 25).range(0, 100);
    public static final Param.Int DIRT_COMFORT = Param.integer("dirt_comfort", 10).range(0, 100);

    static {
        COMFORT.when((ResidentialRest script, BuildingInstance building) ->
                !isDirtHouse(building) && script.isResidence(building) ? Usable.ready() : Usable.hidden());
        DIRT_COMFORT.label("param.ResidentialRest.comfort");
        DIRT_COMFORT.when((ResidentialRest script, BuildingInstance building) ->
                isDirtHouse(building) ? Usable.ready() : Usable.hidden());
    }

    private static boolean isDirtHouse(BuildingInstance building) {
        return CombatStats.DIRT_HOUSE.equals(building.typeId());
    }

    private int comfort(BuildingInstance building) {
        return (isDirtHouse(building) ? DIRT_COMFORT : COMFORT).getInt(this);
    }

    public boolean isResidence(BuildingInstance building) {
        ServerLevel level = building.level();
        if (level == null) return false;
        var type = BuildingTypes.get(level.getServer()).get(building.typeId());
        return type != null && "housing".equals(type.purpose());
    }

    @Override
    public void processes(BuildingInstance building, Processes out) {
        var level = building.level();
        if (!building.functional() || building.demolishing() || !isResidence(building)
                || level.dimension().equals(Level.NETHER)) return;
        int vacancies = Housing.capacity(level, building) - building.residents().size();
        if (vacancies > 0) out.add("lordera_combat:rest_bed").out(CombatStats.REST, 1).runs(vacancies).work("lordera:rest").serve((npc, amount) -> {
            if (CombatStats.ENERGY.get(npc) > CombatEnergy.SEEK_REST_AT) return 0;
            var data = npc.getPersistentData();
            data.putBoolean(VISIT, true);
            if (Housing.enter(level, building, npc)) return 1;
            data.remove(VISIT);
            return 0;
        });
    }

    @Update(interval = 20, whileWorking = true)
    public void recover(BuildingInstance building, int deltaTime) {
        var level = building.level();
        if (!isResidence(building) || building.demolishing() || level.dimension().equals(Level.NETHER) || building.residents().isEmpty()) return;
        float gain = (1.2f + comfort(building) * 0.032f) * deltaTime / 20;
        for (int index = building.residents().size() - 1; index >= 0; index--) {
            var resident = building.residents().get(index);
            if (!resident.hasUUID("UUID")) continue;
            int row = NpcTable.rowOf(resident.getUUID("UUID"));
            if (row < 0) continue;
            float restored = Math.min(CombatStats.MAX_ENERGY, CombatStats.ENERGY.get(row) + gain);
            CombatStats.ENERGY.set(row, restored);
            if (restored >= CombatStats.MAX_ENERGY && resident.getCompound("NeoForgeData").getBoolean(VISIT)) {
                Housing.evict(level, building, index);
            }
        }
    }

    @Override
    public void onResidentLeave(ServerLevel level, BuildingInstance building, Entity resident) {
        if (resident instanceof GdynNpc npc) npc.getPersistentData().remove(VISIT);
    }

    @Override
    public List<Bar> bars(BuildingInstance building) {
        return isResidence(building)
                ? List.of(Bar.of("stat.lordera_combat.comfort", comfort(building), 100, 0xFFB8AF74))
                : List.of();
    }
}
