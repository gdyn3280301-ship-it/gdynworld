package demo.slots;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.world.entity.projectile.AbstractArrow;

public final class BowSlotDemo extends RuleScript {
    public static final ScriptItem BOW = ScriptItem.define("demo:slot_longbow").bow(28, 1.15F)
            .texture("minecraft:item/bow")
            .useFrames("minecraft:item/bow_pulling_0", "minecraft:item/bow_pulling_1", "minecraft:item/bow_pulling_2")
            .onShoot(shot -> { if (shot instanceof AbstractArrow arrow) arrow.setBaseDamage(arrow.getBaseDamage() + 1); });
}
