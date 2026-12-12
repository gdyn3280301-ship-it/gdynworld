package demo.slots;

import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.NpcTags;
import com.gaodynasty.gdynworld.api.script.PlayerScript;
import com.gaodynasty.gdynworld.api.script.ScriptStats;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/** 挂到玩家。击杀末影龙或带 demo:slot_boss 标签的 NPC 会累计。 */
public final class BossStatisticDemo extends PlayerScript {
    public static final ScriptStats KILLS = ScriptStats.define("demo:slot_boss_kills");

    @After(value = "killedEntity", params = {ServerLevel.class, LivingEntity.class})
    public boolean count(ServerPlayer player, Args args, boolean result) {
        LivingEntity victim = args.get(1);
        if (result && (victim.getType() == net.minecraft.world.entity.EntityType.ENDER_DRAGON
                || victim instanceof GdynNpc npc && NpcTags.has(npc, "demo:slot_boss"))) {
            KILLS.award(player, 1);
        }
        return result;
    }
}
