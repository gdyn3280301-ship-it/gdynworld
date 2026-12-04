package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.faction.PlayerInfoSync;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.phys.Vec3;

/**
 * 控制模式里单位头顶的小标记，大小随镜头远近变化（和建筑标签一样）：
 * NPC 头顶一个阵营颜色的菱形；玩家头顶一块名牌，写着名字、OP 标记和阵营。
 */
public final class UnitTags {
    private static final double RANGE = 96.0;
    private static final int NO_FACTION = 0xFF8E8E93;
    private static final int OP_COLOR = 0xFFFFD60A;

    private UnitTags() {}

    /** 镜头在 {@code distance} 远处时标签的缩放；太远返回 0（不画）。 */
    public static float scale(double distance, double reference) {
        float s = (float) (reference / Math.max(distance, 1.0));
        return s < 0.18F ? 0.0F : Math.min(s, 2.5F);
    }

    static void draw(GuiGraphics g, Font font, int screenW, int screenH, float partialTick) {
        com.gaodynasty.gdynworld.internal.client.ui.UiDraw.batch(g, () -> draw0(g, font, screenW, screenH, partialTick));
    }

    static void draw0(GuiGraphics g, Font font, int screenW, int screenH, float partialTick) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        Vec3 cam = ViewProjector.cameraPosition();
        for (Entity e : level.entitiesForRendering()) {
            if (!(e instanceof GdynNpc) && !(e instanceof Player)) {
                continue;
            }
            if (e instanceof Player p && p.isSpectator()) {
                continue;
            }
            // 用这一帧插值后的位置（和实体渲染一致），标记才会紧跟着走，不会一顿一顿的。
            Vec3 anchor = e.getPosition(partialTick).add(0, e.getBbHeight() + 0.45, 0);
            double distance = anchor.distanceTo(cam);
            if (distance > RANGE) {
                continue;
            }
            float scale = scale(distance, 18.0);
            double[] screen = ViewProjector.toScreen(anchor, screenW, screenH);
            if (screen == null) {
                continue;
            }
            if (scale <= 0) {
                // 缩得太小看不清详情：有阵营的 NPC 还留一个阵营色圆点（固定的最小像素尺寸，跟着世界坐标走）
                if (e instanceof GdynNpc npc && npc.faction() != null) {
                    farMark(g, (float) screen[0], (float) screen[1], color(npc.faction()));
                }
                continue;
            }
            g.pose().pushPose();
            g.pose().translate((float) screen[0], (float) screen[1], 0.0F);
            g.pose().scale(scale, scale, 1.0F);
            if (e instanceof GdynNpc npc) {
                npcMark(g, npc.faction());
                com.gaodynasty.gdynworld.api.script.client.NpcBadges.draw(g, npc);   // 上方短时事件、下方持续状态（客户端脚本登记）
                if (npc.obeying()) {
                    obeyMark(g); // 听令：菱形上面一道军衔似的人字
                }
            } else {
                playerPlate(g, font, (Player) e);
            }
            g.pose().popPose();
        }
    }

    /** 远处的阵营圆点（半径 2 GUI 像素，带描边）。 */
    static void farMark(GuiGraphics g, float x, float y, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0.0F);   // 浮点平移：每帧平滑跟着走，不按整像素跳
        g.fill(-2, -3, 3, 4, UiTheme.OUTLINE);
        g.fill(-3, -2, 4, 3, UiTheme.OUTLINE);
        g.fill(-1, -2, 2, 3, color);
        g.fill(-2, -1, 3, 2, color);
        g.pose().popPose();
    }

    private static int color(DyeColor c) {
        return c != null ? 0xFF000000 | Factions.rgb(c) : NO_FACTION;
    }

    /** 一块编号牌：在哪（世界坐标）、这一站叠的第几块、编号、颜色、名字。 */
    private record Badge(Vec3 at, int stack, int number, int color, String label, boolean current) {}

    /**
     * 选中 NPC 的路线上，每一步一块编号牌（1 是正在做的）：左边一条这一步的颜色，编号，技能 / 交互再写名字的第一个字
     * （「3 土」「4 放」），几个技能一眼分得清谁先谁后。原地的步骤（不走路的技能、进食）没有自己的位置，
     * 叠在上一站（第一步就是 NPC 自己）的牌子上面，从下往上按顺序排成一列。
     */
    static void drawQueueNumbers(GuiGraphics g, Font font, int screenW, int screenH) {
        com.gaodynasty.gdynworld.internal.client.ui.UiDraw.batch(g, () -> drawQueueNumbers0(g, font, screenW, screenH));
    }

    static void drawQueueNumbers0(GuiGraphics g, Font font, int screenW, int screenH) {
        Vec3 cam = ViewProjector.cameraPosition();
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        for (GdynNpc npc : ControlSelection.npcs()) {
            var steps = npc.queueSteps();
            boolean busy = npc.busy();
            if (steps.size() + (busy ? 1 : 0) < 2) {
                continue; // 只有一步就不标了
            }
            java.util.List<Badge> badges = new java.util.ArrayList<>();
            Vec3 self = npc.getPosition(partial);
            Vec3 anchor = self;
            int stack = 0;
            int number = 1;
            if (busy) {
                var t = npc.taskTarget();
                anchor = t != null ? new Vec3(t.getX() + 0.5, ControlWorldMarkers.footY(t), t.getZ() + 0.5) : self;
                int c = npc.taskColor() != 0 ? npc.taskColor() : ControlWorldMarkers.colorOf(npc.activity().ordinal(), 0xFF);
                badges.add(new Badge(anchor, 0, number++, c, npc.taskLabel(), true));
                stack = 1;
            }
            for (GdynNpc.QueueStep step : steps) {
                if (step.pos() != null) {
                    anchor = new Vec3(step.pos().getX() + 0.5, ControlWorldMarkers.footY(step.pos()), step.pos().getZ() + 0.5);
                    stack = 0;
                }
                int c = (step.color() & 0xFF000000) != 0 ? step.color() : ControlWorldMarkers.colorOf(step.color(), 0xFF);
                badges.add(new Badge(anchor, stack++, number++, c, step.label(), false));
            }
            for (Badge b : badges) {
                Vec3 p = b.at.add(0, 0.6, 0);
                float scale = scale(p.distanceTo(cam), 16.0);
                double[] s = scale > 0 ? ViewProjector.toScreen(p, screenW, screenH) : null;
                if (s != null) {
                    badge(g, font, s, scale, b);
                }
            }
        }
    }

    private static void badge(GuiGraphics g, Font font, double[] s, float scale, Badge b) {
        String text = String.valueOf(b.number);
        if (!b.label.isEmpty()) {
            String name = Component.translatable(b.label).getString();
            if (!name.isEmpty()) {
                text += " " + new String(Character.toChars(name.codePointAt(0)));
            }
        }
        g.pose().pushPose();
        g.pose().translate((float) s[0], (float) s[1] - b.stack * 11 * scale, 0.0F);
        g.pose().scale(scale, scale, 1.0F);
        int w = font.width(text) + 6;
        int x0 = -w / 2, x1 = w - w / 2;
        g.fill(x0, -5, x1, 5, b.current ? 0xE0202028 : 0xC0101014);
        g.fill(x0, -5, x0 + 2, 5, 0xFF000000 | (b.color & 0xFFFFFF)); // 这一步的颜色
        if (b.current) {
            g.fill(x0, 4, x1, 5, 0xFFFFFFFF); // 正在做的：下面一道白线
        }
        g.drawString(font, text, x0 + 4, -4, b.current ? 0xFFFFFFFF : 0xFFC8C8D0, false);
        g.pose().popPose();
    }

    /** 听令的标记：菱形上方一个人字（V 倒过来），金色。 */
    private static void obeyMark(GuiGraphics g) {
        for (int i = 0; i < 4; i++) {
            g.fill(-i - 1, -12 + i, -i + 1, -10 + i, UiTheme.OUTLINE);
            g.fill(i, -12 + i, i + 2, -10 + i, UiTheme.OUTLINE);
        }
        for (int i = 0; i < 3; i++) {
            g.fill(-i, -12 + i, -i + 1, -11 + i, OP_COLOR);
            g.fill(i, -12 + i, i + 1, -11 + i, OP_COLOR);
        }
    }

    /** 阵营颜色的小菱形（黑边）。 */
    static void npcMark(GuiGraphics g, DyeColor faction) {
        int c = color(faction);
        for (int i = 0; i < 4; i++) {
            g.fill(-i - 1, -8 + i, i + 2, -7 + i, UiTheme.OUTLINE);
            g.fill(-i - 1, -1 - i, i + 2, -i, UiTheme.OUTLINE);
        }
        for (int i = 0; i < 3; i++) {
            g.fill(-i, -7 + i, i + 1, -6 + i, c);
            g.fill(-i, -2 - i, i + 1, -1 - i, c);
        }
        g.fill(-3, -4, 4, -3, c);
    }

    /** 名牌：左边一条阵营颜色，名字，OP 的话后面一个黄色「OP」，下一行阵营名。 */
    private static void playerPlate(GuiGraphics g, Font font, Player p) {
        DyeColor faction = PlayerInfoSync.factionOf(p.getUUID());
        boolean op = PlayerInfoSync.isOp(p.getUUID());
        Component name = p.getName();
        Component opTag = Component.translatable("gui." + GdynWorld.MOD_ID + ".player.op");
        Component factionName = faction != null ? Factions.name(faction)
                : Component.translatable("gui." + GdynWorld.MOD_ID + ".player.no_faction");
        int line1 = font.width(name) + (op ? font.width(opTag) + 4 : 0);
        int w = Math.max(line1, font.width(factionName)) + 10;
        int h = 22;
        int x = -w / 2, y = -h;
        UiDraw.raised(g, x, y, w, h, UiTheme.BODY, 0.92F);
        g.fill(x + 1, y + 1, x + 3, y + h - 1, color(faction));
        g.drawString(font, name, x + 6, y + 3, UiTheme.TEXT, false);
        if (op) {
            g.drawString(font, opTag, x + 6 + font.width(name) + 4, y + 3, OP_COLOR, false);
        }
        g.drawString(font, factionName, x + 6, y + 12, faction != null ? color(faction) : UiTheme.TEXT_SUBTLE, false);
    }

    /** 视角里离得太近会挡住的，不用管：只是标签。这里给外面判断敌友用。 */
    public static boolean isEnemyNpc(GdynNpc npc) {
        var me = Minecraft.getInstance().player;
        if (me == null) {
            return false;
        }
        DyeColor mine = PlayerInfoSync.factionOf(me.getUUID());
        return npc.faction() != null && mine != null && npc.faction() != mine;
    }

    static float clamp01(float v) {
        return Mth.clamp(v, 0.0F, 1.0F);
    }
}
