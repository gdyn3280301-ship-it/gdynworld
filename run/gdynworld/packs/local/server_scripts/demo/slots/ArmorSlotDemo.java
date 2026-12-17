package demo.slots;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptArmor;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.world.item.ArmorItem;

/** 仓储脚本的物品接口也可以读这些装备。 */
public final class ArmorSlotDemo extends RuleScript {
    public static final ScriptArmor ALLOY = ScriptArmor.material("demo:slot_alloy")
            .defense(3, 8, 6, 3).toughness(2).knockback(0.1F).layers("minecraft:iron");

    public static final ScriptItem HELMET = ScriptItem.define("demo:slot_helmet").armor(ALLOY, ArmorItem.Type.HELMET)
            .texture("minecraft:item/iron_helmet");
    public static final ScriptItem CHEST = ScriptItem.define("demo:slot_chestplate").armor(ALLOY, ArmorItem.Type.CHESTPLATE)
            .texture("minecraft:item/iron_chestplate");
    public static final ScriptItem LEGS = ScriptItem.define("demo:slot_leggings").armor(ALLOY, ArmorItem.Type.LEGGINGS)
            .texture("minecraft:item/iron_leggings");
    public static final ScriptItem FEET = ScriptItem.define("demo:slot_boots").armor(ALLOY, ArmorItem.Type.BOOTS)
            .texture("minecraft:item/iron_boots");
}
