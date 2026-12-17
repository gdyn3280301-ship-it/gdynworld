import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.GlbEquipment;
import static com.gaodynasty.gdynworld.api.script.client.GlbEquipment.Slot.*;

/** Adjust node names and rotations for the exported rig. */
public class BodyEquipment extends ClientScript {
    @Override public void init() {
        GlbEquipment.bind("demo:body", RIGHT_HAND, "Grip_R", 0, 0, 0, -90, 180, 0, 1);
        GlbEquipment.bind("demo:body", LEFT_HAND,  "Grip_L", 0, 0, 0, -90, 180, 0, 1);
        GlbEquipment.bind("demo:body", CAPE, "CapeRoot", 0, 0, 0, 180, 0, 0, 1);
    }
}
