import com.gaodynasty.gdynworld.api.script.*;
import java.util.List;

@Script(defaultOn = false)
public class TwoBones extends PlayerScript {
    private static final ScriptModel RIBBON = ScriptModel.define("demo:two_bones")
            .glb("local:models/two_bones")
            .attach(ScriptModel.Bone.BODY)
            .offset(10, 8, 4)
            .animation("Bend", 1);

    @Override public List<ScriptModel> models() { return List.of(RIBBON); }
}
