package demo.slots;

import com.gaodynasty.gdynworld.api.script.EffectScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptPotion;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potions;

/** 粗制药水加红石，或者 `/lordera give @s demo:bleed_potion`。 */
@Script(tags = "debuff")
public final class BleedPotionDemo extends EffectScript<LivingEntity> {
    public static final ScriptPotion POTION = ScriptPotion.define("demo:bleed_potion")
            .effect("BleedPotionDemo", 120, 0).brew(Potions.AWKWARD, Items.REDSTONE);

    @Override public int color() { return 0xAD2743; }
    @Override public String icon() { return "minecraft:redstone"; }

    @Update(interval = 20)
    public void bleed(LivingEntity entity) {
        entity.hurt(entity.damageSources().magic(), 1);
    }
}
