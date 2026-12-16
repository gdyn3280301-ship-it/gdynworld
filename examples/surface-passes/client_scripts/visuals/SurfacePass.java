package visuals;

import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import net.minecraft.world.phys.Vec3;

/** An ordered world post effect. Close before replacing, and when its client script unloads. */
public final class SurfacePass implements AutoCloseable {
    public static final int FOCUS = 100, GRADE = 200;

    /** Ranges are inclusive. Color tolerance is Euclidean distance in normalized base RGB. */
    public record Material(float metalMin, float metalMax, float roughMin, float roughMax,
                           Vec3 normal, float minDot, int baseRgb, float tolerance) {
        public static final Material ALL = new Material(0, 1, 0, 1, new Vec3(0,1,0), -1, 0, 2);

        public Material {
            if (!(0 <= metalMin && metalMin <= metalMax && metalMax <= 1
                    && 0 <= roughMin && roughMin <= roughMax && roughMax <= 1
                    && -1 <= minDot && minDot <= 1 && tolerance >= 0 && tolerance <= 2
                    && normal.lengthSqr() >= 1e-8 && Double.isFinite(normal.lengthSqr())))
                throw new IllegalArgumentException("Invalid material range or normal");
            normal = normal.normalize();
        }

        public Material metal(float min, float max) {
            return new Material(min,max,roughMin,roughMax,normal,minDot,baseRgb,tolerance);
        }

        public Material roughness(float min, float max) {
            return new Material(metalMin,metalMax,min,max,normal,minDot,baseRgb,tolerance);
        }

        public Material facing(Vec3 direction, float threshold) {
            return new Material(metalMin,metalMax,roughMin,roughMax,direction,threshold,baseRgb,tolerance);
        }

        public Material color(int rgb, float radius) {
            return new Material(metalMin,metalMax,roughMin,roughMax,normal,minDot,rgb,radius);
        }

        public Shaders.Look bind(Shaders.Look look) {
            return look.uniform("MaterialInput",1)
                    .uniform("MaterialRange",metalMin,metalMax,roughMin,roughMax)
                    .uniform("Facing",(float)normal.x,(float)normal.y,(float)normal.z,minDot)
                    .uniform("BaseFilter",red(baseRgb),green(baseRgb),blue(baseRgb),tolerance);
        }
    }

    public enum Blend { TINT, ADD, MULTIPLY }

    private long handle;
    private SurfacePass(long handle) { this.handle = handle; }

    public static SurfacePass open(int order, String shader, Shaders.Look screen) {
        if (order < -32768 || order > 32767 || Shaders.shapeOf(screen) != Shaders.Shape.SCREEN)
            throw new IllegalArgumentException("Expected screen effect and signed 16-bit order");
        return new SurfacePass(ClientShaders.screen(shader,
                screen.uniform("WorldPost",1).uniform("PostOrder",order)));
    }

    private static String target(String name) {
        if (!name.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || name.length() > 128)
            throw new IllegalArgumentException("Expected namespace:path");
        return name;
    }

    /** Redirect a world pass to a private texture. Default layout follows the current scene. */
    public static Shaders.Look output(Shaders.Look look, String name) {
        return look.texture("@output",target(name));
    }

    private static Shaders.Look connect(Shaders.Look look, String sampler, String name, boolean previous) {
        if (!sampler.matches("[a-zA-Z_][a-zA-Z0-9_]*") || sampler.equals("SceneSampler")
                || sampler.equals("DepthSampler") || sampler.equals("ViewSampler")
                || sampler.equals("ShadowMap") || sampler.equals("ViewDepth") || sampler.equals("ExposureSampler")
                || sampler.equals("MaterialSampler") || sampler.equals("MaterialDepth"))
            throw new IllegalArgumentException("Expected custom sampler");
        var textures = Shaders.texturesOf(look);
        if (textures.containsKey(sampler) || textures.containsKey("@input:"+sampler)
                || textures.containsKey("@history:"+sampler)) throw new IllegalArgumentException("Sampler already bound");
        return look.texture((previous ? "@history:" : "@input:")+sampler,target(name));
    }

    public static Shaders.Look input(Shaders.Look look, String sampler, String name) {
        return connect(look,sampler,name,false);
    }

    /** Optional float uniform <sampler>Valid is zero on the initial frame, one when history exists. */
    public static Shaders.Look previous(Shaders.Look look, String sampler, String name) {
        return connect(look,sampler,name,true);
    }

    public static SurfacePass capture(int order, String name) {
        return open(order,"server:surface_copy",output(Shaders.screen().loop(),name));
    }

    public static SurfacePass blend(int order, String name, boolean previous, float weight) {
        if (!(weight >= 0 && weight <= 1)) throw new IllegalArgumentException("Invalid weight");
        var look = Shaders.screen().loop().param(0,weight);
        return open(order,"server:surface_blend",connect(look,"LayerSampler",name,previous));
    }

    public static SurfacePass mix(int order, Material filter, Blend blend, int rgb, float amount) {
        if (!(amount >= 0 && amount <= 1)) throw new IllegalArgumentException("Invalid amount");
        var look = filter.bind(Shaders.screen().loop())
                .uniform("MixMode",switch(blend) { case TINT -> 0; case ADD -> 1; case MULTIPLY -> 2; })
                .param(0,red(rgb)).param(1,green(rgb)).param(2,blue(rgb)).param(3,amount);
        return open(order,"server:surface_mix",look);
    }

    private static float red(int rgb) { return ((rgb >> 16) & 255) / 255f; }
    private static float green(int rgb) { return ((rgb >> 8) & 255) / 255f; }
    private static float blue(int rgb) { return (rgb & 255) / 255f; }

    @Override public void close() {
        if (handle != 0) ClientShaders.stop(handle);
        handle = 0;
    }
}
