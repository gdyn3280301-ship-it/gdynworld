package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.network.FailPayload;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 失败提示：光标旁一列红字，几秒后淡出。同样的提示连续来（比如一群人都进不去）只显示一条，后面加「×N」。
 * 不在控制界面时改用原版的快捷栏上方提示。
 */
public final class ControlToasts {
    private static final long SHOW_MILLIS = 3000;
    private static final int MAX = 4;
    private static final int FAIL_COLOR = 0xFFFF6A5F;

    private static final class Toast {
        final Component text;
        final String key;
        int count = 1;
        long at;

        Toast(Component text, String key, long at) {
            this.text = text;
            this.key = key;
            this.at = at;
        }
    }

    private static final Deque<Toast> toasts = new ArrayDeque<>();

    private ControlToasts() {}

    public static void fail(FailPayload payload) {
        Component reason = Component.translatable(payload.key(), payload.args().toArray());
        Minecraft mc = Minecraft.getInstance();
        Component who = payload.npcId() >= 0 && mc.level != null && mc.level.getEntity(payload.npcId()) != null
                ? mc.level.getEntity(payload.npcId()).getName() : null;
        Component text = who != null
                ? Component.translatable("gui." + GdynWorld.MOD_ID + ".fail.npc", who, reason)
                : Component.translatable("gui." + GdynWorld.MOD_ID + ".fail.plain", reason);
        if (!(mc.screen instanceof ControlModeScreen)) {
            if (mc.player != null) {
                mc.player.displayClientMessage(text.copy().withColor(FAIL_COLOR & 0xFFFFFF), true);
            }
            return;
        }
        long now = Util.getMillis();
        String dedupe = payload.key() + String.join("|", payload.args());
        for (Toast t : toasts) {
            if (t.key.equals(dedupe) && now - t.at < SHOW_MILLIS) {
                t.count++;
                t.at = now;
                return;
            }
        }
        toasts.addFirst(new Toast(text,
                dedupe, now));
        while (toasts.size() > MAX) {
            toasts.pollLast();
        }
    }

    /** 客户端自己就知道不成立的（比如瞄准单位却点了空地）：直接弹提示。 */
    static void local(String key, Object... args) {
        java.util.List<String> list = new java.util.ArrayList<>();
        for (Object a : args) {
            list.add(String.valueOf(a));
        }
        fail(new FailPayload(key, list, -1));
    }

    static void render(GuiGraphics g, Font font, int mouseX, int mouseY, int screenW, int screenH) {
        long now = Util.getMillis();
        toasts.removeIf(t -> now - t.at > SHOW_MILLIS);
        int y = mouseY + 24;
        for (Toast t : toasts) {
            float alpha = Math.min(1.0F, (SHOW_MILLIS - (now - t.at)) / 600.0F);
            Component line = t.count > 1 ? t.text.copy().append(" ×" + t.count) : t.text;
            int w = font.width(line) + 8;
            int x = Math.min(mouseX + 12, screenW - w - 2);
            int yy = Math.min(y, screenH - 14);
            g.pose().pushPose();
            g.pose().translate(0, 0, 420);
            UiDraw.raised(g, x, yy, w, 12, UiTheme.BODY, alpha);
            g.fill(x + 1, yy + 1, x + 3, yy + 11, UiDraw.withAlpha(FAIL_COLOR, alpha));
            g.drawString(font, line, x + 5, yy + 2, UiDraw.withAlpha(FAIL_COLOR, alpha), false);
            g.pose().popPose();
            y += 13;
        }
    }
}
