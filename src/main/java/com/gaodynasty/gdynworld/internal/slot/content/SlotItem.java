package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.mojang.logging.LogUtils;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;
import java.util.function.BiFunction;

/** 物品空位：名字、组件、外观按绑定的 {@link ContentSpec}，行为交给脚本的 {@link ScriptItem}（服务端）。 */
public final class SlotItem extends Item {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 名字怎么查（客户端换成脚本语言表）：语言键、后备。 */
    public static BiFunction<String, String, Component> namer = Component::translatableWithFallback;

    public final int index;
    @Nullable public String boundId;
    @Nullable public ContentSpec spec;
    private final LiveComponents live = new LiveComponents();

    SlotItem(int index) {
        super(new Item.Properties());
        this.index = index;
    }

    void bind(@Nullable String id, @Nullable ContentSpec spec) {
        this.boundId = id;
        this.spec = spec;
        live.set(spec != null ? spec.components() : DataComponentPatch.EMPTY);
    }

    @Override
    public DataComponentMap components() {
        return live;
    }

    static Component name(@Nullable String id, String kind) {
        if (id == null) {
            return Component.translatable("item.gdynworld.slot_empty");
        }
        int c = id.indexOf(':');
        return namer.apply(kind + "." + id.substring(0, c) + "." + id.substring(c + 1).replace('/', '.'), id.substring(c + 1));
    }

    @Override
    public Component getName(ItemStack stack) {
        return name(boundId, "item");
    }

    @Override
    public Component getDescription() {
        return name(boundId, "item");
    }

    @Nullable
    private ScriptItem handle() {
        return boundId != null ? ContentSlots.itemHandle(boundId) : null;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return spec != null && spec.hasUse() ? InteractionResultHolder.success(stack) : super.use(level, player, hand);
        }
        ScriptItem h = handle();
        if (h != null && h.onUse != null) {
            try {
                InteractionResult r = h.onUse.use(level, player, hand, stack);
                return new InteractionResultHolder<>(r, player.getItemInHand(hand));
            } catch (Throwable t) {
                LOGGER.error("Script item {} failed in onUse", boundId, t);
                return InteractionResultHolder.fail(stack);
            }
        }
        if (h != null && h.useDuration > 0) {
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
        return super.use(level, player, hand);
    }

    /** 供 NPC / 实体直连调用（不经过 FakePlayer）。 */
    public InteractionResult useAs(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        ScriptItem h = handle();
        if (h == null || h.onUse == null) {
            return InteractionResult.PASS;
        }
        if (ScriptItem.onCooldown(user, stack)) {
            return InteractionResult.FAIL;
        }
        try {
            return h.onUse.use(level, user, hand, stack);
        } catch (Throwable t) {
            LOGGER.error("Script item {} failed in useAs", boundId, t);
            return InteractionResult.FAIL;
        }
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (spec == null || !spec.useFirst()) return InteractionResult.PASS;
        // 点的是船上的方块时人被临时换算到了隐藏世界，工具要看的是真世界
        return context.getPlayer() instanceof net.minecraft.server.level.ServerPlayer p
                ? com.gaodynasty.gdynworld.internal.physics.space.Aboard.outside(p, () -> useOn(context)) : useOn(context);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getLevel().isClientSide) {
            return spec != null && spec.hasUse() ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }
        ScriptItem h = handle();
        if (h != null && h.onUseOn != null) {
            try {
                return h.onUseOn.use(context);
            } catch (Throwable t) {
                LOGGER.error("Script item {} failed in onUseOn", boundId, t);
                return InteractionResult.FAIL;
            }
        }
        return InteractionResult.PASS;
    }

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        ScriptItem h = handle();
        if (h != null && h.onHit != null && !attacker.level().isClientSide) {
            try {
                h.onHit.hit(stack, target, attacker);
            } catch (Throwable t) {
                LOGGER.error("Script item {} failed in onHit", boundId, t);
            }
        }
        return super.hurtEnemy(stack, target, attacker);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean selected) {
        ScriptItem h = handle();
        if (h != null && h.onTick != null && !level.isClientSide) {
            try {
                h.onTick.tick(stack, level, entity, slotId, selected);
            } catch (Throwable t) {
                LOGGER.error("Script item {} failed in onTick", boundId, t);
                h.onTick = null;   // 每刻都调的：出错就关掉，免得刷屏
            }
        }
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        ScriptItem h = handle();
        if (h != null && h.useDuration > 0) {
            return h.useDuration;
        }
        return super.getUseDuration(stack, entity);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        ScriptItem h = handle();
        if (h != null && h.useAnim != UseAnim.NONE) {
            return h.useAnim;
        }
        return super.getUseAnimation(stack);
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int timeLeft) {
        ScriptItem h = handle();
        if (h != null && h.onRelease != null && !level.isClientSide) {
            int used = Math.max(0, getUseDuration(stack, user) - timeLeft);
            try {
                h.onRelease.release(stack, level, user, used);
            } catch (Throwable t) {
                LOGGER.error("Script item {} failed in onRelease", boundId, t);
            }
            return;
        }
        super.releaseUsing(stack, level, user, timeLeft);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
        ItemStack out = super.finishUsingItem(stack, level, user);
        ScriptItem h = handle();
        if (h != null && h.onFinish != null && !level.isClientSide) {
            try {
                return h.onFinish.finish(out, level, user);
            } catch (Throwable t) {
                LOGGER.error("Script item {} failed in onFinish", boundId, t);
            }
        }
        return out;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        ScriptItem h = handle();   // 单人游戏才有（客户端没有服务端的脚本对象）
        if (h != null && h.tooltip != null) {
            try {
                h.tooltip.add(stack, lines);
            } catch (Throwable t) {
                LOGGER.error("Script item {} failed in tooltip", boundId, t);
            }
        }
    }
}
