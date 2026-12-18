import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;

/** 一个举起动作可以交给任意数量的关节。实例只存映射，不保存玩家或动画时间。 */
public final class AimRig {
    @FunctionalInterface
    public interface Drive {
        void apply(GlbAnimation.Control out,double weight,double pitch,double yaw);
    }

    private final Drive[] drives;
    public AimRig(Drive... drives) { this.drives=drives.clone(); }

    public void aim(GlbAnimation.Control out,double weight,double pitch,double yaw) {
        if(weight==0) return;
        for(Drive drive:drives) drive.apply(out,weight,pitch,yaw);
    }

    /** 仅适用于静止时沿局部 -Y 下垂、向 +Z 举起的直臂。 */
    public static AimRig rigid(GlbAnimation.Target pivot) {
        return new AimRig((out,w,p,y)->out.pose(pivot,GlbAnimation.Blend.REST,w,-90+p,-y,0));
    }

    public static AimRig articulated(GlbAnimation.Target shoulder,GlbAnimation.Target elbow,
                                     GlbAnimation.Target wrist) {
        return new AimRig(
            (out,w,p,y)->out.pose(shoulder,GlbAnimation.Blend.REST,w,-60+p,-y,0),
            (out,w,p,y)->out.pose(elbow,GlbAnimation.Blend.REST,w,-42,0,0),
            (out,w,p,y)->out.pose(wrist,GlbAnimation.Blend.REST,w,12,0,0));
    }
}
