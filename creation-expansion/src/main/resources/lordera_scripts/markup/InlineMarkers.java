package creation;

import com.gaodynasty.gdynworld.api.render.InlineText;
import com.gaodynasty.gdynworld.api.render.InlineText.Canvas;
import com.gaodynasty.gdynworld.api.render.InlineText.Tag;
import com.gaodynasty.gdynworld.api.render.InlineText.Widget;
import com.gaodynasty.gdynworld.api.render.Look;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 常用的内联标记。核心只有解析器，这里每一条都是普通规则，别的脚本照着写就能加自己的，
 * 同名的后登记的生效。
 */
@Script(defaultOn = true)
public final class InlineMarkers extends RuleScript {

    /** 字的样子：b i u s color size grad rainbow wave。 */
    public static final class Styles extends ClientScript {
        private final InlineText.Scope tags = new InlineText.Scope();

        @Override public void init() {
            tags.pair("b", (tag, look) -> look.bold(true));
            tags.pair("i", (tag, look) -> look.italic(true));
            tags.pair("u", (tag, look) -> look.underline(true));
            tags.pair("s", (tag, look) -> look.strike(true));
            // [color:red]  [color:#6C9EF8]
            tags.pair("color", (tag, look) -> {
                Integer c = Tag.color(tag.value());
                return c == null ? null : look.color(c);
            });
            // [size:1.5]
            tags.pair("size", (tag, look) -> look.scale(Float.parseFloat(tag.value())));
            // [grad:#FF6B6B to=#FFD93D]
            tags.pair("grad", (tag, look) -> {
                Integer from = Tag.color(tag.value()), to = Tag.color(tag.get("to", ""));
                if (from == null || to == null) return null;
                return look.paint(g -> g.color = g.color & 0xFF000000 | mix(from, to, g.count < 2 ? 0 : g.index / (g.count - 1f)));
            });
            tags.pair("rainbow", (tag, look) -> look.paint(g ->
                    g.color = g.color & 0xFF000000 | (dark(g.color)
                    ? readable(java.awt.Color.HSBtoRGB(g.index * 0.05f - g.seconds * 0.3f, 0.85f, 0.9f)) : java.awt.Color.HSBtoRGB(g.index * 0.05f - g.seconds * 0.3f, 0.55f, 1f)) & 0xFFFFFF));
            // [wave]  [wave:2] 幅度，像素
            tags.pair("wave", (tag, look) -> {
                float height = tag.value().isEmpty() ? 1.5f : Float.parseFloat(tag.value());
                Look.Paint outer = look.paint();
                return look.paint(g -> {
                    if (outer != null) outer.at(g);
                    g.dy += (float) Math.sin(g.seconds * 5 - g.index * 0.6f) * height;
                });
            });
        }

        private static int mix(int a, int b, float t) {
            int out = 0;
            for (int s = 0; s < 24; s += 8) out |= Math.round((a >> s & 255) + ((b >> s & 255) - (a >> s & 255)) * t) << s;
            return out;
        }

        private static float light(int c) { return ((c >> 16 & 255) * 0.3f + (c >> 8 & 255) * 0.59f + (c & 255) * 0.11f) / 255f; }

        /** 字是深色的，底就是浅色的。 */
        private static boolean dark(int text) { return light(text) < 0.45f; }

        /** 浅底上黄、青太亮看不清，压到差不多一样暗。 */
        private static int readable(int c) {
            float k = Math.min(1f, 0.38f / Math.max(0.01f, light(c)));
            return Math.round((c >> 16 & 255) * k) << 16 | Math.round((c >> 8 & 255) * k) << 8 | Math.round((c & 255) * k);
        }
    }

    /** 能点、能停的：button link copy tip key。 */
    public static final class Actions extends ClientScript {
        private static final Look.Box BUTTON = new Look.Box(0x336C9EF8, 0x666C9EF8, 0x596C9EF8, 4f, 5f);
        private static final Look.Box KEY = new Look.Box(0x26FFFFFF, 0x26FFFFFF, 0x33FFFFFF, 3f, 4f);
        private final InlineText.Scope tags = new InlineText.Scope();

        @Override public void init() {
            // [button:shop.buy id=3 tip="…"]买[/button]，点了找名叫 shop.buy 的动作
            tags.pair("button", (tag, look) -> tag.value().isEmpty() ? null
                    : tip(tag, look.box(new Look.Box(BUTTON.fill(), BUTTON.hover(), BUTTON.border(), 4f, 5f)).action(tag)));
            // [link:https://…]字[/link]，打开前原版会问一句
            tags.pair("link", (tag, look) -> !tag.value().startsWith("https://") && !tag.value().startsWith("http://") ? null
                    : look.color(0xFF7FB0FF).underline(true).tip(InlineText.escape(tag.value())).click(() -> {
                        var mc = Minecraft.getInstance();
                        ConfirmLinkScreen.confirmLinkNow(mc.screen, tag.value());
                    }));
            // [copy:要复制的]字[/copy]
            tags.pair("copy", (tag, look) -> tag.value().isEmpty() ? null
                    : tip(tag, look.underline(true).click(() -> Minecraft.getInstance().keyboardHandler.setClipboard(tag.value()))));
            // [tip:"小麦 [item:wheat]"]字[/tip]，提示里也能写标记
            tags.pair("tip", (tag, look) -> tag.value().isEmpty() ? null : look.tip(tag.value()));
            // [key:key.jump] 现在绑的是哪个键；[key:Ctrl+P] 直接写
            tags.pair("keycap", (tag, look) -> look.box(new Look.Box(KEY.fill(), KEY.hover(), KEY.border(), 3f, 4f)).scale(0.9f));
            tags.macro("key", tag -> {
                if (tag.value().isEmpty()) return null;
                KeyMapping bound = null;
                for (var k : Minecraft.getInstance().options.keyMappings) if (k.getName().equals(tag.value())) bound = k;
                return "[keycap]" + InlineText.escape(bound == null ? tag.value() : bound.getTranslatedKeyMessage().getString()) + "[/keycap]";
            });
            // [lang:item.minecraft.apple] 按玩家的语言换成字
            tags.macro("lang", tag -> I18n.exists(tag.value()) ? InlineText.escape(I18n.get(tag.value())) : null);
        }

        private static Look tip(Tag tag, Look look) {
            return tag.has("tip") ? look.tip(tag.get("tip", "")) : look;
        }
    }

    /** 图：item icon bar。 */
    public static final class Pictures extends ClientScript {
        private final InlineText.Scope tags = new InlineText.Scope();

        @Override public void init() {
            tags.icon("item", Pictures::item);
            tags.icon("icon", tag -> {
                var id = id(tag.value());
                if (id == null || !id.getPath().endsWith(".png") || Minecraft.getInstance().getResourceManager().getResource(id).isEmpty()) return null;
                return at -> at.gui().blit(id, 0, 0, Math.round(at.width()), Math.round(at.height()), 0f, 0f, 1, 1, 1, 1);
            });
            // [bar:0.6 color=#5FBF8A width=60]
            tags.icon("bar", tag -> {
                float part = Math.clamp(Float.parseFloat(tag.value()), 0f, 1f), wide = Math.clamp(tag.number("width", 48), 8, 400);
                Integer c = Tag.color(tag.get("color", "#6C9EF8"));
                return c == null ? null : new Widget() {
                    @Override public float width(int size) { return wide + 4; }

                    @Override public void draw(Canvas at) {
                        int y = Math.round(at.height() / 2) - 2, w = Math.round(wide);
                        at.gui().fill(2, y, 2 + w, y + 4, 0x40808080);
                        at.gui().fill(2, y, 2 + Math.round(w * part), y + 4, c);
                    }
                };
            });
        }

        /** [item:wheat]  [item:minecraft:apple*12] */
        private static Widget item(Tag tag) {
            String body = tag.value();
            int star = body.indexOf('*'), count = star < 0 ? 1 : Integer.parseInt(body.substring(star + 1));
            var id = id(star < 0 ? body : body.substring(0, star));
            if (count < 1 || id == null) return null;
            var item = BuiltInRegistries.ITEM.getOptional(id).orElse(Items.AIR);
            if (item == Items.AIR) return null;
            var stack = new ItemStack(item, count);
            String badge = count == 1 ? "" : Integer.toString(count);
            return new Widget() {
                @Override public void draw(Canvas at) {
                    GuiGraphics gui = at.gui();
                    Font font = at.font();
                    var pose = gui.pose();
                    pose.scale(at.width() / 16f, at.height() / 16f, 1);
                    gui.renderItem(stack, 0, 0);
                    if (badge.isEmpty()) return;
                    float scale = Math.min(.625f, 13f / Math.max(1, font.width(badge)));
                    pose.translate(16 - font.width(badge) * scale, 16 - font.lineHeight * scale, 200);
                    pose.scale(scale, scale, 1);
                    gui.drawString(font, badge, 0, 0, 0xffffffff);
                }

                @Override public void hover(GuiGraphics gui, Font font, int mouseX, int mouseY) {
                    gui.renderTooltip(font, stack, mouseX, mouseY);
                }
            };
        }

        private static ResourceLocation id(String key) {
            if (key.isEmpty() || key.startsWith(":") || key.endsWith(":")) return null;
            var id = ResourceLocation.tryParse(key);
            if (id == null) return null;
            String path = "/" + id.getPath() + "/";
            return path.contains("//") || path.contains("/./") || path.contains("/../") ? null : id;
        }
    }
}
