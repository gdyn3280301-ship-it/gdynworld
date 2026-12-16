package visuals;

import com.gaodynasty.gdynworld.api.script.client.ClientBones;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import com.gaodynasty.gdynworld.api.script.client.MeshFx;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayDeque;
import java.util.ArrayList;

/** Fixed-tick history. All points remain in world space until the draw call. */
public final class FxTrail {
    private final ArrayDeque<Vec3> points = new ArrayDeque<>();
    private final int capacity;
    private final double gapSquared;
    private long last;

    public FxTrail(int samples, double maxStep) {
        if (samples < 2 || samples > 256 || !(maxStep > 0 && Double.isFinite(maxStep * maxStep)))
            throw new IllegalArgumentException("trail bounds");
        capacity = samples;
        gapSquared = maxStep * maxStep;
    }

    public void clear() { points.clear(); }
    public int samples() { return points.size(); }

    public void sample(long tick, Vec3 point) {
        if (point == null || !Double.isFinite(point.lengthSqr())) { clear(); return; }
        if (!points.isEmpty()) {
            if (tick == last) points.removeLast();
            else if (tick != last + 1) clear();
        }
        if (!points.isEmpty() && points.getLast().distanceToSqr(point) > gapSquared) clear();
        if (points.size() == capacity) points.removeFirst();
        points.addLast(point);
        last = tick;
    }

    /** Null model requests a humanoid bone. GLB nodes may be missing on the first frame. */
    public static Vec3 anchor(LivingEntity entity, String model, String node) {
        if (entity.isRemoved() || entity.isInvisible() || entity.isSpectator()) return null;
        if (model == null) return ClientBones.of(entity, node);
        var socket = ClientBones.socket(entity, model, node);
        return socket == null ? null : socket.position();
    }

    public boolean append(MeshFx batch, Vec3 camera, Vec3 head, float width, int argb) {
        if (points.isEmpty() || !(width > 0 && Float.isFinite(width))) return false;
        if (head != null && !(points.getLast().distanceToSqr(head) <= gapSquared)) return false;
        var local = new ArrayList<Vec3>(capacity + 1);
        Vec3 previous = null;
        for (var p : points) {
            if (previous == null || p.distanceToSqr(previous) > 1e-10) local.add(p.subtract(camera));
            previous = p;
        }
        if (head != null && head.distanceToSqr(points.getLast()) > 1e-10) local.add(head.subtract(camera));
        return local.size() >= 2 && batch.particle(Mesh.ribbon(local, width, Vec3.ZERO, argb), camera, 1, -1);
    }
}
