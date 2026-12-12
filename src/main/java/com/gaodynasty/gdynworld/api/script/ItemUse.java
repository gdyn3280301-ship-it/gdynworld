package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.slot.content.SlotItem;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * NPC 用物品：拿 NPC 背包的一格、用在一个目标上，按实际结果把物品（剩下的、换成的）和副产物写回 NPC。
 * <ol>
 *   <li>先找模组 / 脚本注册的适配器（{@link #register}）：物品专用的写法；</li>
 *   <li>再用原版实体接口：吃的、药水（{@code finishUsingItem}）、方块物品（放方块）；</li>
 *   <li>都不行且允许代理时，才用一次受控的 {@code FakePlayer}：只在这一次交互里拿着这个物品，站在 NPC 的位置和朝向，
 *       结束后把它手上的、背包里的东西全部还给 NPC，假玩家本身什么都不留。</li>
 * </ol>
 * 目标和权限在用之前复核（目标还在、在交互距离内、这一块能不能改由 {@code mayInteract} 判断）。
 */
public final class ItemUse {
    /** 用在哪：一个方块的一个面、一个实体，或者对自己。 */
    public record Target(@Nullable BlockPos block, @Nullable Direction face, @Nullable Entity entity) {
        public static Target self() {
            return new Target(null, null, null);
        }

        public static Target block(BlockPos pos, Direction face) {
            return new Target(pos, face, null);
        }

        public static Target entity(Entity e) {
            return new Target(null, null, e);
        }
    }

    /** 物品专用的用法。返回 null 表示不归它管（交给下一个）。 */
    @FunctionalInterface
    public interface Adapter {
        @Nullable
        InteractionResult use(GdynNpc npc, ItemStack stack, Target target);
    }

    private record Entry(Predicate<ItemStack> matches, Adapter adapter) {}

    private static final List<Entry> ADAPTERS = new ArrayList<>();
    /** 交互距离（格）。 */
    public static final double REACH = 4.5;
    private static final GameProfile PROXY = new GameProfile(UUID.fromString("6c6f7264-6572-6100-0000-0000000000a1"), "[LordEra NPC]");

    private ItemUse() {}

    /** 注册一个物品适配器（后注册的先试）。 */
    public static synchronized void register(Predicate<ItemStack> matches, Adapter adapter) {
        ADAPTERS.add(0, new Entry(matches, adapter));
    }

    /**
     * 用背包第 {@code slot} 格的物品。{@code allowProxy}：原版实体接口用不了时，可以借一次 FakePlayer。
     * 返回原版的结果（{@code SUCCESS} / {@code CONSUME} 算用成了）。
     */
    public static InteractionResult use(GdynNpc npc, int slot, Target target, boolean allowProxy) {
        if (!(npc.level() instanceof ServerLevel level) || slot < 0 || slot >= npc.backpack().getSlots()) {
            return InteractionResult.FAIL;
        }
        ItemStack stack = npc.backpack().getStackInSlot(slot);
        if (stack.isEmpty() || !targetOk(npc, target)) {
            return InteractionResult.FAIL;
        }
        // 背包里那一格拿出来用，用完按实际结果放回去
        ItemStack using = npc.backpack().extractItem(slot, stack.getCount(), false);
        InteractionResult result = InteractionResult.PASS;
        List<ItemStack> extra = new ArrayList<>();
        try {
            for (Entry e : List.copyOf(ADAPTERS)) {
                if (e.matches().test(using)) {
                    InteractionResult r = e.adapter().use(npc, using, target);
                    if (r != null) {
                        result = r;
                        break;
                    }
                }
            }
            if (result == InteractionResult.PASS) {
                result = scriptItem(npc, level, InteractionHand.MAIN_HAND, using);
            }
            if (result == InteractionResult.PASS) {
                result = vanilla(npc, level, using, target, extra);
            }
            if (result == InteractionResult.PASS && allowProxy) {
                Proxied p = proxy(npc, level, using, target, extra);
                using = p.back();
                result = p.result();
            }
        } finally {
            give(npc, using);
            extra.forEach(s -> give(npc, s));
        }
        return result;
    }

    /** 使用 NPC 主手或副手当前装备的物品（不经过背包抽格）。 */
    public static InteractionResult useHand(GdynNpc npc, InteractionHand hand, Target target, boolean allowProxy) {
        if (!(npc.level() instanceof ServerLevel level) || !targetOk(npc, target)) {
            return InteractionResult.FAIL;
        }
        ItemStack using = npc.getItemInHand(hand);
        if (using.isEmpty()) {
            return InteractionResult.FAIL;
        }
        InteractionResult result = InteractionResult.PASS;
        List<ItemStack> extra = new ArrayList<>();
        try {
            for (Entry e : List.copyOf(ADAPTERS)) {
                if (e.matches().test(using)) {
                    InteractionResult r = e.adapter().use(npc, using, target);
                    if (r != null) {
                        result = r;
                        break;
                    }
                }
            }
            if (result == InteractionResult.PASS) {
                result = scriptItem(npc, level, hand, using);
            }
            if (result == InteractionResult.PASS) {
                result = vanilla(npc, level, using, target, extra);
            }
            if (result == InteractionResult.PASS && allowProxy) {
                Proxied p = proxy(npc, level, using, target, extra);
                if (p != null) {
                    npc.setItemInHand(hand, p.back());
                    result = p.result();
                }
            }
        } finally {
            extra.forEach(s -> give(npc, s));
        }
        return result;
    }

    /** 脚本物品直连：冷却就绪时直接以真实 NPC 调用 {@code ScriptItem.onUse}，不经过 FakePlayer。 */
    private static InteractionResult scriptItem(GdynNpc npc, ServerLevel level, InteractionHand hand, ItemStack using) {
        if (!(using.getItem() instanceof SlotItem slot) || slot.boundId == null) {
            return InteractionResult.PASS;
        }
        return slot.useAs(level, npc, hand, using);
    }

    /** 目标复核：还在、够得着、这一块能改。 */
    private static boolean targetOk(GdynNpc npc, Target t) {
        if (t.entity() != null) {
            return t.entity().isAlive() && npc.distanceToSqr(t.entity()) <= REACH * REACH;
        }
        if (t.block() != null) {
            return npc.level().isLoaded(t.block()) && npc.distanceToSqr(Vec3.atCenterOf(t.block())) <= REACH * REACH
                    && npc.level().getWorldBorder().isWithinBounds(t.block());
        }
        return true;
    }

    /** 原版实体接口：对自己吃 / 喝；方块物品放到目标面上。 */
    private static InteractionResult vanilla(GdynNpc npc, ServerLevel level, ItemStack stack, Target t, List<ItemStack> extra) {
        if (t.block() == null && t.entity() == null) {
            UseAnim anim = stack.getUseAnimation();
            if (anim == UseAnim.EAT || anim == UseAnim.DRINK) {
                ItemStack left = stack.finishUsingItem(level, npc);   // 原版：吃 / 喝的效果、声音、剩下的容器
                if (left != stack) {
                    extra.add(left.copy());
                    stack.setCount(0);
                }
                return InteractionResult.CONSUME;
            }
            return InteractionResult.PASS;
        }
        if (t.block() != null && stack.getItem() instanceof BlockItem item) {
            var hit = new BlockHitResult(Vec3.atCenterOf(t.block()), t.face() != null ? t.face() : Direction.UP, t.block(), false);
            return item.place(new BlockPlaceContext(level, null, InteractionHand.MAIN_HAND, stack, hit));
        }
        return InteractionResult.PASS;
    }

    /**
     * 一次受控的代理：FakePlayer 站在 NPC 的位置和朝向，手里只拿这一个物品，交互一次。结束后手上剩下的和它背包里多出来的
     * 全部收回来（副产物），代理的手和背包清空。返回用完的物品。
     */
    private record Proxied(ItemStack back, InteractionResult result) {}

    private static Proxied proxy(GdynNpc npc, ServerLevel level, ItemStack stack, Target t, List<ItemStack> extra) {
        FakePlayer fake = FakePlayerFactory.get(level, PROXY);
        fake.getInventory().clearContent();
        fake.moveTo(npc.getX(), npc.getY(), npc.getZ(), npc.getYRot(), npc.getXRot());
        fake.setItemInHand(InteractionHand.MAIN_HAND, stack);
        InteractionResult r = InteractionResult.PASS;
        try {
            if (t.block() != null) {
                if (!level.mayInteract(fake, t.block())) {
                    r = InteractionResult.FAIL;   // 这一块不能改（出生点保护等）
                    return null;
                }
                var hit = new BlockHitResult(Vec3.atCenterOf(t.block()), t.face() != null ? t.face() : Direction.UP, t.block(), false);
                r = fake.getItemInHand(InteractionHand.MAIN_HAND).useOn(new net.minecraft.world.item.context.UseOnContext(fake, InteractionHand.MAIN_HAND, hit));
            } else if (t.entity() instanceof LivingEntity living) {
                r = fake.getItemInHand(InteractionHand.MAIN_HAND).interactLivingEntity(fake, living, InteractionHand.MAIN_HAND);
            } else {
                r = fake.getItemInHand(InteractionHand.MAIN_HAND).use(level, fake, InteractionHand.MAIN_HAND).getResult();
            }
        } finally {
            ItemStack back = fake.getItemInHand(InteractionHand.MAIN_HAND);
            fake.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            for (int i = 0; i < fake.getInventory().getContainerSize(); i++) {
                ItemStack s = fake.getInventory().removeItemNoUpdate(i);
                if (!s.isEmpty()) {
                    extra.add(s);
                }
            }
            return new Proxied(back, r);
        }
    }

    /** 放回 NPC 背包，放不下的掉在脚下。 */
    private static void give(GdynNpc npc, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        ItemStack rest = npc.storeLoot(stack);
        if (!rest.isEmpty()) {
            npc.spawnAtLocation(rest);
        }
    }
}
