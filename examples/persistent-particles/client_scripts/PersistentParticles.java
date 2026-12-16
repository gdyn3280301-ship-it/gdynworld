import com.gaodynasty.gdynworld.api.render.GpuStream;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import org.joml.Vector4f;
import visuals.EffectTrack;
import visuals.FxFields;
import visuals.FxEvents;
import visuals.FxMaterial;
import visuals.FxRibbon;

/** Sneak with glow ink to start or stop. Each particle keeps local position, age, velocity and lifetime. */
public final class PersistentParticles extends ClientScript {
    private final EffectTrack effect = new EffectTrack();
    private boolean held;

    @Override public void tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.isPaused()) return;
        boolean down = mc.options.keyShift.isDown();
        boolean pressed = down && !held;
        held = down;
        if (!pressed || mc.screen != null || !mc.player.getMainHandItem().is(Items.GLOW_INK_SAC)) return;
        if (effect.playing()) { effect.close(); return; }
        var hit = mc.player.pick(5, 1, true);
        var center = hit instanceof net.minecraft.world.phys.BlockHitResult block
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                ? hit.getLocation().add(net.minecraft.world.phys.Vec3.atLowerCornerOf(
                        block.getDirection().getNormal()).scale(1.1))
                : hit.getLocation();
        boolean crystals = mc.player.getOffhandItem().is(Items.AMETHYST_SHARD);
        boolean ribbons = mc.player.getOffhandItem().is(Items.FEATHER);
        effect.play(10, clip -> {
            String simulation = FxFields.GLSL + FxEvents.UPDATE + UPDATE;
            GpuStream stream;
            if (ribbons) stream = FxRibbon.create(192 * 3,16,simulation);
            else if (crystals) stream = GpuStream.mesh(192 * 3, FxMaterial.crystal(), true, simulation,
                    FxMaterial.LIGHT + FxMaterial.CRYSTAL, FxMaterial.FACET);
            else {
                stream = GpuStream.create(1536 * 3, simulation,
                        FxEvents.POINT + FxMaterial.POINT + FxMaterial.LIGHT + POINT,
                        FxMaterial.SHADE + FxMaterial.HEAT + SHADE);
                stream.texture("server:textures/fx/render_lab_sprites");
            }
            clip.onStop(stream::close);
            var fields = new FxFields(center);
            clip.timeline.during(0, 10, t -> {
                fields.clear();
                double elapsed = clip.elapsed();
                double phase = elapsed % 2;
                if (elapsed >= 2 && phase < .8)
                    fields.pulse(center, .45 + phase*3.5, .45, 13);
                fields.wakes(mc.level, 5, 8, entity -> true);
                fields.upload(stream);
            });
            var wind = new Vector4f();
            clip.layer(0, 10, (draw, t) -> {
                // Flip the force, not the velocity. A short coast is visible on each reversal.
                float direction = ((int)(t * 5) & 1) == 0 ? 1 : -1;
                wind.set(direction * 3.6f, 2.7f, .78f, (float)Math.min(1, (1-t)*8));
                stream.draw(draw, center, 10*t, wind);
            });
        });
    }

    static final String UPDATE = """
        #moj_import <gdynworld:stream_environment.glsl>
        #moj_import <gdynworld:stream_depth.glsl>
        float noise1(float v) { return fract(sin(v * 37.23) * 1345.17); }
        void update(inout vec4 a, inout vec4 b) {
            if (updateChild(a,b)) return;
            float seed = float(gl_VertexID) + 1.0;
            if (b.w <= 0.0 || a.w >= b.w) {
                float angle = 6.2831853*noise1(seed+floor(Time*7.0));
                vec2 n = vec2(cos(angle),sin(angle));
                vec2 p = n * (.18+.56*noise1(seed+17.0));
                a = vec4(p.x, -.78, p.y, 0.0);
                b = vec4(n.x*.32, 1.55+noise1(seed+.2), n.y*.32, 1.4+noise1(seed+.6));
                if (Time < .01) a.w = -noise1(seed+5.0)*.65;
            }
            bool starting = a.w <= 0.0;
            a.w += Dt;
            if (a.w <= 0.0) return;
            WorldCell cell = worldCell(a.xyz);
            if (!cell.known || cell.solid) { a.w = b.w; return; }
            int medium = mediumAt(a.xyz);
            if (medium == MEDIUM_LAVA || a.w >= b.w) {
                if (!starting) signalEvent(EXPIRE,vec3(0));
                a.w = b.w;
                return;
            }
            if (starting) signalEvent(BIRTH,vec3(0));
            bool wet = medium == MEDIUM_WATER;
            vec2 r = a.xz;
            vec2 tangent = vec2(-r.y,r.x)/max(length(r),.12);
            vec2 force = Control.x*tangent - Control.y*r;
            force += .25*vec2(sin(3.0*a.y+Time),cos(seed+Time));
            b.xyz += Dt*fieldForce(a.xyz);
            b.xz += Dt*force;
            b.y += (wet ? 7.5 : -3.8)*Dt;
            b.xyz *= exp(-(Control.z + (wet ? 3.0 : 0.0))*Dt);
            vec3 previous = a.xyz;
            // This effect moves much less than one cell per fixed step.
            for (int axis=0; axis<3; ++axis) {
                vec3 next = a.xyz;
                next[axis] += b[axis]*Dt;
                if (worldCell(next).solid) {
                    if (abs(b[axis]) > .45) {
                        vec3 impulse = vec3(0);
                        impulse[axis] = -b[axis];
                        signalEvent(IMPACT,impulse);
                    }
                    b[axis] *= -.62;
                }
                else a[axis] = next[axis];
            }
            vec3 hit, normal;
            if (streamSurface(a.xyz, length(a.xyz-previous)+.08, hit, normal)) {
                float incoming = dot(b.xyz,normal);
                float gap = dot(a.xyz-hit,normal);
                if (incoming < 0.0 && gap <= 0.0 && dot(previous-hit,normal) > 0.0) {
                    if (incoming < -.45) signalEvent(IMPACT,-incoming*normal);
                    a.xyz += (.002-gap)*normal;
                    b.xyz -= 1.55*incoming*normal;
                }
            }
        }
        """;

    static final String POINT = """
        void point(vec4 a, vec4 b) {
            if (drawChild(a,b)) {
                bool puff = b.w == -3.0;
                if (b.w < 0.0) Tint.rgb *= particleLight(a.xyz,puff ? .18 : 1.6);
                if (puff) gl_PointSize *= 2.5;
                sprite(b.xyz,puff ? 0.0 : .026,puff ? a.w : -1.0);
                return;
            }
            float age = clamp(a.w/max(.001,b.w),0.0,1.0);
            gl_Position = ViewProjection * vec4(Origin + a.xyz, 1);
            gl_PointSize = clamp(25.0 / max(.1,gl_Position.w), 1.0, 16.0);
            sprite(b.xyz,.012,-1.0);
            vec3 color = mix(vec3(.24,.95,1),vec3(.77,.29,1),age);
            Tint = vec4(color * particleLight(a.xyz,.65), Control.w * .8 * smoothstep(0.0,.12,age)*(1.0-smoothstep(.66,1.0,age)));
        }
        """;

    static final String SHADE = """
        vec4 shade(vec4 tint, vec2 uv) {
            tint.a *= smoothstep(0.0,.09,streamGap());
            vec4 pixel = tint * spriteColor(uv,ivec2(2,2));
            if (Sprite.w >= 0.0 && pixel.a > .01) {
                vec2 p = (uv-.5)*vec2(2,-2);
                float wave = sin(9.0*Sprite.w+4.0*p.y);
                pixel.rgb = heatHaze(pixel.rgb,vec2(wave,p.y)*3.0*(1.0-Sprite.w),.62);
            }
            return pixel;
        }
        """;
}
