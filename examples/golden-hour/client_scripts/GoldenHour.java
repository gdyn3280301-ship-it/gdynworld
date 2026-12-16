import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import visuals.PassGroup;
import visuals.SurfacePass;
import visuals.TargetSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * A layered, scripted "shader pack" look. Every visible part exists only while the player holds an iron ingot
 * in the main hand and holds the sneak key (crouching).
 *
 * <p>RenderHooks change the vanilla sky, clouds, fog, sun, moon, stars and rain rendering. Four external world
 * post passes add a half-resolution linear bloom chain, quarter-resolution sun/moon god rays and a final ACES
 * grade with lens flare, chromatic aberration, anamorphic streak, vignette and film grain. The shared
 * {@code visuals.SurfacePass/TargetSpec/PassGroup} helpers come from examples/surface-passes.</p>
 */
public final class GoldenHour extends ClientScript {
    private static final ResourceLocation SUN_ASSET = ResourceLocation.fromNamespaceAndPath("server", "sky/sun");
    private static final ResourceLocation MOON_ASSET = ResourceLocation.fromNamespaceAndPath("server", "sky/moon");

    private static final Vec3 DAY_SKY = new Vec3(1.00, 0.70, 0.42);
    private static final Vec3 DAY_CLOUD = new Vec3(1.00, 0.80, 0.56);
    private static final Vec3 DAY_FOG = new Vec3(0.98, 0.75, 0.52);
    private static final Vec3 NIGHT_SKY = new Vec3(0.13, 0.17, 0.40);
    private static final Vec3 NIGHT_CLOUD = new Vec3(0.34, 0.40, 0.66);
    private static final Vec3 NIGHT_FOG = new Vec3(0.17, 0.22, 0.44);

    private final List<RenderHooks.Binding> hooks = new ArrayList<>();
    private final PassGroup passes = new PassGroup();
    private Vec3 skyTint = DAY_SKY;
    private Vec3 cloudTint = DAY_CLOUD;
    private Vec3 fogTint = DAY_FOG;
    private int lightStep = -1;
    private boolean drawing;

    @Override public void init() {
        hooks.add(RenderHooks.SKY_COLOR.on((frame, rgb) -> drawing ? rgb.lerp(skyTint, 0.55) : rgb));
        hooks.add(RenderHooks.CLOUD_COLOR.on((frame, rgb) -> drawing ? rgb.lerp(cloudTint, 0.60) : rgb));
        hooks.add(RenderHooks.FOG_COLOR.on((frame, rgb) -> drawing ? rgb.lerp(fogTint, 0.55) : rgb));
        hooks.add(RenderHooks.SUN_TEXTURE.on((frame, texture) -> drawing ? SUN_ASSET : texture));
        hooks.add(RenderHooks.MOON_TEXTURE.on((frame, texture) -> drawing ? MOON_ASSET : texture));
        hooks.add(RenderHooks.SUN_SIZE.on((frame, radius) -> drawing ? radius * 1.75f : radius));
        hooks.add(RenderHooks.MOON_SIZE.on((frame, radius) -> drawing ? radius * 1.45f : radius));
        hooks.add(RenderHooks.MOON_PHASE.on((frame, phase) -> drawing ? 0 : phase));
        hooks.add(RenderHooks.STARS.on((frame, light) -> drawing ? Math.max(light, 0.65f * nightFactor(lightStep)) : light));
        hooks.add(RenderHooks.PRECIPITATION.on((frame, strength) -> drawing ? strength * 0.30f : strength));
    }

    @Override public void tick() {
        var mc = Minecraft.getInstance();
        boolean draw = mc.player != null && mc.level != null
                && mc.player.getMainHandItem().is(Items.IRON_INGOT)
                && mc.options.keyShift.isDown();
        if (draw != drawing) {
            drawing = draw;
            if (drawing) configure();
            else passes.close();
        }
        if (!drawing) return;

        int step = Math.round(daylight(mc) * 4f);
        if (step != lightStep) {
            lightStep = step;
            float value = step / 4f;
            skyTint = NIGHT_SKY.lerp(DAY_SKY, value);
            cloudTint = NIGHT_CLOUD.lerp(DAY_CLOUD, value);
            fogTint = NIGHT_FOG.lerp(DAY_FOG, value);
        }
    }

    private void configure() {
        var half = TargetSpec.scale(0.5f, TargetSpec.Format.RGBA16F);
        var quarter = TargetSpec.scale(0.25f, TargetSpec.Format.RGBA16F);
        passes.replace(group -> {
            group.open(40, "server:golden_extract", half.temporary(
                    Shaders.screen().loop().param(0, 0.72), "goldenhour:bright"));
            group.open(41, "server:golden_blur", half.temporary(
                    SurfacePass.input(Shaders.screen().loop(), "Source", "goldenhour:bright").param(0, 1.6),
                    "goldenhour:x"));
            group.open(42, "server:golden_blur", half.temporary(
                    SurfacePass.input(Shaders.screen().loop(), "Source", "goldenhour:x").param(1, 1.6),
                    "goldenhour:y"));
            group.open(43, "server:golden_rays", quarter.temporary(
                    SurfacePass.input(Shaders.screen().loop(), "Source", "goldenhour:bright"),
                    "goldenhour:rays"));
            var grade = Shaders.screen().loop()
                    .param(0, 0.80).param(1, 0.90).param(2, 0.48).param(3, 0.55)
                    .uniform("Grade", 1.02f, 1.07f, 1.14f, 0.020f);
            grade = SurfacePass.input(grade, "Bloom", "goldenhour:y");
            grade = SurfacePass.input(grade, "Rays", "goldenhour:rays");
            group.open(300, "server:golden_grade", grade);
        });
    }

    /** 0 at night, 1 at day; sun height uses the same day angle as the core's SunDir. */
    private static float daylight(Minecraft mc) {
        if (mc.level == null) return 1f;
        double angle = mc.level.getTimeOfDay(0.0F) * Math.PI * 2.0;
        return smoothstep(-0.2f, 0.15f, (float) Math.cos(angle));
    }

    private static float nightFactor(int step) {
        return 1f - Math.max(0, step) / 4f;
    }

    private static float smoothstep(float edge0, float edge1, float value) {
        float t = Math.max(0f, Math.min(1f, (value - edge0) / (edge1 - edge0)));
        return t * t * (3f - 2f * t);
    }

    @Override public void close() {
        for (var hook : hooks) hook.close();
        hooks.clear();
        passes.close();
        drawing = false;
    }
}
