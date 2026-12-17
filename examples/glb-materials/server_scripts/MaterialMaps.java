import com.gaodynasty.gdynworld.api.script.*;
import java.util.List;

@Script(defaultOn = false)
public class MaterialMaps extends PlayerScript {
    private static final ScriptModel WINGS = ScriptModel.define("demo:material_maps")
            .glb("local:models/aurora_painted").attach(ScriptModel.Bone.BODY)
            .offset(0, 4, 5).animation("Soar", .8)
            .material("Crystal", m -> paint(m, 1.4))
            .material("Aurora", m -> paint(m, .55))
            .material("LightStrip", m -> paint(m, 1.8));

    private static void paint(ScriptMaterial.Builder m, double glow) {
        m.albedo("local:maps/crystal")
         .normal("local:maps/crystal_normal")
         .metallicRoughness("local:maps/crystal_orm")
         .occlusion("local:maps/crystal_orm")
         .emissionMap("local:maps/crystal_glow")
         .emissive(glow);
    }

    @Override public List<ScriptModel> models() { return List.of(WINGS); }
}
