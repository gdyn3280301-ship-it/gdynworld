package core;

import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.client.ClientPlayerSkills;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientUi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * 战斗附属内置客户端脚本 lordera_combat:PlayerHud：玩家自己的技能（玩家脚本里的 {@code @Effect}）怎么显示。
 * <ul>
 *   <li>右下角当前页的技能槽：按键（短写）、名字首字、冷却从上往下盖（计时写秒数，自定义写进度）、放不了变暗；左边写第几页；</li>
 *   <li>行为树占着腿时（自动走、定身、读条）在准星下方提示，按「中止动作」键撤掉；</li>
 *   <li>侧键（默认鼠标 5）打开技能界面（界面 ID {@code player_skills}）：列出全部技能，点技能再点槽位放进去，
 *       双击技能直接放，右键槽位清空。</li>
 * </ul>
 * 核心只给数据（{@link ClientPlayerSkills}），换掉这个脚本就能整个换成自己的样式。服务端没有东西。
 */
@Script(defaultOn = false)
public class PlayerHud extends NpcScript {
    public static class Client extends ClientScript {
        static final Param<Boolean> BAR = Param.bool("bar", true).label("hud.gdynworld.param.skill_bar");

        private static final int SLOT = 22;

        @Override
        public void init() {
            ClientUi.replaceScreen("player_skills", SkillScreen::new);
        }

        @Override
        public void renderHud(GuiGraphics g, float partial) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.options.hideGui || mc.screen != null) {
                return;
            }
            if (BAR.get(this) && !ClientPlayerSkills.list().isEmpty()) {   // 右下角一页（不挡视野），左边写第几页
                int n = ClientPlayerSkills.PAGE_SIZE, first = ClientPlayerSkills.page() * n;
                int x0 = g.guiWidth() - n * SLOT - 4;
                int y = g.guiHeight() - SLOT - 4;
                for (int i = 0; i < n; i++) {
                    drawSlot(g, mc.font, x0 + i * SLOT, y, ClientPlayerSkills.slot(first + i), ClientPlayerSkills.shortLabel(ClientPlayerSkills.slotKey(i)), false);
                }
                Component pg = Component.translatable("hud.gdynworld.skill_page", ClientPlayerSkills.page() + 1, ClientPlayerSkills.PAGES,
                        ClientPlayerSkills.shortLabel(ClientPlayerSkills.pageKey()));
                g.drawString(mc.font, pg, x0 - 4 - mc.font.width(pg), y + (SLOT - 2) / 2 - 4, 0xFFBBBBBB, true);
            }
            if (ClientPlayerSkills.legsLocked() || ClientPlayerSkills.handsLocked()) {
                Component hint = Component.translatable(ClientPlayerSkills.path().isEmpty() ? "hud.gdynworld.player_busy" : "hud.gdynworld.player_moving",
                        com.gaodynasty.gdynworld.internal.client.player.PlayerSkillInput.CANCEL.getTranslatedKeyMessage());
                g.drawCenteredString(mc.font, hint, g.guiWidth() / 2, g.guiHeight() / 2 + 14, 0xFFFFD27F);
            }
        }

        /** 一个槽：20 × 20，按键短写画在槽上方居中（不超过槽宽）。 */
        static void drawSlot(GuiGraphics g, Font font, int x, int y, ClientPlayerSkills.Skill s, String key, boolean selected) {
            int w = SLOT - 2;
            g.fill(x, y, x + w, y + w, selected ? 0xCC3A5A8C : 0xAA1A1A20);
            g.renderOutline(x, y, w, w, selected ? 0xFFFFD60A : 0x66FFFFFF);
            if (s != null) {
                int color = s.color() != 0 ? 0xFF000000 | s.color() : 0xFF6FA8FF;
                g.fill(x + 2, y + 2, x + w - 2, y + 4, s.ready() ? color : (color & 0x00FFFFFF) | 0x55000000);
                String name = ClientPlayerSkills.name(s).getString();
                g.drawCenteredString(font, name.isEmpty() ? "?" : name.substring(0, 1), x + w / 2, y + 7, s.ready() ? 0xFFFFFFFF : 0xFF888888);
                if (s.left() > 0 && s.total() > 0) {
                    int h = (int) Math.ceil(w * (s.left() / (double) s.total()));
                    g.fill(x, y + w - h, x + w, y + w, 0x99000000);
                    String t = s.timed() ? String.valueOf((int) Math.ceil(s.left() / 20.0)) : (s.total() - s.left()) + "/" + s.total();
                    g.drawCenteredString(font, t, x + w / 2, y + 7, 0xFFFFD60A);
                }
            }
            if (key != null && !key.isEmpty()) {
                g.drawCenteredString(font, key, x + w / 2, y - 9, 0xFFAAAAAA);
            }
        }

        /** 侧键打开的技能界面（客户端类，放在客户端脚本里面）。 */
        public static class SkillScreen extends Screen {
            private final Screen parent;
            private String picked;
            private String lastClick;
            private long lastClickAt;
            private List<net.minecraft.util.FormattedCharSequence> tooltip;

            public SkillScreen(Screen parent) {
                super(Component.translatable("gui.gdynworld.player_skills.title"));
                this.parent = parent;
            }

            @Override
            public boolean isPauseScreen() {
                return false;
            }

            @Override
            public void onClose() {
                Minecraft.getInstance().setScreen(parent);
            }

            private int left() {
                return width / 2 - 110;
            }

            private int top() {
                return height / 2 - 110;
            }

            /** 槽区：每页一行，行距留出上方按键的位置。 */
            private static final int ROW = 32;

            private int slotsTop() {
                return top() + 176;
            }

            private int slotsLeft() {
                return width / 2 - (ClientPlayerSkills.PAGE_SIZE * SLOT) / 2 + 6;
            }

            @Override
            public void render(GuiGraphics g, int mx, int my, float partial) {
                super.render(g, mx, my, partial);
                int x = left(), y = top();
                g.fill(x - 6, y - 18, x + 226, y + 240, 0xCC101014);
                g.renderOutline(x - 6, y - 18, 232, 258, 0x66FFFFFF);
                g.drawCenteredString(font, title, width / 2, y - 12, 0xFFFFFFFF);
                List<ClientPlayerSkills.Skill> list = ClientPlayerSkills.list();
                if (list.isEmpty()) {
                    g.drawCenteredString(font, Component.translatable("gui.gdynworld.player_skills.empty"), width / 2, y + 60, 0xFF999999);
                }
                for (int i = 0; i < list.size() && i < 12; i++) {
                    ClientPlayerSkills.Skill s = list.get(i);
                    int ry = y + 4 + i * 12;
                    boolean hover = mx >= x && mx < x + 220 && my >= ry - 1 && my < ry + 11;
                    if (s.key().equals(picked)) {
                        g.fill(x, ry - 1, x + 220, ry + 11, 0x663A5A8C);
                    } else if (hover) {
                        g.fill(x, ry - 1, x + 220, ry + 11, 0x33FFFFFF);
                    }
                    int color = s.color() != 0 ? 0xFF000000 | s.color() : 0xFF6FA8FF;
                    g.fill(x + 2, ry + 2, x + 8, ry + 8, color);
                    Component name = ClientPlayerSkills.name(s);
                    g.drawString(font, font.plainSubstrByWidth(name.getString(), 150), x + 12, ry, s.ready() ? 0xFFFFFFFF : 0xFF888888, false);
                    String state = s.left() > 0 && s.total() > 0
                            ? (s.timed() ? (int) Math.ceil(s.left() / 20.0) + "s" : (s.total() - s.left()) + "/" + s.total())
                            : s.ready() ? "" : Component.translatable(s.reason()).getString();
                    state = font.plainSubstrByWidth(state, 60);
                    g.drawString(font, state, x + 218 - font.width(state), ry, 0xFFFFD60A, false);
                    if (hover) {
                        Component desc = ClientPlayerSkills.description(s);
                        tooltip = desc != null ? font.split(desc, 200) : null;
                    }
                }
                int sy = slotsTop(), sx = slotsLeft();
                g.drawCenteredString(font, Component.translatable("gui.gdynworld.player_skills.hint"), width / 2, sy - 22, 0xFF999999);
                for (int i = 0; i < ClientPlayerSkills.SLOTS; i++) {   // 每页一行，左边写页码
                    int row = i / ClientPlayerSkills.PAGE_SIZE, col = i % ClientPlayerSkills.PAGE_SIZE;
                    if (col == 0) {
                        g.drawString(font, String.valueOf(row + 1), sx - 12, sy + row * ROW + 6,
                                row == ClientPlayerSkills.page() ? 0xFFFFD60A : 0xFF777777, false);
                    }
                    drawSlot(g, font, sx + col * SLOT, sy + row * ROW, ClientPlayerSkills.slot(i),
                            ClientPlayerSkills.shortLabel(ClientPlayerSkills.slotKey(i)), false);
                }
                if (tooltip != null) {
                    g.renderTooltip(font, tooltip, mx, my);   // 最后画，盖在槽上面
                    tooltip = null;
                }
            }

            @Override
            public boolean mouseClicked(double mx, double my, int button) {
                if (com.gaodynasty.gdynworld.internal.client.player.PlayerSkillInput.MENU.matchesMouse(button)) {
                    onClose();   // 再按一下侧键关掉
                    return true;
                }
                int x = left(), y = top();
                List<ClientPlayerSkills.Skill> list = ClientPlayerSkills.list();
                for (int i = 0; i < list.size() && i < 12; i++) {
                    int ry = y + 4 + i * 12;
                    if (mx >= x && mx < x + 220 && my >= ry - 1 && my < ry + 11) {
                        String key = list.get(i).key();
                        long now = net.minecraft.Util.getMillis();
                        if (key.equals(lastClick) && now - lastClickAt < 300) {
                            onClose();
                            ClientPlayerSkills.cast(key);   // 双击：直接放
                            return true;
                        }
                        lastClick = key;
                        lastClickAt = now;
                        picked = key.equals(picked) ? null : key;
                        return true;
                    }
                }
                int sy = slotsTop(), sx = slotsLeft();
                for (int i = 0; i < ClientPlayerSkills.SLOTS; i++) {
                    int cx = sx + i % ClientPlayerSkills.PAGE_SIZE * SLOT, cy = sy + i / ClientPlayerSkills.PAGE_SIZE * ROW;
                    if (mx >= cx && mx < cx + 20 && my >= cy && my < cy + 20) {
                        if (button == 1) {
                            ClientPlayerSkills.assign(i, null);
                        } else if (picked != null) {
                            ClientPlayerSkills.assign(i, picked);
                            picked = null;
                        }
                        return true;
                    }
                }
                return super.mouseClicked(mx, my, button);
            }

            @Override
            public boolean keyPressed(int key, int scan, int mods) {
                if (com.gaodynasty.gdynworld.internal.client.player.PlayerSkillInput.MENU.matches(key, scan)) {
                    onClose();
                    return true;
                }
                return super.keyPressed(key, scan, mods);
            }

        }
    }
}
