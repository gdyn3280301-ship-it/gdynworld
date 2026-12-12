package combat;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Targeting;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;

/** 主动寻敌只在敌对阵营的 NPC 中选人。 */
@Script(defaultOn = true)
public class NpcOnlyTargeting extends RuleScript {
    private static final String RULE = "combat:npc_only_targeting";

    @Override
    public void onAttach(MinecraftServer server) {
        Targeting.use(RULE, 5, new Targeting.Policy() {
            @Override
            public boolean candidate(GdynNpc npc, LivingEntity target) {
                return target instanceof GdynNpc && Targeting.DEFAULT.candidate(npc, target);
            }

            @Override
            public boolean keep(GdynNpc npc, LivingEntity target) {
                return candidate(npc, target) && Targeting.DEFAULT.keep(npc, target);
            }
        });
    }

    @Override
    public void onDetach(MinecraftServer server) {
        Targeting.remove(RULE);
    }
}
