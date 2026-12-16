package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * NPC 阵营标记旁边的小图标。
 * <ul>
 *   <li>上方：短时事件（拾取、升级……），服务端 {@code Badges.flash} 或客户端 {@link #flash} 触发，几秒后淡出；</li>
 *   <li>下方：持续状态（饥饿、残血……），客户端脚本用 {@link #status} 登记一个判断，每帧按 NPC 已经同步的数据算。</li>
 * </ul>
 * 图标是物品或原版 GUI 精灵图（{@code hud/heart/full} 这种）。
 * <pre>{@code
 * NpcBadges.status("mymod:low_health", npc -> npc.getHealth() < npc.getMaxHealth() * 0.35F
 *         ? NpcBadges.Icon.sprite(ResourceLocation.withDefaultNamespace("hud/heart/full")) : null);
 * }</pre>
 */
public final class NpcBadges {
    /** 一个图标：物品或精灵图，二选一。 */
    public record Icon(@Nullable ItemStack item, @Nullable ResourceLocation sprite) {
        public static Icon item(ItemStack stack) {
            return new Icon(stack, null);
        }

        public static Icon sprite(ResourceLocation sprite) {
            return new Icon(null, sprite);
        }
    }

    private record Flash(Icon icon, long until, int ticks) {}

    private static final Map<String, Function<GdynNpc, Icon>> STATUS = new LinkedHashMap<>();
    private static final Map<Integer, List<Flash>> FLASHES = new HashMap<>();
    private static final int MAX_FLASHES = 3;

    private NpcBadges() {}

    /** 登记一个持续状态（同 ID 再登记就替换）。判断返回 null 表示没有这个状态。 */
    public static void status(String id, Function<GdynNpc, Icon> test) {
        STATUS.put(OWNERS.tag(id), test);
    }

    public static void removeStatus(String id) {
        STATUS.remove(id);
    }

    /** 在这个 NPC 上方闪一个图标 {@code ticks} 刻。 */
    public static void flash(int entityId, Icon icon, int ticks) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        List<Flash> list = FLASHES.computeIfAbsent(entityId, k -> new ArrayList<>());
        list.add(new Flash(icon, level.getGameTime() + ticks, ticks));
        while (list.size() > MAX_FLASHES) {
            list.remove(0);
        }
    }

    /** 引擎用：重新加载客户端脚本前清空。 */
    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        OWNERS.purge(stale, STATUS::remove);
    }

    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<String> OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();

    public static void clear() {
        OWNERS.clear();
        STATUS.clear();
        FLASHES.clear();
    }

    // ---- 引擎画 ----

    /** 在 (0, 0) 为标记中心、已经缩放好的坐标系里画：上方事件、下方状态。 */
    public static void draw(GuiGraphics g, GdynNpc npc) {
        long now = npc.level().getGameTime();
        List<Flash> flashes = FLASHES.get(npc.getId());
        if (flashes != null) {
            for (Iterator<Flash> it = flashes.iterator(); it.hasNext(); ) {
                if (it.next().until <= now) {
                    it.remove();
                }
            }
            if (flashes.isEmpty()) {
                FLASHES.remove(npc.getId());
            } else {
                int x = -(flashes.size() * 9) / 2;
                for (Flash f : flashes) {
                    float left = (f.until - now) / (float) Math.max(1, f.ticks);
                    float rise = (1 - left) * 4;   // 慢慢往上飘
                    icon(g, f.icon, x, -22 - rise, Math.min(1, left * 3));
                    x += 9;
                }
            }
        }
        if (STATUS.isEmpty()) {
            return;
        }
        List<Icon> states = new ArrayList<>(2);
        for (var test : STATUS.values()) {
            try {
                Icon i = test.apply(npc);
                if (i != null) {
                    states.add(i);
                }
            } catch (Throwable ignored) {
            }
        }
        int x = -(states.size() * 9) / 2;
        for (Icon i : states) {
            icon(g, i, x, 1, 1);
            x += 9;
        }
    }

    /** 8×8 的图标，左上角在 (x, y)。 */
    private static void icon(GuiGraphics g, Icon icon, float x, float y, float alpha) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        if (alpha < 1) {
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1, 1, 1, alpha);
        }
        if (icon.sprite() != null) {
            g.blitSprite(icon.sprite(), 0, 0, 8, 8);
        } else if (icon.item() != null) {
            g.pose().scale(0.5F, 0.5F, 1);
            g.renderItem(icon.item(), 0, 0);
        }
        if (alpha < 1) {
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1, 1, 1, 1);
        }
        g.pose().popPose();
    }
}
