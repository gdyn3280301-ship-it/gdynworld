import com.gaodynasty.gdynworld.api.script.*;
import java.util.List;

@Script(defaultOn = false)
public class AuroraWings extends PlayerScript {
    private static final ScriptModel WINGS = ScriptModel.define("demo:aurora_wings")
            .glb("server:models/aurora_wings")
            .attach(ScriptModel.Bone.BODY)
            .offset(0, 4, 5)
            .animation("Soar", 0.8)
            .when(ScriptModel.Motion.CROUCHING, "Fold")
            .when(ScriptModel.Motion.SPRINTING, "Dash")
            .when(ScriptModel.Motion.FALL_FLYING, "Glide")
            .when(ScriptModel.Motion.AIRBORNE, "Soar", 1.65)
            .transition(0.32)
            .material("Crystal", mat -> mat.pulse(2.5, 0.45))
            .material("LightStrip", mat -> mat.emissive(2).rainbow(8));

    @Override public List<ScriptModel> models() { return List.of(WINGS); }
}
