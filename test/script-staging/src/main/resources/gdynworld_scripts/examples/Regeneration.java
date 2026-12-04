package examples;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/**
 * NPC 脚本示例，脚本名为类名「Regeneration」。拿脚本法杖右键 NPC 挂载。显示文本在 lang 目录的 JSON 文件里。
 */
public class Regeneration extends NpcScript {
    /** 字段按挂载实例独立存储，各 NPC 各自统计击杀数。 */
    private int kills;

    /**
     * 方法形式的被动技能，ID 为方法名「regen」。每 100 个游戏刻（约 5 秒）检查一次，NPC 受伤时回复 1 点生命。
     */
    @Effect(interval = 100, when = "isHurt", whileObeying = true) // 天赋：听令时也回血
    public void regen(GdynNpc npc) {
        npc.heal(1.0F);
    }

    Usable isHurt(GdynNpc npc) {
        return Usable.when(npc.getHealth() < npc.getMaxHealth(), "");
    }

    /**
     * 内部类形式的主动技能，ID 为类名「LastStand」。在单位面板显示按钮，生命值低于 10 点时可用。冷却 30 秒，消耗 30 点法力。
     */
    @Effect(cooldown = 600, mana = 30)
    public static class LastStand extends Skill<GdynNpc> {
        /** 第一步判断：自己血量低于 10 才能点；不能点时按钮变灰并显示这个原因（语言键）。 */
        @Override
        public Usable usable(GdynNpc npc) {
            return Usable.when(npc.getHealth() < 10.0F, "effect.Regeneration.LastStand.reason");
        }

        @Override
        public void cast(GdynNpc npc) {
            npc.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 2));
            npc.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 1));
        }
    }

    /** 重写脚本事件方法来接收回调。每击杀 3 次后重置 LastStand 的冷却。 */
    @Override
    public void onKill(GdynNpc npc, LivingEntity victim) {
        if (++kills >= 3) {
            kills = 0;
            skill(LastStand.class).resetCooldown();
        }
    }
}
