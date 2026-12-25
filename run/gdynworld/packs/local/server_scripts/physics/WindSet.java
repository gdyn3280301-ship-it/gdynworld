package physics;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 几个风源合成的当地空气速度。运行中可以增删风源。多个风源先在这里相加成一个空气速度，
 * 物体的阻力组件只按它算一次，不会每个风源各扣一次阻力。
 */
public final class WindSet implements VectorField {
    private final List<VectorField> sources = new ArrayList<>();

    public WindSet add(VectorField source) {
        sources.add(source);
        return this;
    }

    public boolean remove(VectorField source) {
        return sources.remove(source);
    }

    public int size() {
        return sources.size();
    }

    @Override
    public Vec3 at(Vec3 pos, double time) {
        double x = 0, y = 0, z = 0;
        for (VectorField f : sources) {   // 按加入顺序，结果稳定
            Vec3 v = f.at(pos, time);
            x += v.x; y += v.y; z += v.z;
        }
        return new Vec3(x, y, z);
    }

    /** 一个风源：中心吹 {@code velocity}（格/秒），向外线性减弱到 {@code radius} 处为 0；带一点随时间的阵风。 */
    public static VectorField breeze(Vec3 center, Vec3 velocity, double radius, double gust) {
        ScalarField fall = ScalarField.falloff(center, radius);
        return (p, t) -> velocity.scale(fall.at(p, t) * (1 + gust * Math.sin(t * 1.7)));
    }
}
