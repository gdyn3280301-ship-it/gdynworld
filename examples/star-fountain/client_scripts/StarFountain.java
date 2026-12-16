import com.gaodynasty.gdynworld.api.render.GpuStream;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import com.gaodynasty.gdynworld.api.script.client.MeshFx;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector4f;

/**
 * Star fountain effect, self-contained (no assets or other scripts required).
 *
 * <p>Hold a nether star and sneak to start; sneak again to stop early. The fountain lasts 12 seconds.
 * Aim at a block within 5 blocks to place it on that surface; otherwise it spawns in front of the player.
 * Colors come from the effect's palette, or the offhand item at start: amethyst shard = violet,
 * blaze powder = ember, anything else = starlight.</p>
 *
 * <p>Shows the 0.3.1 {@link GpuStream} API: every particle keeps two vec4 records across frames
 * (position + age, velocity + lifetime) and is simulated on the GPU at 60 fixed steps per second.
 * The base ring uses MeshFx; the initial shockwave and the point light use ClientShaders.</p>
 */
public final class StarFountain extends ClientScript {
    private static final int PARTICLES = 1200;
    private static final double SECONDS = 12.0;
    private static final double FADE_IN = 0.55;
    private static final double FADE_OUT = 2.2;
    private static final Mesh RING = Mesh.ring(0.92, 1.06, 48);

    private final Vector4f control = new Vector4f();
    private GpuStream stream;
    private Object world;
    private Vec3 center = Vec3.ZERO;
    private long startTick;
    private long shock;
    private long light;
    private int palette;
    private int ringRgb;
    private boolean active;
    private boolean held;

    @Override public void tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            if (active) close();
            return;
        }
        if (active && world != mc.level) close();
        if (mc.isPaused()) return;
        boolean down = mc.options.keyShift.isDown();
        boolean pressed = down && !held;
        held = down;
        if (pressed && mc.screen == null && mc.player.getMainHandItem().is(Items.NETHER_STAR)) {
            if (active) {
                close();
                mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.3F, 0.75F);
            } else {
                start(mc);
            }
        }
        if (active && mc.level.getGameTime() - startTick >= (long) (SECONDS * 20)) close();
    }

    private void start(Minecraft mc) {
        var player = mc.player;
        if (player == null || mc.level == null) return;
        close();
        world = mc.level;
        startTick = mc.level.getGameTime();

        if (player.getOffhandItem().is(Items.AMETHYST_SHARD)) {
            palette = 1;
            ringRgb = 0xC78BFF;
        } else if (player.getOffhandItem().is(Items.BLAZE_POWDER)) {
            palette = 2;
            ringRgb = 0xFFC46B;
        } else {
            palette = 0;
            ringRgb = 0x6FD8FF;
        }

        var hit = player.pick(5.0, 1.0F, true);
        if (hit.getType() == HitResult.Type.BLOCK) {
            var block = (BlockHitResult) hit;
            center = hit.getLocation().add(Vec3.atLowerCornerOf(block.getDirection().getNormal()).scale(0.08));
        } else {
            center = player.getEyePosition().add(player.getLookAngle().scale(4.0)).add(0.0, -0.7, 0.0);
        }

        stream = GpuStream.create(PARTICLES, UPDATE, POINT, SHADE);
        shock = ClientShaders.at(center, "gdynworld:shockwave",
                Shaders.ground(3.0).color(ringRgb).param(0, 0.05).seconds(1.4));
        light = ClientShaders.at(center.add(0, 1.0, 0), "gdynworld:point_light",
                Shaders.billboard(4.0).color(lightRgb(palette)).param(0, 0.6).param(1, 1.0).seconds(SECONDS));
        active = true;
        player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.45F, 1.15F);
    }

    private static int lightRgb(int palette) {
        return palette == 1 ? 0x8F5BFF : palette == 2 ? 0xFF8A3D : 0x4FA8FF;
    }

    @Override public void renderWorld(WorldDraw draw) {
        if (!active || stream == null) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || world != mc.level) return;
        double elapsed = (mc.level.getGameTime() - startTick + draw.partialTick()) / 20.0;
        if (!(elapsed >= 0.0) || elapsed > SECONDS) return;

        double fadeIn = smoothstep(elapsed / FADE_IN);
        double fadeOut = 1.0 - smoothstep((elapsed - (SECONDS - FADE_OUT)) / FADE_OUT);
        float fade = (float) (fadeIn * fadeOut);
        float swirl = (float) (1.0 + 0.25 * Math.sin(elapsed * 2.1));
        control.set(palette, swirl, 1.0f, fade);
        stream.draw(draw, center, elapsed, control);

        var batch = new MeshFx(draw.camera(), 256);
        int alpha = (int) Math.round(0xC0 * fade);
        batch.particle(RING, center.add(0, 0.06, 0), 1.0, (alpha << 24) | ringRgb);
        if (batch.triangles() > 0) batch.draw(draw);
    }

    private static double smoothstep(double t) {
        t = Math.max(0.0, Math.min(1.0, t));
        return t * t * (3.0 - 2.0 * t);
    }

    @Override public void close() {
        active = false;
        if (stream != null) {
            stream.close();
            stream = null;
        }
        if (shock != 0) {
            ClientShaders.stop(shock);
            shock = 0;
        }
        if (light != 0) {
            ClientShaders.stop(light);
            light = 0;
        }
        world = null;
    }

    // Each record: a = local position + age, b = velocity + lifetime. Both start at zero.
    private static final String UPDATE = """
            float hash(float n) {
                return fract(sin(n * 12.9898 + 4.1414) * 43758.5453);
            }

            void update(inout vec4 a, inout vec4 b) {
                float seed = float(gl_VertexID) + 1.0;
                if (b.w <= 0.0 || a.w >= b.w) {
                    float cycle = floor(Time * 9.0);
                    float angle = 6.2831853 * hash(seed + cycle * 0.731);
                    float radius = mix(0.12, 1.05, hash(seed + cycle * 0.379 + 3.7));
                    a = vec4(cos(angle) * radius * 0.10, 0.06, sin(angle) * radius * 0.10,
                             -hash(seed + 9.0) * 0.9);
                    b = vec4(cos(angle) * radius, 2.4 + 2.6 * hash(seed + 5.0),
                             sin(angle) * radius, 1.9 + 1.7 * hash(seed + 1.0));
                }
                if (a.w <= 0.0) {
                    a.w += Dt;      // staggered birth delay
                    return;
                }
                a.w += Dt;
                if (a.w >= b.w) {
                    b.w = 0.0;      // dead; respawn on the next step
                    return;
                }
                float l = max(length(a.xz), 0.08);
                vec2 tangent = vec2(-a.z, a.x) / l;
                b.xz += tangent * (0.8 + 0.5 * hash(seed + 11.0)) * Control.y * Dt;
                b.y -= 3.4 * Dt;
                b.xyz *= exp(-0.26 * Dt);
                a.xyz += b.xyz * Dt;
                if (a.y < 0.03 && b.y < 0.0) {
                    a.y = 0.03;
                    b.y *= -0.30;
                    b.xz *= 0.72;
                }
            }
            """;

    private static final String POINT = """
            void point(vec4 a, vec4 b) {
                if (b.w <= 0.0 || a.w <= 0.0) {
                    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
                    gl_PointSize = 0.0;
                    Tint = vec4(0.0);
                    return;
                }
                float age = clamp(a.w / max(b.w, 0.001), 0.0, 1.0);
                float seed = fract(sin(float(gl_VertexID) * 78.233 + 1.7) * 43758.5453);
                vec3 c0;
                vec3 c1;
                vec3 c2;
                if (Control.x < 0.5) {
                    c0 = vec3(0.55, 0.90, 1.00);
                    c1 = vec3(0.32, 0.55, 1.00);
                    c2 = vec3(1.00, 0.86, 0.55);
                } else if (Control.x < 1.5) {
                    c0 = vec3(0.95, 0.62, 1.00);
                    c1 = vec3(0.62, 0.35, 1.00);
                    c2 = vec3(0.45, 0.95, 1.00);
                } else {
                    c0 = vec3(1.00, 0.86, 0.45);
                    c1 = vec3(1.00, 0.45, 0.15);
                    c2 = vec3(1.00, 1.00, 0.82);
                }
                vec3 color = mix(c0, c1, fract(seed + age * 0.6));
                color = mix(color, c2, smoothstep(0.65, 0.98, age));
                gl_Position = ViewProjection * vec4(Origin + a.xyz, 1.0);
                if (gl_Position.w <= 0.05) {
                    gl_PointSize = 0.0;
                    Tint = vec4(0.0);
                    return;
                }
                float scale = mix(0.8, 1.45, seed);
                gl_PointSize = clamp(30.0 * scale * Control.z / max(gl_Position.w, 0.1), 1.5, 44.0);
                float alpha = smoothstep(0.0, 0.08, age) * (1.0 - smoothstep(0.72, 0.98, age));
                Tint = vec4(color * 1.35, alpha * Control.w);
            }
            """;

    private static final String SHADE = """
            vec4 shade(vec4 tint, vec2 uv) {
                vec2 p = uv * 2.0 - 1.0;
                float d2 = dot(p, p);
                if (d2 >= 1.0) return vec4(0.0);
                float core = exp(-d2 * 10.0);
                float halo = (1.0 - d2) * (1.0 - d2) * 0.25;
                vec2 q = abs(p);
                float rays = exp(-q.x * 26.0) * exp(-q.y * 3.5)
                           + exp(-q.y * 26.0) * exp(-q.x * 3.5);
                float glow = clamp(core + halo + rays * 0.35, 0.0, 1.0);
                return vec4(tint.rgb * (0.6 + 0.55 * core + rays * 0.35), tint.a * glow);
            }
            """;
}
