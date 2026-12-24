package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

/** 绳子：最长就是现在两点这么远。用调节器改长度就是绞盘，慢慢收放。 */
public final class RopeItem extends LinkItem {
    public RopeItem() {
        super("rope");
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physics_rope").stackSize(1);
    }

    @Override protected Joints.Joint link(Spot a, Spot b, Spot from) {
        double far = Math.clamp(Math.ceil(a.world().distanceTo(b.world()) * 4) / 4, 0.5, 128);
        var j = Joints.rope(this, a.body(), a.world(), b.body(), b.world());
        j.data().putDouble("length", far);
        return j;
    }
}
