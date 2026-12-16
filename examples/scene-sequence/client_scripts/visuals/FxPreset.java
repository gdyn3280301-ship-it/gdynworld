package visuals;

import com.gaodynasty.gdynworld.api.script.client.Mesh;
import com.gaodynasty.gdynworld.api.script.client.MeshFx;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import java.util.function.DoubleToIntFunction;

/** Immutable recipes. Mutable level-of-detail state belongs to one playback only. */
@FunctionalInterface
public interface FxPreset {
    void install(EffectTrack.Clip clip, Vec3 center);

    default FxPreset and(FxPreset next) {
        return (clip, center) -> {
            install(clip, center);
            next.install(clip, center);
        };
    }

    record Budget(int maxCount, double range, int targetFps) {
        public Budget {
            if (maxCount < 1 || maxCount > 8192 || !(range > 0 && Double.isFinite(range)) || targetFps < 1)
                throw new IllegalArgumentException("effect budget");
        }

        boolean reduce(int fps, boolean previous) {
            return fps > 0 && fps < targetFps * (previous ? .9 : .7);
        }

        int count(double distance, boolean reduced) {
            if (!(distance >= 0 && distance < range)) return 0;
            int shift = distance >= range*.75 ? 2 : distance >= range*.5 ? 1 : 0;
            if (reduced) shift++;
            return Math.max(1, maxCount >> shift);
        }
    }

    @FunctionalInterface interface Path {
        Vec3 position(Vec3 center, double progress);
    }

    /** One history per installation. The fractional head is sampled without mutating history. */
    static FxPreset trail(double from, double to, int samples, double maxStep, float width,
                          int argb, Path path) {
        return (clip, center) -> {
            var history = new FxTrail(samples, maxStep);
            clip.timeline.during(from, to, t ->
                    history.sample(Math.round(clip.elapsed() * 20), path.position(center, t)));
            clip.layer(from, to, (draw, t) -> {
                Vec3 head = path.position(center, t);
                if (head == null || history.samples() == 0) return;
                var batch = new MeshFx(draw.camera(), samples * 2);
                if (history.append(batch, draw.camera(), head, width, argb)) batch.draw(draw);
            });
        };
    }

    static FxPreset emitter(double from, double to, Budget budget, Mesh shape, FxPattern path,
                            FxCurve size, DoubleToIntFunction color) {
        int vertices = shape.vertices();
        if (vertices == 0 || vertices % 3 != 0 || vertices > 16384 * 3)
            throw new IllegalArgumentException("particle mesh");
        int triangles = vertices / 3;
        return (clip, center) -> clip.layer(from, to, new EffectTrack.Layer() {
            private boolean reduced;

            @Override public void draw(com.gaodynasty.gdynworld.api.script.client.WorldDraw draw, double t) {
                double distance = center.distanceTo(draw.camera());
                if (distance >= budget.range()) return;
                reduced = budget.reduce(Minecraft.getInstance().getFps(), reduced);
                int count = Math.min(16384 / triangles, budget.count(distance, reduced));

                double scale = size.at(t);
                int tint = color.applyAsInt(t);
                if (count == 0 || !(scale > 0) || !Double.isFinite(scale) || (tint >>> 24) == 0) return;
                MeshFx batch = new MeshFx(center, count * triangles);
                for (int i = 0; i < count; i++) {
                    Vec3 offset = path.point(i, FxPattern.sample(i), t);
                    if (!Double.isFinite(offset.lengthSqr())) continue;
                    if (!batch.particle(shape, center.add(offset), scale, tint)) break;
                }
                if (batch.triangles() > 0) batch.draw(draw);
            }
        });
    }
}
