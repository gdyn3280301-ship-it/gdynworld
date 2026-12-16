import com.gaodynasty.gdynworld.api.render.RenderMetrics;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import visuals.PassGroup;
import visuals.SurfacePass;
import visuals.TargetSpec;

/** Optional demonstration. Sneak with glowstone to toggle. No global settings changed. */
public final class AdaptiveGlow extends ClientScript {
    private final PassGroup glow = new PassGroup();
    private Object world;
    private boolean held;
    private int counter, divisor;

    @Override public void tick() {
        var mc = Minecraft.getInstance();
        if (world != mc.level) {
            close();
            world = mc.level;
        }
        if (mc.player == null || mc.level == null) return;
        boolean down = mc.options.keyShift.isDown();
        boolean pressed = down && !held;
        held = down;
        if (mc.screen != null || mc.isPaused()) return;
        if (pressed && mc.player.getMainHandItem().is(Items.GLOWSTONE)) {
            if (glow.active()) glow.close();
            else configure(RenderMetrics.current().pressure());
        } else if (glow.active() && ++counter >= 20) {
            counter = 0;
            configure(RenderMetrics.current().pressure());
        }
    }

    private void configure(int pressure) {
        int next = pressure >= 3 ? 8 : pressure >= 1 ? 4 : 2;
        if (glow.active() && divisor == next) return;
        var spec = TargetSpec.scale(1f / next, TargetSpec.Format.RGBA16F);
        glow.replace(group -> {
            var extract = spec.temporary(Shaders.screen().loop().param(0,.72), "glow:bright");
            group.open(50, "server:glow_extract", extract);
            var horizontal = SurfacePass.input(Shaders.screen().loop(), "Source", "glow:bright");
            group.open(51, "server:glow_blur", spec.temporary(horizontal.param(0,1), "glow:x"));
            var vertical = SurfacePass.input(Shaders.screen().loop(), "Source", "glow:x");
            group.open(52, "server:glow_blur", spec.temporary(vertical.param(1,1), "glow:y"));
            var mix = SurfacePass.input(Shaders.screen().loop(), "Halo", "glow:y");
            group.open(53, "server:glow_mix", mix.param(0,.38));
        });
        divisor = next;
    }

    @Override public void close() {
        glow.close();
        world = null;
        held = false;
        counter = 0;
    }
}
