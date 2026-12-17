package demo.parts;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.ScriptPart;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.Part;
import com.gaodynasty.gdynworld.api.script.Parts;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;

/**
 * 组件示例：弹匣。放进任何 NPC 脚本的字段里（{@code final Magazine mag = new Magazine(8);}），
 * 那个脚本就多了「换弹」技能、面板上的「弹匣容量」参数、空仓自动换弹，挂着它的 NPC 有组件 ID {@code demo:magazine}（也算远程）。
 */
@Part(value = "demo:magazine", implies = Parts.RANGED)
public class Magazine extends ScriptPart {
    static final Param.Int SIZE = Param.integer("size", 8).range(1, 64);

    private final int reloadTicks;
    private int rounds = -1;
    private int reloading;

    public Magazine(int reloadTicks) {
        this.reloadTicks = reloadTicks;
    }

    /** 打一发：有子弹就扣一发返回 true。 */
    public boolean take() {
        if (rounds < 0) rounds = SIZE.get(this);
        if (rounds == 0 || reloading > 0) return false;
        rounds--;
        return true;
    }

    public int rounds() {
        return Math.max(rounds, 0);
    }

    public void startReload() {
        if (reloading == 0) reloading = reloadTicks;
    }

    @Update(interval = 5)
    public void tick(GdynNpc npc) {
        if (rounds == 0) startReload();   // 空仓自动换
        if (reloading > 0 && (reloading -= 5) <= 0) {
            reloading = 0;
            rounds = SIZE.get(this);
        }
    }

    @Effect(cooldown = 20)
    public class Reload extends Skill<GdynNpc> {
        @Override
        public Node task(SkillTarget t) {
            startReload();
            return null;
        }
    }
}
