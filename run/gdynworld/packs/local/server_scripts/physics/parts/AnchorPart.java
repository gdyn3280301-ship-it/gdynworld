package physics.parts;

import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;

/** 把主体钉在世界上，机器的底座用。 */
public class AnchorPart extends BodyPart {
    @Override public void attach(RigidBody body) {
        if (Joints.between(body, null) == null) Joints.fix(script(), body, null);
    }
}
