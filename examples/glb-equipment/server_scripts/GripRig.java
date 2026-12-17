import com.gaodynasty.gdynworld.api.script.*;
import java.util.List;

@Script(defaultOn = false)
public class GripRig extends PlayerScript {
    private static final List<ScriptModel> RIG = List.of(ScriptModel.define("demo:body")
            .glb("local:models/grip_rig")
            .attach(ScriptModel.Bone.BODY)
            .animation("Locate"));

    @Override public List<ScriptModel> models() { return RIG; }
}
