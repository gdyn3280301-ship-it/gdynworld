package lordera.combat;

import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Processes;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.level.Level;

/** 室外按当前活动消耗精力，居民房屋负责恢复。 */
@Script(defaultOn = true)
public class CombatEnergy extends NpcScript {
    static final float SEEK_REST_AT = 35;

    @Update(interval = 20)
    public void expend(GdynNpc npc, int deltaTime) {
        float energy = CombatStats.ENERGY.get(npc);
        if (energy <= 0) return;
        float rate = switch (npc.activity()) {
            case IDLE -> 0.025f;
            case MOVING -> 0.25f;
            case DIGGING, BUILDING, CLEARING -> 0.55f;
            case ATTACKING -> 0.8f;
        };
        var pos = npc.blockPosition();
        if (npc.level().getBiome(pos).value().coldEnoughToSnow(pos)) rate *= 1.7f;
        CombatStats.ENERGY.set(npc, Math.max(0, energy - rate * deltaTime / 20));
    }

    @Override
    public void processes(GdynNpc npc, Processes out) {
        if (npc.level().dimension().equals(Level.NETHER)) return;
        float energy = CombatStats.ENERGY.get(npc);
        if (energy <= SEEK_REST_AT) {
            // 一个休息名额对应一张床位。恢复量由入屋后的休息过程决定。
            out.add("lordera_combat:rest").in(CombatStats.REST, 1).urgency(energy <= 15 ? Urgency.HIGH : Urgency.NORMAL).work("lordera:rest");
        }
    }
}
