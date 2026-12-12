package core;

import com.gaodynasty.gdynworld.api.script.Hud;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientCamera;
import com.gaodynasty.gdynworld.api.script.client.ClientEnv;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientMusic;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.HudDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 核心内置客户端脚本 core:BasicHud：所有「表现事件」的默认画法。服务端脚本用 {@link Hud} / {@link ScriptEvents} 发，这里接住画出来；
 * 关掉它（客户端脚本管理）就什么都不画，附属可以换成自己的。内核不画这些。
 * <ul>
 *   <li>头顶对话气泡（{@code Gdyn.say}）：半透明圆角小泡，距离淡出；可选同时进聊天栏。</li>
 *   <li>头顶生命条：满血且最近没挨打就不显示；挨打或准星指着时淡入，扣掉的那段先白色再慢慢追上。</li>
 *   <li>飘字：生命变化自动飘数字（扣血白、回血绿 +N 并冒小爱心）；服务端 {@code Hud.popup} 飘词条（暴击、冰火湮灭！）。</li>
 *   <li>读条（{@code Hud.cast}）、表情（{@code Hud.emote}）、点名准星（{@code Hud.mark}）、横幅字幕（{@code Hud.banner}）。</li>
 *   <li>镜头（{@code Hud.fov / hitstop / shake}，按离事件点的距离衰减）、区域氛围（{@code Hud.env}）、背景音乐（{@code Hud.music}）。</li>
 * </ul>
 * 服务端这边没有东西（不挂到 NPC 上）。
 */
@Script(defaultOn = false)
public class BasicHud extends NpcScript {
    public static class Client extends ClientScript {
        static final Param<Boolean> BUBBLES = Param.bool("bubbles", true).label("hud.gdynworld.param.bubbles");
        static final Param<Boolean> CHAT = Param.bool("chat", false).label("hud.gdynworld.param.chat");
        static final Param<Boolean> BARS = Param.bool("bars", true).label("hud.gdynworld.param.bars");
        static final Param<Boolean> NUMBERS = Param.bool("numbers", true).label("hud.gdynworld.param.numbers");
        static final Param<Boolean> CAMERA = Param.bool("camera", true).label("hud.gdynworld.param.camera");

        private static final double RANGE = 32;
        private static final long BUBBLE_MS = 4500, BAR_MS = 4000;

        private record Bubble(Component text, long start) {}

        private static final class Bar {
            float health, trail, max;
            long changed, trailHold;
        }

        private record Popup(int entity, Vec3 pos, Component text, int color, float scale, long start, float drift) {}

        private record Cast(Component label, long start, long millis) {}

        private record Emote(String icon, long start, long millis) {}

        private record Mark(int color, long start, long millis) {}

        private record Banner(Component title, Component subtitle, int color, long start, long millis) {}

        private record Zone(String id, Vec3 center, double radius, ClientEnv.Look look, long start, long until) {}

        private final Map<Integer, Bubble> bubbles = new HashMap<>();
        private final Map<Integer, Bar> bars = new HashMap<>();
        private final List<Popup> popups = new ArrayList<>();
        private final Map<Integer, Cast> casts = new HashMap<>();
        private final Map<Integer, Emote> emotes = new HashMap<>();
        private final Map<Integer, Mark> marks = new HashMap<>();
        private final Map<String, Zone> zones = new HashMap<>();
        private Banner banner;
        private int seed;

        private static long now() {
            return net.minecraft.Util.getMillis();
        }

        @Override
        public void init() {
            bubbles.clear();
            bars.clear();
            popups.clear();
            casts.clear();
            emotes.clear();
            marks.clear();
            zones.clear();
            banner = null;
            ClientEvents.on(ScriptEvents.SAY, e -> {
                Entity who = e.entity("npc", level());
                if (who == null) {
                    return;
                }
                Component text = e.text("text");
                if (BUBBLES.get(this)) {
                    bubbles.put(who.getId(), new Bubble(text, now()));
                }
                if (CHAT.get(this) && Minecraft.getInstance().player != null) {
                    Minecraft.getInstance().player.displayClientMessage(Component.empty().append(who.getDisplayName()).append(": ").append(text), false);
                }
            });
            ClientEvents.on(Hud.POPUP, e -> {
                Entity who = e.entity("entity", level());
                if (who != null) {
                    popup(who, e.text("text"), e.integer("color"), (float) e.numOr("scale", 1));
                }
            });
            ClientEvents.on(Hud.CAST, e -> {
                Entity who = e.entity("entity", level());
                if (who != null) {
                    int ticks = e.integer("ticks");
                    if (ticks <= 0) {
                        casts.remove(who.getId());
                    } else {
                        casts.put(who.getId(), new Cast(e.text("text"), now(), ticks * 50L));
                    }
                }
            });
            ClientEvents.on(Hud.EMOTE, e -> {
                Entity who = e.entity("entity", level());
                if (who != null) {
                    emotes.put(who.getId(), new Emote(e.str("icon"), now(), Math.max(10, e.integer("ticks")) * 50L));
                }
            });
            ClientEvents.on(Hud.MARK, e -> {
                Entity who = e.entity("entity", level());
                if (who != null) {
                    marks.put(who.getId(), new Mark(0xFF000000 | e.integer("color"), now(), Math.max(10, e.integer("ticks")) * 50L));
                }
            });
            ClientEvents.on(Hud.BANNER, e -> banner = new Banner(e.text("title"), e.text("subtitle"), e.integer("color"), now(),
                    (long) (e.numOr("seconds", 3) * 1000)));
            ClientEvents.on(Hud.FOV, e -> {
                if (CAMERA.get(this)) {
                    ClientCamera.fovPulse(e.num("amount") * falloff(e), e.numOr("seconds", 0.4));
                }
            });
            ClientEvents.on(Hud.SHAKE, e -> {
                if (CAMERA.get(this)) {
                    ClientCamera.shake(e.num("degrees") * falloff(e), e.numOr("seconds", 0.3));
                }
            });
            ClientEvents.on(Hud.HITSTOP, e -> {
                if (CAMERA.get(this)) {
                    ClientCamera.hitstop(e.integer("millis"));
                }
            });
            ClientEvents.on(Hud.ENV, e -> {
                String id = e.str("id");
                if (e.bool("clear")) {
                    Zone z = zones.get(id);
                    if (z != null) {
                        zones.put(id, new Zone(id, z.center, z.radius, z.look, z.start, Math.min(z.until, now() + 1000)));   // 1 秒淡出
                    }
                    return;
                }
                ClientEnv.Look look = ClientEnv.Look.of().fog(e.integer("fog")).sky(e.integer("sky"));
                if (e.num("far") > 0) {
                    look.fogRange(Math.max(0, e.num("near")), e.num("far"));
                }
                double seconds = e.num("seconds");
                Vec3 c = e.vec("center");
                zones.put(id, new Zone(id, c == null ? Vec3.ZERO : c, e.num("radius"), look, now(),
                        seconds > 0 ? now() + (long) (seconds * 1000) : Long.MAX_VALUE));
            });
            ClientEvents.on(Hud.MUSIC, e -> {
                String id = e.str("id");
                if (id.isEmpty()) {
                    ClientMusic.stop(e.integer("fade"));
                } else {
                    ClientMusic.play(id, (float) e.numOr("volume", 1), e.integer("fade"));
                }
            });
        }

        private static net.minecraft.world.level.Level level() {
            return Minecraft.getInstance().level;
        }

        /** 离事件点越远越弱（没带位置的不衰减）。 */
        private static double falloff(ScriptEvents.Data e) {
            Vec3 p = e.vec("pos");
            var player = Minecraft.getInstance().player;
            if (p == null || player == null) {
                return 1;
            }
            double r = Math.max(1, e.numOr("radius", 16));
            return Math.max(0, 1 - player.position().distanceTo(p) / r);
        }

        private void popup(Entity who, Component text, int rgb, float scale) {
            if (popups.size() < 96) {
                seed++;
                float drift = ((seed * 7919) % 200 - 100) / 100F;
                popups.add(new Popup(who.getId(), who.position().add(0, who.getBbHeight() + 0.3, 0), text, rgb, scale, now(), drift));
            }
        }

        // ---- 每刻：生命变化（附近的活体，按空间查，不扫全部实体）、区域氛围 ----

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null) {
                return;
            }
            long now = now();
            Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
            java.util.Set<Integer> seen = new java.util.HashSet<>();
            for (LivingEntity e : mc.level.getEntitiesOfClass(LivingEntity.class, new AABB(cam, cam).inflate(RANGE), LivingEntity::isAlive)) {
                if (e == mc.player) {
                    continue;
                }
                seen.add(e.getId());
                Bar b = bars.get(e.getId());
                float h = e.getHealth(), max = e.getMaxHealth();
                if (b == null) {
                    b = new Bar();
                    b.health = b.trail = h;
                    b.max = max;
                    bars.put(e.getId(), b);
                    continue;
                }
                float delta = h - b.health;
                if (Math.abs(delta) >= 0.5F) {
                    if (delta < 0) {
                        b.trail = Math.max(b.trail, b.health);
                        b.trailHold = now + 400;
                        if (NUMBERS.get(this)) {
                            popup(e, Component.literal(fmt(-delta)), 0xFFFFFF, 1);
                        }
                    } else {
                        b.trail = h;
                        if (NUMBERS.get(this) && delta >= 1) {
                            popup(e, Component.literal("+" + fmt(delta)), 0x5BE37D, 1);
                            emotes.put(e.getId(), new Emote("heart", now, 900));
                        }
                    }
                    b.changed = now;
                }
                b.health = h;
                b.max = max;
            }
            bars.keySet().retainAll(seen);
            // 区域氛围：按离中心的距离（边上 20% 渐变）和开始 / 结束 1 秒的淡入淡出算强度
            for (Iterator<Zone> it = zones.values().iterator(); it.hasNext(); ) {
                Zone z = it.next();
                if (now >= z.until) {
                    ClientEnv.clear(z.id);
                    it.remove();
                    continue;
                }
                double d = mc.player.position().distanceTo(z.center);
                double edge = Math.max(1, z.radius * 0.2);
                double s = Math.clamp((z.radius - d) / edge, 0, 1);
                s *= Math.min(1, (now - z.start) / 1000.0) * Math.min(1, (z.until - now) / 1000.0);
                ClientEnv.set(z.id, z.look, s);
            }
        }

        private static String fmt(float v) {
            return v >= 10 || Math.abs(v - Math.round(v)) < 0.05 ? String.valueOf(Math.round(v)) : String.format("%.1f", v);
        }

        // ---- 画 ----

        @Override
        public void renderHud(GuiGraphics g, float partial) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) {
                return;
            }
            long now = now();
            Font font = mc.font;
            Entity aimed = mc.crosshairPickEntity;
            // 生命条、读条、表情、点名：都在头顶
            java.util.Set<Integer> heads = new java.util.HashSet<>(bars.keySet());
            heads.addAll(casts.keySet());
            heads.addAll(emotes.keySet());
            heads.addAll(marks.keySet());
            heads.addAll(bubbles.keySet());
            for (int id : heads) {
                Entity e = mc.level.getEntity(id);
                if (e == null) {
                    bubbles.remove(id);
                    casts.remove(id);
                    emotes.remove(id);
                    marks.remove(id);
                    continue;
                }
                HudDraw.Anchor a = HudDraw.above(e, partial, 0.35, RANGE);
                if (a == null) {
                    continue;
                }
                float y = a.y();
                Bar b = bars.get(id);
                if (BARS.get(this) && b != null && b.max > 0) {
                    boolean show = e == aimed || now - b.changed < BAR_MS || b.health < b.max && casts.containsKey(id);
                    float alpha = e == aimed ? 1 : (float) Math.clamp((BAR_MS - (now - b.changed)) / 600.0, 0, 1);
                    if (b.trail > b.health && now > b.trailHold) {
                        b.trail = Math.max(b.health, b.trail - b.max * 0.012F);   // 白条慢慢追上
                    }
                    if (show && alpha > 0.02F) {
                        alpha *= a.alpha();
                        float w = 28 * a.scale(), x = a.x() - w / 2;
                        float frac = b.health / b.max;
                        int color = frac > 0.5F ? 0xFF4CD964 : frac > 0.25F ? 0xFFFFCC00 : 0xFFFF3B30;
                        HudDraw.bar(g, x, y, w, 2, frac, color, alpha);
                        HudDraw.segment(g, x, y, w, 2, frac, b.trail / b.max, 0xFFFFFFFF, alpha * 0.9F);
                        y -= 4;
                    }
                }
                Cast c = casts.get(id);
                if (c != null) {
                    float t = (now - c.start) / (float) c.millis;
                    if (t >= 1) {
                        casts.remove(id);
                    } else {
                        float w = 40 * a.scale(), x = a.x() - w / 2;
                        HudDraw.bar(g, x, a.y() + 5, w, 2, t, 0xFFFFB340, a.alpha());
                        HudDraw.text(g, c.label, a.x(), a.y() + 9, 0xFFD27F, a.alpha(), 0.6F * a.scale());
                    }
                }
                Bubble bubble = bubbles.get(id);
                if (bubble != null) {
                    long age = now - bubble.start;
                    if (age > BUBBLE_MS) {
                        bubbles.remove(id);
                    } else {
                        float alpha = a.alpha() * (age > BUBBLE_MS - 600 ? (BUBBLE_MS - age) / 600F : Math.min(1, age / 150F));
                        y = bubble(g, font, bubble.text, a.x(), y - 2, alpha, a.scale()) - 2;
                    }
                }
                Emote em = emotes.get(id);
                if (em != null) {
                    float t = (now - em.start) / (float) em.millis;
                    if (t >= 1) {
                        emotes.remove(id);
                    } else {
                        float pop = t < 0.15F ? t / 0.15F : 1;
                        emote(g, em.icon, a.x(), y - 10 - (1 - pop) * 4, Math.min(1, (1 - t) * 4) * a.alpha(), a.scale() * (0.7F + 0.3F * pop));
                        y -= 12;
                    }
                }
                Mark m = marks.get(id);
                if (m != null) {
                    float t = (now - m.start) / (float) m.millis;
                    if (t >= 1) {
                        marks.remove(id);
                    } else {
                        float pulse = 0.6F + 0.4F * (float) Math.sin(now * 0.02);
                        crosshair(g, a.x(), y - 10, 6 * a.scale() * (1.4F - 0.4F * Math.min(1, t * 5)), m.color, pulse * a.alpha());
                    }
                }
            }
            // 飘字：先往上弹再落一点，横向散开
            for (Iterator<Popup> it = popups.iterator(); it.hasNext(); ) {
                Popup p = it.next();
                float t = (now - p.start) / 1000F;
                if (t >= 1) {
                    it.remove();
                    continue;
                }
                Vec3 at = p.pos.add(p.drift * t * 0.6, 1.4 * t - 1.2 * t * t, 0);
                HudDraw.Anchor a = HudDraw.at(at, RANGE);
                if (a != null) {
                    float pop = t < 0.1F ? 1 + (0.1F - t) * 6 : 1;
                    HudDraw.text(g, p.text, a.x(), a.y(), p.color, a.alpha() * Math.min(1, (1 - t) * 3), a.scale() * p.scale * pop);
                }
            }
            // 横幅
            if (banner != null) {
                float t = (now - banner.start) / (float) banner.millis;
                if (t >= 1) {
                    banner = null;
                } else {
                    float alpha = Math.min(1, Math.min(t * 6, (1 - t) * 4));
                    int w = g.guiWidth();
                    int top = g.guiHeight() / 5;
                    g.fill(0, top - 6, w, top + 30, HudDraw.fade(0x99000000, alpha));
                    HudDraw.text(g, banner.title, w / 2F, top, banner.color, alpha, 2);
                    HudDraw.text(g, banner.subtitle, w / 2F, top + 19, 0xCCCCCC, alpha, 1);
                }
            }
        }

        /** 气泡：最多 3 行，底边在 {@code bottom}；返回顶边。 */
        private static float bubble(GuiGraphics g, Font font, Component text, float cx, float bottom, float alpha, float scale) {
            if (alpha <= 0.02F) {
                return bottom;
            }
            List<FormattedCharSequence> lines = font.split(text, 110);
            if (lines.size() > 3) {
                lines = lines.subList(0, 3);
            }
            int w = 0;
            for (var l : lines) {
                w = Math.max(w, font.width(l));
            }
            int h = lines.size() * 9;
            g.pose().pushPose();
            g.pose().translate(cx, bottom, 0);
            g.pose().scale(scale * 0.8F, scale * 0.8F, 1);
            int x0 = -w / 2 - 4, x1 = w / 2 + 4, y0 = -h - 7, y1 = -3;
            HudDraw.box(g, x0, y0, x1, y1, HudDraw.fade(0xCC101014, alpha));
            g.fill(-2, y1, 2, y1 + 1, HudDraw.fade(0xCC101014, alpha));   // 小尾巴
            g.fill(-1, y1 + 1, 1, y1 + 2, HudDraw.fade(0xCC101014, alpha));
            for (int i = 0; i < lines.size(); i++) {
                g.drawString(font, lines.get(i), -font.width(lines.get(i)) / 2, y0 + 3 + i * 9, HudDraw.fade(0xFFFFFFFF, alpha), false);
            }
            g.pose().popPose();
            return bottom + (y0 - 1) * scale * 0.8F;
        }

        private static void emote(GuiGraphics g, String icon, float x, float y, float alpha, float scale) {
            if (alpha <= 0.02F) {
                return;
            }
            String glyph = switch (icon) {
                case "alert" -> "!";
                case "question" -> "?";
                case "sleep" -> "Zzz";
                case "sweat" -> "…";
                default -> null;
            };
            int color = switch (icon) {
                case "alert" -> 0xFFD60A;
                case "sleep" -> 0x9AD0FF;
                case "sweat" -> 0x7FDBFF;
                default -> 0xFFFFFF;
            };
            if (glyph != null) {
                g.pose().pushPose();
                g.pose().translate(x, y, 0);
                g.pose().scale(scale, scale, 1);
                Font font = Minecraft.getInstance().font;
                int w = font.width(glyph);
                HudDraw.box(g, -w / 2 - 3, -2, w / 2 + 3, 9, HudDraw.fade(0xCC101014, alpha));
                g.drawString(font, glyph, -w / 2, 0, HudDraw.fade(0xFF000000 | color, alpha), false);
                g.pose().popPose();
                return;
            }
            g.pose().pushPose();
            g.pose().translate(x - 4 * scale, y, 0);
            g.pose().scale(scale, scale, 1);
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1, 1, 1, alpha);
            ResourceLocation rl = ResourceLocation.tryParse(icon.equals("heart") ? "minecraft:hud/heart/full" : icon);
            if (rl != null && BuiltInRegistries.ITEM.containsKey(rl)) {
                g.pose().scale(0.5F, 0.5F, 1);
                g.renderItem(new ItemStack(BuiltInRegistries.ITEM.get(rl)), 0, 0);
            } else if (rl != null) {
                g.blitSprite(rl, 0, 0, 8, 8);
            }
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1, 1, 1, 1);
            g.pose().popPose();
        }

        /** 点名准星：四个角。 */
        private static void crosshair(GuiGraphics g, float cx, float cy, float r, int argb, float alpha) {
            int c = HudDraw.fade(argb, alpha);
            int x = Math.round(cx), y = Math.round(cy), s = Math.max(3, Math.round(r));
            int l = Math.max(2, s / 2);
            g.fill(x - s, y - s, x - s + l, y - s + 1, c);
            g.fill(x - s, y - s, x - s + 1, y - s + l, c);
            g.fill(x + s - l, y - s, x + s, y - s + 1, c);
            g.fill(x + s - 1, y - s, x + s, y - s + l, c);
            g.fill(x - s, y + s - 1, x - s + l, y + s, c);
            g.fill(x - s, y + s - l, x - s + 1, y + s, c);
            g.fill(x + s - l, y + s - 1, x + s, y + s, c);
            g.fill(x + s - 1, y + s - l, x + s, y + s, c);
            g.fill(x - 1, y - 1, x + 1, y + 1, c);
        }
    }
}
