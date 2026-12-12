package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.mojang.logging.LogUtils;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 原版/他模组物品与方块的 {@code @Before}/{@code @After}/{@code @Around}/{@code @Replace} 切面分发器。
 * 允许多份 {@code ItemScript}/{@code BlockScript} 按优先级叠加挂接到同一个原版物品或方块上。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class VanillaContentHooks {
    enum Op { BEFORE, AFTER, AROUND, REPLACE }

    record Hook(String id, String target, Op op, int priority, Object instance, Method method) {}

    private static final EquipmentSlot[] EQUIPMENT = EquipmentSlot.values();

    private static final class Table {
        final Map<Item, Map<String, List<Hook>>> items = new HashMap<>();
        final Map<Block, Map<String, List<Hook>>> blocks = new HashMap<>();
        final Map<Item, List<Hook>> ticking = new HashMap<>();
        final Set<String> reported = ConcurrentHashMap.newKeySet();
    }

    private static volatile Table active = new Table();
    private static Table next;

    private VanillaContentHooks() {}

    static void begin() { next = new Table(); }

    static void publish() {
        Comparator<Hook> cmp = Comparator.comparingInt(Hook::priority);
        next.items.values().forEach(m -> m.values().forEach(l -> l.sort(cmp)));
        next.blocks.values().forEach(m -> m.values().forEach(l -> l.sort(cmp)));
        next.ticking.values().forEach(l -> l.sort(cmp));
        active = next;
        next = null;
    }

    static void clear() { active = new Table(); next = null; }

    static void addItemHook(Item item, Hook hook) {
        next.items.computeIfAbsent(item, k -> new HashMap<>())
                .computeIfAbsent(hook.target(), k -> new ArrayList<>())
                .add(hook);
        if ("tick".equals(hook.target())) {
            next.ticking.computeIfAbsent(item, k -> new ArrayList<>()).add(hook);
        }
    }

    static void addBlockHook(Block block, Hook hook) {
        next.blocks.computeIfAbsent(block, k -> new HashMap<>())
                .computeIfAbsent(hook.target(), k -> new ArrayList<>())
                .add(hook);
    }

    private static void failed(Hook hook, Throwable cause) {
        if (active.reported.add(hook.id() + "/" + hook.target() + "/" + hook.method().getName())) {
            LogUtils.getLogger().error("Vanilla content hook {}#{} failed", hook.id(), hook.target(), cause);
        }
    }

    private static Object invokeHook(Hook h, Object[] args, Orig orig) throws Exception {
        Class<?>[] pts = h.method().getParameterTypes();
        if (pts.length == 0) {
            return h.method().invoke(h.instance());
        }
        Object[] call = new Object[pts.length];
        int ai = 0;
        for (int i = 0; i < pts.length; i++) {
            if (pts[i] == Orig.class) {
                call[i] = orig;
            } else if (ai < args.length) {
                call[i] = args[ai++];
            }
        }
        return h.method().invoke(h.instance(), call);
    }

    /** 执行一条钩子链：@Before → @Around/@Replace（包着原版 base）→ @After。 */
    private static Object runChain(List<Hook> hooks, Object[] args, Supplier<Object> base) {
        if (hooks == null || hooks.isEmpty()) return base.get();
        List<Hook> befores = new ArrayList<>();
        List<Hook> afters = new ArrayList<>();
        List<Hook> arounds = new ArrayList<>();
        Hook replace = null;
        for (Hook h : hooks) {
            switch (h.op()) {
                case BEFORE -> befores.add(h);
                case AFTER -> afters.add(h);
                case AROUND -> arounds.add(h);
                case REPLACE -> replace = h;
            }
        }
        for (Hook h : befores) {
            try { invokeHook(h, args, null); } catch (Throwable t) { failed(h, t); }
        }
        Hook finalReplace = replace;
        java.util.function.Function<Object[], Object> chain = finalReplace != null ? a -> {
            try { return invokeHook(finalReplace, a, null); } catch (Throwable t) { failed(finalReplace, t); return base.get(); }
        } : a -> base.get();
        for (int i = arounds.size() - 1; i >= 0; i--) {
            Hook h = arounds.get(i);
            java.util.function.Function<Object[], Object> prev = chain;
            chain = curArgs -> {
                Args wrapped = new Args(curArgs);
                Orig<Object> orig = new Orig<>() {
                    @Override public Object call() { return prev.apply(curArgs); }
                    @Override public Object call(Object... nextArgs) { return prev.apply(nextArgs); }
                    @Override public Args args() { return wrapped; }
                };
                try { return invokeHook(h, curArgs, orig); } catch (Throwable t) { failed(h, t); return prev.apply(curArgs); }
            };
        }
        Object result = chain.apply(args);
        for (Hook h : afters) {
            try { invokeHook(h, args, null); } catch (Throwable t) { failed(h, t); }
        }
        return result;
    }

    private static List<Hook> itemHooks(Item item, String target) {
        var m = active.items.get(item);
        return m == null ? null : m.get(target);
    }

    private static List<Hook> blockHooks(Block block, String target) {
        var m = active.blocks.get(block);
        return m == null ? null : m.get(target);
    }

    // ---- 物品切点：use / useOn / hit / finish / tick / tooltip ----

    @SubscribeEvent
    static void use(PlayerInteractEvent.RightClickItem e) {
        if (e.getLevel().isClientSide) return;
        List<Hook> hooks = itemHooks(e.getItemStack().getItem(), "use");
        if (hooks == null) return;
        Object out = runChain(hooks, new Object[]{e.getLevel(), e.getEntity(), e.getHand(), e.getItemStack()}, () -> InteractionResult.PASS);
        if (out instanceof InteractionResult r && r != InteractionResult.PASS) {
            e.setCancellationResult(r);
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void useBlock(PlayerInteractEvent.RightClickBlock e) {
        if (e.getLevel().isClientSide) return;
        var state = e.getLevel().getBlockState(e.getPos());
        List<Hook> bHooks = blockHooks(state.getBlock(), "use");
        if (bHooks != null) {
            Object out = runChain(bHooks, new Object[]{state, e.getLevel(), e.getPos(), e.getEntity(), e.getHitVec()}, () -> InteractionResult.PASS);
            if (out instanceof InteractionResult r && r != InteractionResult.PASS) {
                e.setCancellationResult(r);
                e.setCanceled(true);
                return;
            }
        }
        List<Hook> iHooks = itemHooks(e.getItemStack().getItem(), "useOn");
        if (iHooks != null) {
            Object out = runChain(iHooks, new Object[]{new UseOnContext(e.getEntity(), e.getHand(), e.getHitVec())}, () -> InteractionResult.PASS);
            if (out instanceof InteractionResult r && r != InteractionResult.PASS) {
                e.setCancellationResult(r);
                e.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void hit(LivingIncomingDamageEvent e) {
        if (!(e.getSource().getDirectEntity() instanceof LivingEntity attacker)
                || attacker.level().isClientSide || e.getAmount() <= 0 || e.getSource().getEntity() != attacker) return;
        ItemStack stack = attacker.getMainHandItem();
        List<Hook> hooks = itemHooks(stack.getItem(), "hit");
        if (hooks == null) return;
        boolean[] proceeded = {false};
        runChain(hooks, new Object[]{stack, e.getEntity(), attacker}, () -> { proceeded[0] = true; return null; });
        if (!proceeded[0]) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void finish(LivingEntityUseItemEvent.Finish e) {
        if (e.getEntity().level().isClientSide) return;
        List<Hook> hooks = itemHooks(e.getItem().getItem(), "finish");
        if (hooks == null) return;
        Object out = runChain(hooks, new Object[]{e.getItem(), e.getEntity().level(), e.getEntity()}, e::getResultStack);
        if (out instanceof ItemStack s) {
            e.setResultStack(s);
        }
    }

    @SubscribeEvent
    static void tooltip(ItemTooltipEvent e) {
        List<Hook> hooks = itemHooks(e.getItemStack().getItem(), "tooltip");
        if (hooks == null) return;
        runChain(hooks, new Object[]{e.getItemStack(), e.getToolTip()}, () -> null);
    }

    @SubscribeEvent
    static void tick(EntityTickEvent.Post e) {
        var ticking = active.ticking;
        if (ticking.isEmpty() || !(e.getEntity() instanceof LivingEntity holder) || holder.level().isClientSide) return;
        if (holder instanceof Player player) {
            var inv = player.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++)
                tickStack(ticking, holder, inv.getItem(i), i, i == inv.selected);
        } else {
            for (var slot : EQUIPMENT)
                tickStack(ticking, holder, holder.getItemBySlot(slot), slot.ordinal(), slot == EquipmentSlot.MAINHAND);
        }
    }

    private static void tickStack(Map<Item, List<Hook>> ticking, LivingEntity holder, ItemStack stack, int slot, boolean selected) {
        if (stack.isEmpty()) return;
        List<Hook> hooks = ticking.get(stack.getItem());
        if (hooks == null) return;
        runChain(hooks, new Object[]{stack, holder.level(), holder, slot, selected}, () -> null);
    }

    // ---- 方块切点：use / place / break ----

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void place(BlockEvent.EntityPlaceEvent e) {
        if (!(e.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) return;
        var state = e.getPlacedBlock();
        List<Hook> hooks = blockHooks(state.getBlock(), "place");
        if (hooks == null) return;
        boolean[] proceeded = {false};
        runChain(hooks, new Object[]{state, level, e.getPos()}, () -> { proceeded[0] = true; return null; });
        if (!proceeded[0]) e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void broken(BlockEvent.BreakEvent e) {
        if (!(e.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) return;
        var state = e.getState();
        List<Hook> hooks = blockHooks(state.getBlock(), "break");
        if (hooks == null) return;
        boolean[] proceeded = {false};
        runChain(hooks, new Object[]{state, level, e.getPos(), e.getPlayer()}, () -> { proceeded[0] = true; return null; });
        if (!proceeded[0]) e.setCanceled(true);
    }
}
