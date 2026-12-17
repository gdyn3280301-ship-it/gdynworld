import com.gaodynasty.gdynworld.api.script.*;
import java.util.List;

@Script(defaultOn = false)
public class AuxArm extends PlayerScript {
    private static final ScriptModel ARM = ScriptModel.define("demo:aux_arm")
            .glb("local:models/aux_arm")
            .attach(ScriptModel.Bone.BODY)
            .offset(-9.5, 2, 0)
            .material("Pilot", m -> m.emissive(1.6));

    @Override public List<ScriptModel> models() { return List.of(ARM); }
}
