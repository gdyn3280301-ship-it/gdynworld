package physics.parts;

import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import net.minecraft.world.phys.Vec3;

/** 焊在主体上的一块：地板、车顶、柱子、配重。只有形状和质量。 */
public class HullPart extends BodyPart {
    protected final Vec3 center, size;
    protected final double mass;
    private final java.util.List<HullPart> more = new java.util.ArrayList<>(0);

    public HullPart(Vec3 center, Vec3 size, double mass) {
        this.center = center;
        this.size = size;
        this.mass = mass;
    }

    /** 和它一整块的另一个盒子，掉的时候一起掉：车顶和立柱。 */
    @SuppressWarnings("unchecked")
    public <T extends HullPart> T with(Vec3 center, Vec3 size, double mass) {
        more.add(new HullPart(center, size, mass));
        return (T) this;
    }

    @Override public void plan(BodyPlan plan) {
        plan.box(center, size, mass);
        for (HullPart p : more) plan.box(p.center, p.size, p.mass);
    }
}
