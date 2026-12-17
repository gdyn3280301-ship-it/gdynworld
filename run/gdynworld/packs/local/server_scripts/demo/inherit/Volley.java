package demo.inherit;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;

/**
 * 脚本基类示例：抽象类本身不挂，{@link SnowVolley}、{@link ArrowVolley} 继承它。
 * 技能、参数、@Update、语言键（effect.Volley.Fire、param.Volley.shots）都写在这里，子类只填 shoot。
 */
public abstract class Volley extends NpcScript {
    static final Param.Int SHOTS = Param.integer("shots", 3).range(1, 10);

    /** 子类填：射一发。 */
    protected abstract void shoot(GdynNpc npc, int index);

    /** 子类可以改：闲着时每 2 秒做点什么（默认什么都不做）。 */
    @Update(interval = 40)
    public void idle(GdynNpc npc) {}

    @Effect(cooldown = 100)
    public class Fire extends Skill<GdynNpc> {
        @Override
        public Node task(SkillTarget t) {
            GdynNpc npc = t.actor(GdynNpc.class);
            int n = SHOTS.get(Volley.this);
            for (int i = 0; i < n; i++) shoot(npc, i);
            return null;
        }
    }
}
