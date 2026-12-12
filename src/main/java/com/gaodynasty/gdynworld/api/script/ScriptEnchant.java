package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.data.DataSlots;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 脚本附魔：占一个附魔空位（原版附魔是进世界时从数据包读的，所以预留了一批 {@code gdynworld:enchant_slot_N}），
 * 附魔台、铁砧、附魔书、{@code /enchant} 都按原版走，效果写在回调里。写在任何脚本类里的静态常量：
 * <pre>{@code
 * static final ScriptEnchant VAMPIRIC = ScriptEnchant.define("mypack:vampiric")
 *         .items("#minecraft:enchantable/weapon").inTable()
 *         .onDeal((level, attacker, hit) -> hit.tag(SkillTags.LIFESTEAL));      // 带它的武器打人都吸血
 * }</pre>
 * 名字在脚本语言表 {@code enchantment.命名空间.名字}。最高 {@value DataSlots#ENCHANT_MAX_LEVEL} 级（空位在数据包里定死的；
 * 回调拿到的等级可以自己再封顶）。
 */
public final class ScriptEnchant {
    @FunctionalInterface public interface Deal { void deal(int level, LivingEntity attacker, Hit hit); }
    @FunctionalInterface public interface Damaged { void damaged(int level, LivingEntity victim, Hit hit); }
    @FunctionalInterface public interface Mine { void mine(int level, Player player, BlockPos pos, BlockState state); }

    final String id;
    final List<String> items = new ArrayList<>();
    final List<String> tags = new ArrayList<>();
    @Nullable public Deal onDeal;
    @Nullable public Damaged onDamaged;
    @Nullable public Mine onMine;

    private ScriptEnchant(String id) {
        this.id = id;
    }

    public static ScriptEnchant define(String id) {
        if (id.indexOf(':') < 0) {
            throw new IllegalArgumentException("Script enchantment id needs a namespace: " + id);
        }
        return new ScriptEnchant(id);
    }

    public String id() {
        return id;
    }

    /** 能附在什么上：物品 ID 或 {@code #物品标签}（{@code #minecraft:enchantable/weapon}、{@code #minecraft:swords}…）。 */
    public ScriptEnchant items(String... itemsOrTags) {
        items.addAll(List.of(itemsOrTags));
        return this;
    }

    /** 附魔台里能出。 */
    public ScriptEnchant inTable() {
        return tag("minecraft:in_enchanting_table").tag("minecraft:non_treasure");
    }

    /** 宝藏附魔（只从宝箱、交易来）。 */
    public ScriptEnchant treasure() {
        return tag("minecraft:treasure").tag("minecraft:tradeable");
    }

    /** 加一个原版附魔标签（{@code minecraft:curse}、{@code minecraft:exclusive_set/damage}…）。 */
    public ScriptEnchant tag(String enchantmentTag) {
        tags.add(enchantmentTag);
        return this;
    }

    /** 拿着带它的东西打出的一下（原版结算前，同 {@code LivingScript.onDeal}）。等级按主手。 */
    public ScriptEnchant onDeal(Deal f) {
        onDeal = f;
        return this;
    }

    /** 穿戴 / 拿着带它的东西挨的一下（等级取身上最高的）。 */
    public ScriptEnchant onDamaged(Damaged f) {
        onDamaged = f;
        return this;
    }

    /** 用带它的工具挖掉方块。 */
    public ScriptEnchant onMine(Mine f) {
        onMine = f;
        return this;
    }

    // ---- 用 ----

    /** 原版附魔（还没占到空位时是 null）。 */
    @Nullable
    public Holder<Enchantment> holder() {
        return DataSlots.enchantHolder(id);
    }

    public int level(ItemStack stack) {
        Holder<Enchantment> h = holder();
        return h != null ? stack.getEnchantments().getLevel(h) : 0;
    }

    /** 身上（装备和手上）最高的等级。 */
    public int level(LivingEntity entity) {
        Holder<Enchantment> h = holder();
        return h != null ? EnchantmentHelper.getEnchantmentLevel(h, entity) : 0;
    }

    /** 给这堆附上（不管能不能附）。 */
    public void apply(ItemStack stack, int level) {
        Holder<Enchantment> h = holder();
        if (h != null) {
            stack.enchant(h, level);
        }
    }

    /** 一本附魔书。 */
    public ItemStack book(int level) {
        Holder<Enchantment> h = holder();
        return h != null ? EnchantedBookItem.createForEnchantment(new EnchantmentInstance(h, level)) : new ItemStack(Items.BOOK);
    }

    /** 引擎用。 */
    public List<String> itemList() {
        return items;
    }

    public List<String> tagList() {
        return tags;
    }
}
