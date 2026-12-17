package demo;

import com.gaodynasty.gdynworld.api.script.LootEdit;
import com.gaodynasty.gdynworld.api.script.RecipeEdits;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.TagEdits;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 改配方、标签、掉落的示例（默认不启用，Q+L 世界脚本里挂上就生效，摘掉就还原）：
 * <ul>
 *   <li>配方：去掉铁剑的原版配方；烈焰棒 + 钻石做钻石剑；两个小麦无序合成两个面包；腐肉烧成皮革。</li>
 *   <li>标签：腐肉算食物（{@code c:foods}）；新标签 {@code demo:blades} 收进全部剑和斧。</li>
 *   <li>掉落：玩家杀的僵尸多掉一颗绿宝石；所有箱子里不再有腐肉。</li>
 * </ul>
 */
public class DataEditsDemo extends RuleScript {
    @Override
    public void recipes(RecipeEdits r) {
        r.remove("minecraft:iron_sword");
        r.shaped("demo:blaze_diamond_sword", new ItemStack(Items.DIAMOND_SWORD), new String[] {" D ", " D ", " B "},
                'D', Items.DIAMOND, 'B', Items.BLAZE_ROD);
        r.shapeless("demo:easy_bread", new ItemStack(Items.BREAD, 2), Items.WHEAT, Items.WHEAT);
        r.smelting("demo:flesh_to_leather", Items.ROTTEN_FLESH, new ItemStack(Items.LEATHER), 0.1F, 200);
    }

    @Override
    public void tags(TagEdits t) {
        t.items("c:foods", Items.ROTTEN_FLESH);
        t.add(Registries.ITEM, "demo:blades", "#minecraft:swords", "#minecraft:axes");
    }

    @Override
    public void loot(LootEdit l) {
        if (l.is("minecraft:entities/zombie") && l.killer() instanceof Player) {
            l.add(new ItemStack(Items.EMERALD));
        }
        if (l.table().getPath().startsWith("chests/")) {
            l.remove(Items.ROTTEN_FLESH);
        }
    }
}
