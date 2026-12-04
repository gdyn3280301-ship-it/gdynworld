package core;

import com.gaodynasty.gdynworld.api.script.Reactions;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Targeting;
import com.gaodynasty.gdynworld.api.script.Tasks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;

/**
 * 核心内置规则脚本 core:BasicCombat：空闲主动寻敌。闲着的 NPC 每秒按现在生效的寻敌策略（{@link Targeting}，默认是
 * 范围内最近的、看得见的敌人）找一个，找到就自己去打（优先级 6，比搬运这类调度的活不急，玩家命令会顶掉它）。
 * 关掉这个脚本，NPC 就不会自己去找敌人；被打还手、手动下令攻击、攻击移动照常。
 * 战斗附属可以关掉它换成自己的，或者只用 {@code Targeting.use} 换策略（比如进烟的敌人不能成为新目标）。
 */
@Script(defaultOn = true)
public class BasicCombat extends RuleScript {
    public static final String IDLE_HUNT = "core:idle_hunt";

    @Override
    public void onAttach(MinecraftServer server) {
        Reactions.onIdle(IDLE_HUNT, 6, npc -> {
            LivingEntity enemy = Targeting.find(npc);
            return enemy != null ? Tasks.attack(enemy) : null;
        });
    }

    @Override
    public void onDetach(MinecraftServer server) {
        Reactions.remove(IDLE_HUNT);
    }
}
