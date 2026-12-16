package demo.parts;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 用组件拼出来的火枪手：自己只写「射击」，弹匣（换弹技能、容量参数、自动换弹）是 {@link Magazine} 带来的。 */
public class Musketeer extends NpcScript {
    final Magazine mag = new Magazine(60);

    @Effect(cooldown = 10)
    public class Shoot extends Skill<GdynNpc> {
        @Override
        public Node task(SkillTarget t) {
            GdynNpc npc = t.actor(GdynNpc.class);
            if (!mag.take()) return null;
            Arrow a = new Arrow(npc.level(), npc, new ItemStack(Items.ARROW), null);
            a.shootFromRotation(npc, npc.getXRot(), npc.getYRot(), 0, 3F, 0.5F);
            npc.level().addFreshEntity(a);
            return null;
        }
    }
}
