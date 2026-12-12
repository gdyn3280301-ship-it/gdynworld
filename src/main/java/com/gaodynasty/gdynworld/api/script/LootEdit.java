package com.gaodynasty.gdynworld.api.script;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

/**
 * 一次掉落（{@code RuleScript.loot}）：怪物死亡、开箱子、挖方块、钓鱼、考古……原版和模组的战利品表算完以后交给规则脚本改。
 * 每次掉落都调，改了马上生效，不用重载数据包。
 * <pre>{@code
 * @Override public void loot(LootEdit l) {
 *     if (l.is("minecraft:entities/zombie") && l.killer() instanceof Player) l.add(new ItemStack(Items.EMERALD));
 *     if (l.table().getPath().startsWith("chests/")) l.remove(Items.ROTTEN_FLESH);
 *     l.replace(Items.IRON_INGOT, new ItemStack(Items.GOLD_INGOT));
 * }
 * }</pre>
 */
public final class LootEdit {
    private final ObjectArrayList<ItemStack> items;
    private final LootContext context;

    /** 引擎用。 */
    public LootEdit(ObjectArrayList<ItemStack> items, LootContext context) {
        this.items = items;
        this.context = context;
    }

    /** 战利品表 ID（{@code minecraft:entities/zombie}、{@code minecraft:chests/simple_dungeon}、{@code minecraft:blocks/stone}……）。 */
    public ResourceLocation table() {
        return context.getQueriedLootTableId();
    }

    public boolean is(String tableId) {
        return table().toString().equals(tableId);
    }

    /** 现在要掉的东西（可以直接改）。 */
    public List<ItemStack> items() {
        return items;
    }

    public void add(ItemStack stack) {
        items.add(stack);
    }

    public void remove(ItemLike item) {
        items.removeIf(s -> s.is(item.asItem()));
    }

    public void removeIf(Predicate<ItemStack> which) {
        items.removeIf(which);
    }

    /** 把某种物品换成另一种（数量照原来的）。 */
    public void replace(ItemLike from, ItemStack to) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).is(from.asItem())) {
                items.set(i, to.copyWithCount(items.get(i).getCount()));
            }
        }
    }

    /** 掉落的那个实体（被杀的怪、被钓上来的……），没有是 null。 */
    @Nullable
    public Entity entity() {
        return context.getParamOrNull(LootContextParams.THIS_ENTITY);
    }

    /** 击杀者（直接动手的），没有是 null。 */
    @Nullable
    public Entity killer() {
        return context.getParamOrNull(LootContextParams.ATTACKING_ENTITY);
    }

    /** 最后伤到它的玩家，没有是 null。 */
    @Nullable
    public Player player() {
        return context.getParamOrNull(LootContextParams.LAST_DAMAGE_PLAYER);
    }

    /** 挖的方块（方块掉落时），没有是 null。 */
    @Nullable
    public BlockState block() {
        return context.getParamOrNull(LootContextParams.BLOCK_STATE);
    }

    /** 用的工具（挖方块、钓鱼），没有是空物品。 */
    public ItemStack tool() {
        ItemStack t = context.getParamOrNull(LootContextParams.TOOL);
        return t != null ? t : ItemStack.EMPTY;
    }

    @Nullable
    public Vec3 origin() {
        return context.getParamOrNull(LootContextParams.ORIGIN);
    }

    public ServerLevel level() {
        return context.getLevel();
    }

    /** 原版战利品上下文（要别的参数时用）。 */
    public LootContext context() {
        return context;
    }
}
