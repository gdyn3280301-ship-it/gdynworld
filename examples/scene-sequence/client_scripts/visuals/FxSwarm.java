package visuals;

import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import net.minecraft.world.entity.Entity;
import java.util.Objects;

/** One GPU instance group per activation. The engine owns visibility and quality limits. */
public record FxSwarm(int count, double radius, double size, int color, double rate, double motion) {
    public FxSwarm {
        if (count < 1 || count > 2048 || !(radius > 0 && radius <= Float.MAX_VALUE)
                || !(size > 0 && size <= .5) || !(Math.abs(rate) > 0 && Math.abs(rate) <= 10)
                || !Float.isFinite((float)motion))
            throw new IllegalArgumentException("swarm parameters");
        if (rate < 0 && (radius > 3 || motion < 0 || motion > .95))
            throw new IllegalArgumentException("fall radius or restitution");
    }

    public static FxSwarm spiral(int count, double radius, double size, int rgb, double hz, double radians) {
        if (!(hz > 0)) throw new IllegalArgumentException("frequency");
        return new FxSwarm(count, radius, size, rgb, hz, radians);
    }

    public static FxSwarm falling(int count, double radius, double size, int rgb, double hz, double bounce) {
        if (!(hz > 0)) throw new IllegalArgumentException("frequency");
        return new FxSwarm(count, radius, size, rgb, -hz, bounce);
    }

    Shaders.Look look() {
        return Shaders.billboard(radius).loop().color(color)
                .param(0, count).param(1, size).param(2, rate).param(3, motion);
    }

    /** Finite playback keeps the engine's end fade. */
    public FxPreset at(double from, double to) {
        interval(from, to);
        return (clip, center) -> clip.shader(from, () ->
                clip.elapsed() >= to ? 0 : ClientShaders.at(center, "gdynworld:swarm", look().seconds(to - clip.elapsed())));
    }

    /** Follow the entity until the owning track stops or the entity disappears. */
    public FxPreset follow(double from, Entity entity, double height) {
        Objects.requireNonNull(entity);
        if (!(from >= 0 && Double.isFinite(from)) || !Float.isFinite((float)height))
            throw new IllegalArgumentException("follow parameters");
        return (clip, center) -> clip.shader(from, () -> entity.isRemoved() ? 0 :
                ClientShaders.on(entity, "gdynworld:swarm", look().y(height)));
    }

    private static void interval(double from, double to) {
        if (!(from >= 0 && to > from && Double.isFinite(to) && to - from <= Integer.MAX_VALUE / 20.0))
            throw new IllegalArgumentException("swarm interval");
    }
}
