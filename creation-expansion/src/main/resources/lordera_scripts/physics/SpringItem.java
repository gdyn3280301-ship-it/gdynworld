package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.script.ScriptItem;

/** 弹簧：装上时的长度就是不受力的长度，拉和压都有劲，力传给两头。 */
public final class SpringItem extends LinkItem {
    public SpringItem() {
        super("spring");
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physics_spring").stackSize(1);
    }

    @Override protected Joints.Joint link(Spot a, Spot b, Spot from) {
        var j = Joints.rope(this, a.body(), a.world(), b.body(), b.world());
        j.data().putDouble("length", Math.clamp(a.world().distanceTo(b.world()), 0, 64));
        return j;
    }
}
