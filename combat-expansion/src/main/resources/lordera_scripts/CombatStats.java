package lordera.combat;

import com.gaodynasty.gdynworld.api.script.Column;
import com.gaodynasty.gdynworld.api.script.ColumnSpec;
import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.NpcData;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.internal.building.BuildingCategory;
import com.gaodynasty.gdynworld.internal.building.BuildingSync;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingTypes;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.damagesource.DamageSource;

/** 战斗附属拥有的持久 NPC 数据列。玩法脚本通过这些列读写。 */
@Script(defaultOn = true)
public class CombatStats extends RuleScript {
    public static final int MAX_ENERGY = 100;
    public static final int MAX_LEVEL = 100;
    public static final int XP_PER_LEVEL = 100;
    public static final String ENERGY_ID = "lordera_combat:energy";
    public static final Res REST = Res.stat(ENERGY_ID);
    public static final ResourceLocation DIRT_HOUSE = ResourceLocation.fromNamespaceAndPath("lordera_combat", "dirt_house");

    public static final Column.Floats HUNGER = NpcData.floatColumn("lordera_combat:hunger", 20,
            ColumnSpec.of().persistent().display("food", 0xFFE8A849, 20, "stat.lordera_combat.hunger"));

    public static final Column.Floats MORALE = NpcData.floatColumn("lordera_combat:morale", 70,
            ColumnSpec.of().persistent().display("morale", 0xFF62A6FA, 100, "stat.lordera_combat.morale"));

    public static final Column.Ints LEVEL = NpcData.intColumn("lordera_combat:level", 1,
            ColumnSpec.of().persistent().display("level", 0xFFE9CA6B, MAX_LEVEL, "stat.lordera_combat.level"));

    public static final Column.Floats ENERGY = NpcData.floatColumn(ENERGY_ID, MAX_ENERGY,
            ColumnSpec.of().persistent().display("energy", 0xFF72D5BD, MAX_ENERGY, "stat.lordera_combat.energy"));

    public static final Column.Ints XP = NpcData.intColumn("lordera_combat:xp", 0,
            ColumnSpec.of().persistent().display("xp", 0xFF9DD36D, XP_PER_LEVEL, "stat.lordera_combat.xp"));

    @Override
    public void onAttach(MinecraftServer server) {
        var types = BuildingTypes.get(server);
        if (types.contains(DIRT_HOUSE)) return;
        var template = server.getStructureManager().get(DIRT_HOUSE);
        if (template.isEmpty()) return;
        types.put(new BuildingType(DIRT_HOUSE, "Dirt House", DIRT_HOUSE, BuildingCategory.CONSTRUCTIBLE,
                template.get().getSize(), 2, 0, 0, "housing"));
        BuildingSync.sendTypes(server);
    }

    public static void awardXp(GdynNpc npc, int amount) {
        int level = LEVEL.get(npc);
        if (amount <= 0 || level >= MAX_LEVEL) return;
        long total = (long) XP.get(npc) + amount;
        int gained = (int) Math.min(MAX_LEVEL - level, total / XP_PER_LEVEL);
        LEVEL.set(npc, level + gained);
        XP.set(npc, level + gained == MAX_LEVEL ? XP_PER_LEVEL : (int) (total % XP_PER_LEVEL));
    }

    @After(value = "die", params = DamageSource.class)
    public void awardKillXp(GdynNpc victim, Args args) {
        DamageSource damage = args.get(0);
        if (!victim.isAlive() && damage.getEntity() instanceof GdynNpc killer
                && killer.isAlive() && Fight.hostile(killer, victim)) awardXp(killer, 10);
    }
}
