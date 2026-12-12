package demo.slots;

import com.gaodynasty.gdynworld.api.script.Hit;
import com.gaodynasty.gdynworld.api.script.LivingScript;
import com.gaodynasty.gdynworld.api.script.ScriptAttribute;
import com.gaodynasty.gdynworld.api.script.SkillTags;
import net.minecraft.world.entity.LivingEntity;

/** 挂给活体后，近战按属性值决定暴击。 */
public final class CriticalAttributeDemo extends LivingScript<LivingEntity> {
    public static final ScriptAttribute CRIT = ScriptAttribute.define("demo:crit_chance", 0.25).range(0, 1);

    @Override
    public void onDeal(LivingEntity attacker, Hit hit) {
        if (hit.has(SkillTags.MELEE) && attacker.getRandom().nextDouble() < CRIT.value(attacker)) {
            hit.amount *= 2;
        }
    }
}
