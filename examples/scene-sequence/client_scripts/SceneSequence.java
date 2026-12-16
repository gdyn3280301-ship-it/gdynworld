import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import visuals.EffectTrack;
import visuals.FxCurve;
import visuals.FxPattern;
import visuals.FxPreset;
import visuals.FxSwarm;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Press sneak with glowstone dust to play a short scene. Repeat to stop early. */
public class SceneSequence extends ClientScript {
    private final EffectTrack scene = new EffectTrack();
    private boolean held;

    private static final Mesh SPARK = Mesh.sphere(.035, 8);
    private static final FxCurve FADE = FxCurve.smooth(0, 0, .16, 1, .68, .8, 1, 0);
    private static final FxCurve RADIUS = FxCurve.smooth(0, .15, .3, 1.5, .8, 1.1, 1, .2);
    private static final FxPattern ORBIT = FxPattern.ring(new Vec3(.3, 1, .5), RADIUS, t -> t * .8);
    private static final FxPreset HALO = FxPreset.emitter(0, 4.6, new FxPreset.Budget(64, 40, 60),
            SPARK, ORBIT,
            FADE, t -> FxCurve.argb(0xff90faff, 0xffad84ff, t));
    private static final FxPreset SCENE = HALO.and(FxPreset.emitter(.45, 5, new FxPreset.Budget(32, 32, 60),
            SPARK, FxPattern.sphere(t -> .1 + 2.1 * t),
            t -> FADE.at(t) * .7, t -> FxCurve.argb(0xfffeefab, 0x009beaff, t)))
            .and(FxSwarm.spiral(480, 1.6, .035, 0x80e8ff, .42, 5).at(0, 5))
            .and(FxPreset.trail(0, 4.6, 12, 2, .052f, 0xccabfaff,
                    (center, t) -> center.add(ORBIT.point(0, t * 2, t))));

    @Override public void tick() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        boolean down = mc.options.keyShift.isDown();
        boolean pressed = down && !held;
        held = down;
        if (!pressed || mc.screen != null || !mc.player.getMainHandItem().is(Items.GLOWSTONE_DUST)) return;
        if (scene.playing()) { scene.close(); return; }

        Vec3 center = mc.player.getEyePosition().add(mc.player.getLookAngle().scale(5));
        scene.play(5, clip -> {
            SCENE.install(clip, center);
            clip.shader(.3, () -> ClientShaders.at(center, "gdynworld:point_light",
                    Shaders.billboard(4).color(0x68D6FF).param(0,.65).seconds(4.7)));
            clip.shader(.6, () -> ClientShaders.screen("gdynworld:color_grade",
                    Shaders.screen().param(0,.1).param(1,-.2).param(2,.12).seconds(4.4)));
            clip.shader(1, () -> ClientShaders.screen("gdynworld:depth_focus",
                    Shaders.screen().param(0,5).param(1,1.8).param(2,3).seconds(4)));
        });
    }
}
