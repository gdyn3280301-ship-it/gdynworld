package visuals;

import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import net.minecraft.world.phys.Vec3;

/** One directed volume, in blocks. Keep the handle and close it when the owner unloads. */
public final class VolumeLight implements AutoCloseable {
    public record Style(int rgb, double intensity, double softness, double anisotropy,
                        double turbulence, double speed) {
        public Style {
            range(intensity, -8, 8);
            range(softness, 0, 1);
            range(anisotropy, -.9, .9);
            range(turbulence, 0, 1);
            range(speed, -16, 16);
        }
    }

    public static final Style DEFAULT = new Style(0xffebba, .45, .55, .2, .35, .35);
    private long handle;

    private VolumeLight(long handle) { this.handle = handle; }

    private static void range(double value, double min, double max) {
        if (!(value >= min && value <= max)) throw new IllegalArgumentException(Double.toString(value));
    }

    /** Radii can increase, decrease, or stay constant. Negative intensity absorbs light. */
    public static VolumeLight between(Vec3 start, Vec3 end, double from, double to, Style style) {
        range(from, 0, 32);
        range(to, 0, 32);
        double radius = Math.max(from, to);
        range(radius, .01, 32);
        Vec3 delta = end.subtract(start);
        double length = delta.length();
        range(length, .01, 128);
        if (style.intensity() == 0) return new VolumeLight(0);
        Vec3 axis = delta.scale(1 / length);
        double bound = Math.hypot(length / 2, radius);
        var look = Shaders.billboard(bound).loop().color(style.rgb() | 0xff000000)
                .uniform("VolumePass", 1)
                .uniform("Axis", (float)axis.x, (float)axis.y, (float)axis.z)
                .uniform("Profile", (float)length, (float)from, (float)to, (float)style.softness())
                .param(0, style.intensity()).param(1, style.anisotropy())
                .param(2, style.turbulence()).param(3, style.speed());
        return new VolumeLight(ClientShaders.at(start.lerp(end, .5), "server:volume_light", look));
    }

    @Override public void close() {
        if (handle != 0) ClientShaders.stop(handle);
        handle = 0;
    }
}
