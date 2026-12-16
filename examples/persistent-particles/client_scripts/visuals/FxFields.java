package visuals;

import com.gaodynasty.gdynworld.api.render.GpuStream;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.function.Predicate;

/** Per-effect inputs. Positions are world coordinates on the CPU, local offsets in GLSL. */
public final class FxFields {
    private final float[] data = new float[GpuStream.MAX_INPUTS * 4];
    private final ArrayList<LivingEntity> nearby = new ArrayList<>();
    private final Vec3 origin;
    private int used;

    public FxFields(Vec3 origin) { this.origin = origin; }

    public void clear() { used = 0; }
    public int remaining() { return (data.length - used) / 12; }
    public void upload(GpuStream stream) { stream.inputs(data, used / 4); }

    /** Positive radial strength pushes out, negative pulls in. Spin is a signed axis vector.
     * For a travelling shell, radius is its outer edge and width is its thickness. */
    public boolean add(Vec3 position, double radius, Vec3 push, double radial, Vec3 spin, double width) {
        if (remaining() == 0) return false;
        if (!(radius > 0 && width >= 0 && width <= radius)) throw new IllegalArgumentException("field dimensions");
        Vec3 local = position.subtract(origin);
        put(used, local, radius);
        put(used+4, push, radial);
        put(used+8, spin, width);
        used += 12;
        return true;
    }

    private void put(int index, Vec3 v, double w) {
        data[index] = (float)v.x;
        data[index+1] = (float)v.y;
        data[index+2] = (float)v.z;
        data[index+3] = (float)w;
        for (int i=index; i<index+4; i++)
            if (!Float.isFinite(data[i])) throw new IllegalArgumentException("field value");
    }

    public boolean radial(Vec3 center, double radius, double strength) {
        return add(center, radius, Vec3.ZERO, strength, Vec3.ZERO, 0);
    }

    public boolean vortex(Vec3 center, double radius, Vec3 axis, double strength) {
        if (axis.lengthSqr() < 1e-6) throw new IllegalArgumentException("vortex axis");
        return add(center, radius, Vec3.ZERO, 0, axis.normalize().scale(strength), 0);
    }

    public boolean pulse(Vec3 center, double radius, double width, double strength) {
        if (!(width > 0)) throw new IllegalArgumentException("pulse width");
        return add(center, radius, Vec3.ZERO, strength, Vec3.ZERO, width);
    }

    /** One bounded spatial query per game tick. Avoid retaining entity references after upload. */
    public void wakes(ClientLevel level, double range, int limit, Predicate<LivingEntity> filter) {
        int count = Math.min(limit, remaining());
        if (count <= 0) return;
        if (!(range > 0 && range <= 32)) throw new IllegalArgumentException("wake range");
        try {
            level.getEntities(EntityTypeTest.forClass(LivingEntity.class), new AABB(origin, origin).inflate(range),
                    entity -> entity.isAlive() && !entity.isSpectator() && !entity.isInvisible()
                            && entity.distanceToSqr(origin) <= range*range && filter.test(entity), nearby, 48);
            nearby.sort(Comparator.comparingDouble(entity -> entity.distanceToSqr(origin)));
            for (int i=0; i<Math.min(count, nearby.size()); i++) {
                var e = nearby.get(i);
                Vec3 delta = e.position().subtract(e.xo,e.yo,e.zo);
                double speed = delta.length();
                if (speed > 2) continue; // do not turn teleports into impulses
                Vec3 push = delta.scale(20 * 1.8);
                double radius = Math.clamp(e.getBbWidth()*.5 + .95, 1, 3);
                add(e.getBoundingBox().getCenter(), radius, push, 5 + speed*30, Vec3.ZERO, 0);
            }
        } finally { nearby.clear(); }
    }

    public static final String GLSL = """
        vec3 fieldForce(vec3 p) {
            vec3 result = vec3(0.0);
            for (int i=0; i+2<StreamSize; i+=3) {
                vec4 sphere = StreamData[i];
                vec3 delta = p-sphere.xyz;
                float r2 = dot(delta,delta);
                if (r2 >= sphere.w*sphere.w) continue;
                float d = sqrt(r2);
                vec4 drive = StreamData[i+1];
                vec4 spin = StreamData[i+2];
                float weight = 1.0-smoothstep(0.0,sphere.w,d);
                if (spin.w > 0.0) {
                    float u = clamp((sphere.w-d)/spin.w,0.0,1.0);
                    weight = 4.0*u*(1.0-u);
                }
                vec3 n = delta/max(d,.001);
                result += weight*(drive.xyz + drive.w*n + cross(spin.xyz,n));
            }
            return result;
        }
        """;
}
