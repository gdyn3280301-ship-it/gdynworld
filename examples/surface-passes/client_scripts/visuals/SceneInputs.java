package visuals;

import com.gaodynasty.gdynworld.api.script.Shaders;

/** Bind before opening a persistent world pass. The numeric stage codes are independent of enum order. */
public final class SceneInputs {
    private SceneInputs() {}

    public enum Stage {
        SKY(1), SOLID(2), ENTITIES(3), BLOCK_ENTITIES(4), OPAQUE(10), TRANSLUCENT(5),
        PARTICLES(6), WEATHER(7), BEFORE_TONE(8), FINAL(9),
        /** After the hands, before the GUI. No named targets or inputs; SceneSampler, DepthSampler (hands only) and WorldDepthSampler. */
        HAND(11);
        private final int code;
        Stage(int code) { this.code = code; }
    }

    public enum Input {
        TEMPORAL("TemporalInput", Stage.SKY),
        MATERIAL("MaterialInput", Stage.PARTICLES),
        SUN_SHADOW("ShadowInput", Stage.PARTICLES),
        SECONDARY("SecondaryInput", Stage.FINAL),
        EXPOSURE("ExposureInput", Stage.FINAL);
        private final String marker;
        private final Stage earliest;
        Input(String marker, Stage earliest) { this.marker = marker; this.earliest = earliest; }
    }

    /** SceneSampler and DepthSampler are requested directly by the shader descriptor. */
    public static Shaders.Look at(Stage stage, Input... requests) {
        var look = Shaders.screen().loop().uniform("PostStage",stage.code);
        if (stage == Stage.HAND && requests.length > 0) throw new IllegalArgumentException("No inputs at HAND");
        for (var input : requests) {
            if (stage.ordinal() < input.earliest.ordinal()) throw new IllegalArgumentException(input+" unavailable at "+stage);
            look.uniform(input.marker,1);
        }
        return look;
    }

    /** Camera-centered projection. Direction points toward the source, extent is half the side in blocks. */
    public static Shaders.Look directional(Stage stage, net.minecraft.world.phys.Vec3 toward, float extent) {
        if (stage.ordinal()<Stage.PARTICLES.ordinal() || !(extent>=1 && extent<=48)
                || !Double.isFinite(toward.lengthSqr()) || toward.lengthSqr()<1e-8)
            throw new IllegalArgumentException("Invalid directional depth request");
        var n=toward.normalize();
        return at(stage).uniform("ShadowVector",(float)n.x,(float)n.y,(float)n.z,extent);
    }

    /** Retain normalized device depth until its last reader. Full precision for silhouettes. */
    public static void depth(PassGroup group, Stage stage, int order, String name) {
        var spec = TargetSpec.scale(1,TargetSpec.Format.R32F);
        group.open(order,"server:scene_depth",spec.temporary(at(stage),name));
    }
}
