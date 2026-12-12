package demo;

import com.gaodynasty.gdynworld.api.script.EffectScript;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.ScriptDamage;
import com.gaodynasty.gdynworld.api.script.ScriptEnchant;
import com.gaodynasty.gdynworld.api.script.SkillTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * 脚本物品和方块的示例：重载脚本后创造栏「脚本物品和方块」里就有，或者 {@code /lordera give @s demo:frost_wand}。
 * 这里全用内置贴图和模型，不用放文件；换成外置的就写 {@code server:items/名字}（文件放服务端 gdynworld/assets/items/）。
 * <ul>
 *   <li>寒霜法杖：手持握法 + 自发光 + 冰冻着色器特效 + 附魔光效；右键给 6 格内的活物上「寒意」（效果脚本 {@code Chill}）。</li>
 *   <li>红宝石：平面贴图。</li>
 *   <li>发光矿石：自发光的方块，真的会照亮周围；要铁镐以上……这里只要求镐，掉 2 颗红宝石。</li>
 *   <li>寒霜陷阱：没有碰撞、半透明，走进去就上「寒意」。</li>
 *   <li>祭坛：自定义形状、朝向玩家，右键说一句话。</li>
 * </ul>
 * 脚本之间按 ID 对上：物品、方块用 {@code define} 时起的 ID，效果用效果脚本的 ID（类名或 {@code server:路径}）。
 */
public class SlotContentDemo extends RuleScript {
    static final ScriptItem RUBY = ScriptItem.define("demo:ruby").texture("minecraft:item/redstone").rarity(Rarity.UNCOMMON);

    static final ScriptItem FROST_WAND = ScriptItem.define("demo:frost_wand")
            .texture("minecraft:item/blaze_rod").handheld().emissive()
            .shader("gdynworld:model_frozen", 0xCC88DDFF)
            .glint().durability(64).rarity(Rarity.RARE)
            .onUse((level, player, hand, stack) -> {
                for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(player.blockPosition()).inflate(6), e -> e != player)) {
                    var chill = EffectScript.of(level, "Chill", 100);
                    if (chill != null) e.addEffect(chill, player);
                    e.hurt(SlotContentDemo.FROST.source(level, player), 2);
                }
                stack.hurtAndBreak(1, player, net.minecraft.world.entity.LivingEntity.getSlotForHand(hand));
                return InteractionResult.SUCCESS;
            });

    static final ScriptBlock GLOW_ORE = ScriptBlock.define("demo:glow_ore")
            .cube("minecraft:block/deepslate_emerald_ore").emissive().light(9)
            .hardness(4).tool("pickaxe").needsTool().sound("deepslate")
            .drops(state -> List.of(RUBY.stack(2)));

    static final ScriptBlock FROST_TRAP = ScriptBlock.define("demo:frost_trap")
            .cube("minecraft:block/blue_ice").translucent().noCollision().hardness(0.5F).sound("glass")
            .onInside((state, level, pos, entity) -> {
                if (entity instanceof LivingEntity e && level.getGameTime() % 10 == 0) {
                    var chill = EffectScript.of(level, "Chill", 60);
                    if (chill != null) e.addEffect(chill);
                }
            });

    /** 附魔「吸血」：附在剑上，打人带吸血语义（默认吸血脚本按实际伤害回血）。附魔台能出。 */
    static final ScriptEnchant VAMPIRIC = ScriptEnchant.define("demo:vampiric")
            .items("#minecraft:swords").inTable()
            .onDeal((level, attacker, hit) -> hit.tag(SkillTags.LIFESTEAL));

    /** 伤害类型「寒霜」：无视护甲，自带魔法语义，有自己的死亡信息。法杖打出的就是它。 */
    static final ScriptDamage FROST = ScriptDamage.define("demo:frost").tags(SkillTags.MAGIC).vanilla("minecraft:bypasses_armor");

    /** 会计数的方块：每秒 +1，存在这一格自己的数据里；叠一层冰冻特效。右键看数。 */
    static final ScriptBlock COUNTER = ScriptBlock.define("demo:counter")
            .cube("minecraft:block/note_block").shader("gdynworld:model_frozen", 0x8888DDFF).keepsData()
            .onTick(20, (state, level, pos, data) -> {
                data.putInt("n", data.getInt("n") + 1);
                ScriptBlock.save(level, pos);
            })
            .onUse((state, level, pos, player, hit) -> {
                var data = ScriptBlock.data(level, pos);
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal(String.valueOf(data != null ? data.getInt("n") : 0)));
                return InteractionResult.SUCCESS;
            });

    static final ScriptBlock ALTAR = ScriptBlock.define("demo:altar")
            .model("minecraft:block/enchanting_table").shape(0, 0, 0, 16, 12, 16).facing()
            .hardness(5).tool("pickaxe").sound("stone")
            .onUse((state, level, pos, player, hit) -> {
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal("✦"));
                return InteractionResult.SUCCESS;
            });
}
