package examples;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;

import java.util.List;

/**
 * NPC 示例脚本「Medic」：要选目标的技能、要走一段才算放完的技能、分区的定时逻辑。
 */
public class Medic extends NpcScript {
    /**
     * 「治疗」：点了之后选一个单位（敌我都行）。离得超过 6 格会先走过去，到了才放，这时才扣法力、开始冷却。
     * 选中好几个医生时只有离目标最近、准备好了的那个去（星际 2 的做法，默认）。
     */
    @Effect(target = TargetType.UNIT, range = 6, cooldown = 200, mana = 20, color = 0xFF34C759)
    public void heal(GdynNpc npc, SkillTarget target) {
        target.entity().heal(6.0F);
    }

    /**
     * 「集合」：选一个地点（点在建筑上就是它的入口），走过去。返回任务的技能：走到了才算放完，冷却从那时开始；
     * 半路被别的命令打断就不扣冷却。
     */
    @Effect(target = TargetType.POINT, cooldown = 400, color = 0xFF64D2FF)
    public NpcTask rally(GdynNpc npc, SkillTarget target) {
        return Tasks.moveTo(target.pos());
    }

    /** 每 5 秒，每 2×2 区块一片只叫一次：这片的医生都 +1 士气。 */
    @Update(interval = 100, region = 2)
    public void cheer(List<GdynNpc> group) {
        for (GdynNpc n : group) {
            n.setMorale(n.morale() + 1);
        }
    }
}
