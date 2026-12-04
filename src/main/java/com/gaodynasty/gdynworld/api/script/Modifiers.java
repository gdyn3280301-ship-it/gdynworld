package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.DyeColor;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;

/**
 * NPC 的临时修饰：按原版属性的思路，<b>基础值</b>（存档的阵营、主人、权限）不动，每条修饰是一条独立记录（NPC、种类、来源、值、截止刻），
 * 有效值由基础值加上仍有效的记录算出来。
 * <ul>
 *   <li>同一 NPC、同一种类、同一来源再施加：只更新这条记录的值和截止刻（续期），较早登记的到期不会提前撤掉它；</li>
 *   <li>不同来源各自到期、各自撤销，互不覆盖；</li>
 *   <li>{@link #attribute}：数值走原版属性修饰器（每个来源一个修饰器 ID），由原版结算；</li>
 *   <li>{@link #faction}：临时阵营，只影响敌友和阵营标记，主人不变。几条同时有效时<b>最后施加的</b>生效，全部撤掉回到基础阵营；</li>
 *   <li>{@link #disobey}：临时不听令（混乱、魅惑），有一条有效就不听令，队列保留，全部撤掉后按基础权限执行。和「听令」（H）互不影响。</li>
 * </ul>
 * 临时值不存档（读档不会带着临时值）。截止刻 ≤ 0 表示直到 {@link #remove}。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Modifiers {
    private enum Kind { ATTRIBUTE, FACTION, DISOBEY }

    /** 一条修饰记录。{@code applied} 是施加的顺序号（阵营按最后施加的生效）。 */
    private static final class Rec {
        final Kind kind;
        final String source;
        Object value;
        long until;
        long applied;
        @Nullable
        Runnable undo;

        Rec(Kind kind, String source) {
            this.kind = kind;
            this.source = source;
        }
    }

    private record Expiry(long at, UUID npc, String key, ServerLevel level) {}

    /** NPC → 键（种类#来源） → 记录。 */
    private static final Map<UUID, Map<String, Rec>> RECORDS = new HashMap<>();
    private static final PriorityQueue<Expiry> EXPIRIES = new PriorityQueue<>(java.util.Comparator.comparingLong(Expiry::at));
    private static long order;

    private Modifiers() {}

    /** 临时属性修饰（原版修饰器，ID 由来源派生；同来源续期只换值和截止刻）。 */
    public static void attribute(GdynNpc npc, String source, Holder<Attribute> attribute, double amount, AttributeModifier.Operation op,
                                 int ticks) {
        var inst = npc.getAttribute(attribute);
        if (inst == null) {
            return;
        }
        ResourceLocation id = id(source + "/" + attribute.getRegisteredName());
        inst.removeModifier(id);
        inst.addTransientModifier(new AttributeModifier(id, amount, op));
        Rec r = put(npc, Kind.ATTRIBUTE, source + "#" + attribute.getRegisteredName(), amount, ticks);
        r.undo = () -> inst.removeModifier(id);
    }

    /** 临时阵营（只影响敌友和阵营标记，主人不变；{@code null} = 临时无阵营）。 */
    public static void faction(GdynNpc npc, String source, @Nullable DyeColor faction, int ticks) {
        put(npc, Kind.FACTION, source, faction, ticks);
        refresh(npc);
    }

    /** 临时不听令：玩家下不了命令（队列保留）。 */
    public static void disobey(GdynNpc npc, String source, int ticks) {
        put(npc, Kind.DISOBEY, source, Boolean.TRUE, ticks);
        refresh(npc);
    }

    /** 提前撤掉这个来源加在这个 NPC 身上的所有修饰（别的来源、基础值都留着）。 */
    public static void remove(GdynNpc npc, String source) {
        Map<String, Rec> map = RECORDS.get(npc.getUUID());
        if (map == null) {
            return;
        }
        map.values().removeIf(r -> {
            boolean hit = r.source.equals(source) || r.source.startsWith(source + "#");
            if (hit && r.undo != null) {
                r.undo.run();
            }
            return hit;
        });
        refresh(npc);
    }

    // ---- 记录和有效值 ----

    private static Rec put(GdynNpc npc, Kind kind, String source, @Nullable Object value, int ticks) {
        Map<String, Rec> map = RECORDS.computeIfAbsent(npc.getUUID(), k -> new LinkedHashMap<>());
        String key = kind + "#" + source;
        Rec r = map.computeIfAbsent(key, k -> new Rec(kind, source));
        r.value = value;
        r.applied = ++order;
        if (ticks > 0 && npc.level() instanceof ServerLevel level) {
            r.until = level.getGameTime() + ticks;
            EXPIRIES.add(new Expiry(r.until, npc.getUUID(), key, level));   // 旧的到期登记留着：到时按记录现在的截止刻判断
        } else {
            r.until = -1;
        }
        return r;
    }

    /** 按基础值和仍有效的记录算出有效值，写回 NPC（阵营、不听令）。 */
    private static void refresh(GdynNpc npc) {
        Map<String, Rec> map = RECORDS.getOrDefault(npc.getUUID(), Map.of());
        Rec faction = null;
        boolean disobey = false;
        for (Rec r : map.values()) {
            if (r.kind == Kind.FACTION && (faction == null || r.applied > faction.applied)) {
                faction = r;
            } else if (r.kind == Kind.DISOBEY) {
                disobey = true;
            }
        }
        npc.setTemporaryFaction(faction != null, faction != null ? (DyeColor) faction.value : null);
        npc.setDisobeying(disobey);
        if (map.isEmpty()) {
            RECORDS.remove(npc.getUUID());
        }
    }

    private static ResourceLocation id(String source) {
        String clean = source.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_./-]", "_");
        return ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "temp/" + clean);
    }

    @SubscribeEvent
    static void onTick(LevelTickEvent.Post event) {
        if (EXPIRIES.isEmpty() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        long now = level.getGameTime();
        while (!EXPIRIES.isEmpty() && EXPIRIES.peek().at() <= now && EXPIRIES.peek().level() == level) {
            Expiry e = EXPIRIES.poll();
            Map<String, Rec> map = RECORDS.get(e.npc());
            Rec r = map != null ? map.get(e.key()) : null;
            if (r == null || r.until != e.at()) {
                continue;   // 已经撤了，或者续期过（有更晚的登记）
            }
            map.remove(e.key());
            if (r.undo != null) {
                r.undo.run();
            }
            if (level.getEntity(e.npc()) instanceof GdynNpc npc) {
                refresh(npc);
            }
        }
    }
}
