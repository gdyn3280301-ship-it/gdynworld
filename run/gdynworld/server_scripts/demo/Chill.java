package demo;

import com.gaodynasty.gdynworld.api.script.EffectScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/** 「寒意」：减速、冒雪花。示例 {@code SlotContentDemo} 的法杖和陷阱按 ID {@code Chill} 施加。 */
@Script(tags = "debuff")
public class Chill extends EffectScript<LivingEntity> {
    @Override
    public int color() {
        return 0x88DDFF;
    }

    @Override
    public String icon() {
        return "minecraft:snowball";
    }

    @Override
    public void onStart(LivingEntity e, MobEffectInstance effect) {
        e.setTicksFrozen(Math.max(e.getTicksFrozen(), 80));
    }

    @Update(interval = 10)
    public void chill(LivingEntity e) {
        e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 15, 1, false, false));
    }
}
