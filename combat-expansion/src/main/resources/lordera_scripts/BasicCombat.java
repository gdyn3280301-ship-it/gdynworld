package core;

import com.gaodynasty.gdynworld.api.script.Reactions;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Targeting;
import com.gaodynasty.gdynworld.api.script.Tasks;
import net.minecraft.server.MinecraftServer;

/**
 * 战斗附属内置规则脚本 lordera_combat:BasicCombat：空闲主动寻敌。闲着的 NPC 按现在生效的寻敌策略（{@link Targeting}，默认是范围内最近的、
 * 看得见的敌人）等敌人，看到就自己去打（优先级 6，比搬运这类调度的活不急，玩家命令会顶掉它）。
 * 不轮询：附近有活体进来、阵营变了、策略换了才找（{@link Targeting#onSighted}）。
 * 关掉这个脚本，NPC 就不会自己去找敌人；被打还手、手动下令攻击、攻击移动照常。
 * 战斗附属可以关掉它换成自己的，或者只用 {@code Targeting.use} 换策略（比如进烟的敌人不能成为新目标）。
 */
@Script(defaultOn = true)
public class BasicCombat extends RuleScript {
    public static final String IDLE_HUNT = "core:idle_hunt";

    @Override
    public void onAttach(MinecraftServer server) {
        Targeting.onSighted(IDLE_HUNT, 6, (npc, enemy) -> {
            com.gaodynasty.gdynworld.api.script.Hud.emote(npc, "alert", 30);   // 发现敌人：头顶冒「!」（core:BasicHud 画）
            return Tasks.attack(enemy);
        });
    }

    @Override
    public void onDetach(MinecraftServer server) {
        Targeting.removeSighted(IDLE_HUNT);
    }
}
