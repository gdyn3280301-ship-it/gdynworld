package visuals;

import com.gaodynasty.gdynworld.api.script.Shaders;
import java.util.Objects;

/** Immutable output layout. Rounded up separately on each axis, including odd-sized windows. */
public record TargetSpec(float width, float height, Format format) {
    public enum Format {
        SCENE(0,0), RGBA8(1,4), RGBA16F(2,8), R8(3,1), R16F(4,2), RG8(5,2), RG16F(6,4), R32F(7,4), RG32F(8,8);
        final int code, bytes;
        Format(int code, int bytes) { this.code = code; this.bytes = bytes; }
    }

    public TargetSpec {
        Objects.requireNonNull(format);
        if (!valid(width) || !valid(height)) throw new IllegalArgumentException("Invalid target size");
    }

    private static boolean valid(float axis) {
        return axis > 0 && axis <= 1 || axis >= -16384 && axis < 0 && axis == (int)axis;
    }

    public static TargetSpec scale(float scale, Format format) {
        if (!(scale > 0)) throw new IllegalArgumentException("Expected positive scale");
        return new TargetSpec(scale, scale, format);
    }

    public static TargetSpec pixels(int w, int h, Format format) {
        if (w < 1 || h < 1) throw new IllegalArgumentException("Expected positive dimensions");
        return new TargetSpec(-w, -h, format);
    }

    public Shaders.Look output(Shaders.Look look, String name) {
        return SurfacePass.output(look,name).uniform("TargetSpec",width,height,format.code);
    }

    /** Allow reuse after the final current-frame consumer. History requests keep both images alive. */
    public Shaders.Look temporary(Shaders.Look look, String name) {
        return SurfacePass.output(look,name).uniform("TargetSpec",width,height,format.code,1);
    }

    private static int axis(int base, float dimension) {
        if (base < 1) throw new IllegalArgumentException("Invalid framebuffer");
        return dimension < 0 ? -(int)dimension : (int)Math.ceil(base * (double)dimension);
    }

    public long bytes(int w, int h, boolean hdr, boolean history) {
        int stride = format == Format.SCENE ? (hdr ? 8 : 4) : format.bytes;
        return Math.multiplyExact((long)axis(w,width) * axis(h,height), stride * (history ? 2 : 1));
    }
}
