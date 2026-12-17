import com.gaodynasty.gdynworld.api.script.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Items;
import java.util.List;

@Script(defaultOn = false)
public class SurveyTool extends PlayerScript {
    private static final boolean ALWAYS_SHOW = false;
    private static final ScriptModel TOOL = ScriptModel.define("demo:tool")
            .glb("local:models/tech_tool").attach(ScriptModel.Bone.RIGHT_HAND).animation("Idle");
    private static final List<ScriptModel> ORB = List.of(ScriptModel.define("demo:orb")
            .glb("local:models/survey_orb").attach(ScriptModel.Bone.BODY)
            .offset(10, -5, 0).animation("Idle"));
    private transient boolean showing;

    @Override public List<ScriptModel> models() { return ORB; }

    @Override public void onAttach(ServerPlayer player) {
        showing = false;
        refresh(player);
    }

    @Update(interval = 1)
    public void refresh(ServerPlayer player) {
        var right = player.getMainArm() == HumanoidArm.RIGHT
                ? player.getMainHandItem() : player.getOffhandItem();
        boolean wanted = ALWAYS_SHOW || right.is(Items.BLAZE_ROD);
        if (wanted == showing) return;
        if (wanted) Models.attach(player, TOOL);
        else Models.remove(player, TOOL);
        showing = wanted;
    }

    @Override public void onDetach(ServerPlayer player) {
        Models.remove(player, TOOL);
        showing = false;
    }
}
