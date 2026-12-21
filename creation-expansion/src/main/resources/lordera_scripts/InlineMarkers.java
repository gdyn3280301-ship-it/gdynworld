package creation;

import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.render.InlineText;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Independent client scripts. The core mod knows neither the tokens nor these node types. */
@Script(defaultOn = true)
public final class InlineMarkers extends RuleScript {
    // Align the sprite centre with the visible glyphs, leaving line spacing unchanged.
    private static int spriteY(int y, int height) {
        return y - Math.round(height / 16f);
    }

    public static final class Escapes extends ClientScript {
        private final InlineText.Scope markers = new InlineText.Scope();

        @Override public void init() {
            markers.literal("[[", "[");
            markers.literal("]]", "]");
        }
    }

    public static final class ItemTags extends ClientScript {
        private final InlineText.Scope markers = new InlineText.Scope();
        private record Stack(ItemStack stack, String badge) {}

        @Override public void init() {
            markers.parser("[item:", "]", ItemTags::item);
            markers.renderer(Stack.class, new InlineText.Renderer<Stack>() {
                @Override public void draw(Stack value, GuiGraphics gui, Font font, int x, int y, int width, int height) {
                    var pose = gui.pose();
                    pose.translate(x, spriteY(y, height), 0);
                    pose.scale(width / 16f, height / 16f, 1);
                    gui.renderItem(value.stack(), 0, 0);
                    if (!value.badge().isEmpty()) {
                        int pixels = font.width(value.badge());
                        float scale = Math.min(.625f, 13f / Math.max(1, pixels));
                        pose.translate(16 - pixels * scale, 14 - font.lineHeight * scale, 200);
                        pose.scale(scale, scale, 1);
                        gui.drawString(font, value.badge(), 0, 0, 0xffffffff);
                    }
                }
                @Override public void hover(Stack value, GuiGraphics gui, Font font, int mouseX, int mouseY) {
                    gui.renderTooltip(font, value.stack(), mouseX, mouseY);
                }
            });
        }

        private static Stack item(String body) {
            int star = body.indexOf('*');
            int count = 1;
            if (star >= 0) {
                count = 0;
                for (int i = star + 1; i < body.length(); i++) {
                    int digit = body.charAt(i) - '0';
                    if (digit < 0 || digit > 9 || count > (Integer.MAX_VALUE - digit) / 10) return null;
                    count = count * 10 + digit;
                }
                if (count == 0) return null;
                body = body.substring(0, star);
            }
            var id = id(body);
            if (id == null) return null;
            var item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
            if (item == null || item == Items.AIR) return null;
            return new Stack(new ItemStack(item, count), count == 1 ? "" : Integer.toString(count));
        }
    }

    public static final class IconTags extends ClientScript {
        private final InlineText.Scope markers = new InlineText.Scope();
        private record Icon(ResourceLocation texture) {}

        @Override public void init() {
            markers.parser("[icon:", "]", IconTags::icon);
            markers.renderer(Icon.class, (icon, gui, font, x, y, width, height) ->
                    gui.blit(icon.texture(), x, spriteY(y, height), width, height, 0f, 0f, 1, 1, 1, 1));
        }

        private static Icon icon(String body) {
            var id = id(body);
            if (id == null || !id.getPath().endsWith(".png")) return null;
            return Minecraft.getInstance().getResourceManager().getResource(id).isPresent() ? new Icon(id) : null;
        }
    }

    private static ResourceLocation id(String key) {
        if (key.isEmpty() || key.startsWith(":") || key.endsWith(":")) return null;
        var id = ResourceLocation.tryParse(key);
        if (id == null) return null;
        String path = "/" + id.getPath() + "/";
        return path.contains("//") || path.contains("/./") || path.contains("/../") ? null : id;
    }
}
