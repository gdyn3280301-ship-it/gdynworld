package demo.coroutine;

import static com.gaodynasty.gdynworld.api.script.Co.*;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Damage;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Go;
import com.gaodynasty.gdynworld.api.script.Hud;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/**
 * 协程示例：挂到 NPC 上，放「仪式」。倒数三秒 → 走到前方四格 → 原地站着等人打它（最多 5 秒）→ 回原处。
 * 被撤（按 H、下别的命令）时 finally 里把发光关掉。
 */
public class CoroutineDemo extends NpcScript {
    @Effect(cooldown = 200)
    public class Ritual extends Skill<GdynNpc> {
        @Override
        public Behavior<?> task(SkillTarget t) {
            return ritual(t.actor(GdynNpc.class));
        }
    }

    @Coroutine
    static Behavior<GdynNpc> ritual(GdynNpc npc) {
        Vec3 home = npc.position();
        npc.setGlowingTag(true);
        try {
            for (int i = 3; i > 0; i--) {
                Hud.popup(npc, Component.literal(String.valueOf(i)), 0xD080FF, 1.5f);
                sleep(20);
            }
            Vec3 spot = home.add(npc.getLookAngle().multiply(4, 0, 4));
            await(Go.to(spot, 1.0));
            Hud.emote(npc, "alert", 40);
            Damage.Dealt hit = await(Damage.DEALT.filter(d -> d.hit().victim == npc), 100);   // 最多等 5 秒
            if (hit != null) {
                Hud.popup(npc, Component.literal("-" + (int) hit.dealt()), 0xFF4040, 1.2f);
            }
            await(Go.to(home, 1.0));
        } finally {
            npc.setGlowingTag(false);
        }
        return null;
    }
}
