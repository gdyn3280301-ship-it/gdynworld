package demo.parts;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Parts;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 字段技能示例：齐射。技能也是组件：放进字段就是一个技能，字段名就是技能 ID。
 * 构造参数是每份不一样的常量（扇面角度），{@code ARROWS} 是面板上能调的参数（每份各自调，可以用 {@code .with} 给初始值）。
 */
@Effect(cooldown = 60, tags = Parts.RANGED)
public class Volley extends Skill<GdynNpc> {
    static final Param.Int ARROWS = Param.integer("arrows", 3).range(1, 12);
    private final float spread;

    public Volley(float spread) {
        this.spread = spread;
    }

    @Override
    public Node task(SkillTarget t) {
        GdynNpc npc = t.actor(GdynNpc.class);
        int n = ARROWS.get(this);
        for (int i = 0; i < n; i++) {
            float yaw = npc.getYRot() + (n == 1 ? 0 : (i / (float) (n - 1) - 0.5F) * spread);
            Arrow a = new Arrow(npc.level(), npc, new ItemStack(Items.ARROW), null);
            a.shootFromRotation(npc, npc.getXRot(), yaw, 0, 2.5F, 1F);
            npc.level().addFreshEntity(a);
        }
        return null;
    }
}
