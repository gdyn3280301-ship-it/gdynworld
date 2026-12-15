import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientBones;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.gaodynasty.gdynworld.api.script.client.EffectTimeline;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import com.gaodynasty.gdynworld.api.script.client.MeshFx;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Render self-test. Hold an echo shard and sneak to start; sneak again to stop early.
 * See README.md in this directory for the timeline and the client settings to check by hand.
 */
public class RenderSelfTest extends ClientScript {
    private static final double LENGTH = 10.0;
    private static final String RUNE = "server:textures/fx/render_lab_rune";
    private static final String SPRITES = "server:textures/fx/render_lab_sprites";
    private static final String VAT = "server:textures/fx/render_lab_vat";

    private final List<Long> handles = new ArrayList<>();
    private EffectTimeline sequence;
    private long startTick;
    private long meshFrom = Long.MAX_VALUE;
    private long meshTo = Long.MIN_VALUE;
    private Vec3 field = Vec3.ZERO;
    private Vec3 ground = Vec3.ZERO;
    private double focus = 4;
    private boolean held;

    @Override public void tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.isPaused()) return;
        boolean down = mc.options.keyShift.isDown();
        boolean pressed = down && !held;
        held = down;
        long now = mc.level.getGameTime();
        if (sequence != null && now < startTick) close();
        if (pressed && mc.screen == null && mc.player.getMainHandItem().is(Items.ECHO_SHARD)) {
            if (sequence != null) {
                close();
                return;
            }
            begin(mc);
        }
        if (sequence != null && !sequence.advance((now - startTick) / 20.0)) close();
    }

    private void begin(Minecraft mc) {
        var player = mc.player;
        if (player == null || mc.level == null) return;
        startTick = mc.level.getGameTime();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 aim = eye.add(look.scale(4.5));
        var hit = mc.level.clip(new ClipContext(eye, aim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 at = hit.getType() == HitResult.Type.MISS ? aim
                : hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.35));
        var below = mc.level.clip(new ClipContext(at.add(0, 8, 0), at.add(0, -6, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        field = at;
        ground = below.getType() == HitResult.Type.MISS ? at : below.getLocation().add(0, 0.05, 0);
        focus = eye.distanceTo(at);
        Vec3 right = new Vec3(-look.z, 0, look.x);
        right = right.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : right.normalize();
        Vec3 mist = at.add(right.scale(2.6));

        sequence = new EffectTimeline()
                .at(0, () -> {
                    cue(0);
                    track(ClientShaders.screen("gdynworld:world_view", Shaders.screen()
                            .param(0, 135).param(1, 12).param(2, 55).param(3, 1).seconds(7)));
                })
                .at(0.2, () -> {
                    cue(1);
                    track(ClientShaders.screen("gdynworld:color_grade", Shaders.screen()
                            .param(0, 0.55).param(1, 0.15).param(2, 0.35).param(3, 0.15).seconds(3.2)));
                })
                .at(0.5, () -> {
                    cue(2);
                    track(ClientShaders.screen("gdynworld:depth_focus", Shaders.screen()
                            .param(0, focus).param(1, 1.5).param(2, 6).seconds(3)));
                })
                .at(1.0, () -> {
                    cue(3);
                    track(ClientShaders.at(field, "gdynworld:energy_field", Shaders.billboard(2.4)
                            .color(0x65DCFF).param(0, 2.3).param(1, 2.7).param(2, 0.65).param(3, 5).seconds(4)));
                    track(ClientShaders.at(field.add(0, 1.5, 0), "gdynworld:point_light", Shaders.billboard(4)
                            .color(0x54CAFF).param(0, 0.7).param(1, 1).seconds(4)));
                })
                .at(1.5, () -> {
                    cue(4);
                    track(ClientShaders.at(mist, "gdynworld:volume_mist", Shaders.billboard(3)
                            .color(0xBCD8F4).param(0, 3).param(1, 2.2).param(2, 0.32).seconds(4)));
                })
                .at(2.0, () -> {
                    cue(5);
                    track(ClientShaders.at(ground, "gdynworld:projected_decal", Shaders.billboard(2.2)
                            .texture("Pattern", RUNE).param(0, 0.5).param(1, 0.3).seconds(4)));
                })
                .at(2.2, () -> {
                    cue(6);
                    track(ClientShaders.at(field.add(0, 0.4, 0), "gdynworld:soft_particle", Shaders.billboard(0.8)
                            .color(0x77DDFF).param(0, 0.35).seconds(3)));
                })
                .at(2.5, () -> {
                    cue(7);
                    track(ClientShaders.at(field, "gdynworld:swarm", Shaders.billboard(1.8)
                            .color(0x80E8FF).param(0, 512).param(1, 0.035).param(2, 0.45).param(3, 4).seconds(3.5)));
                })
                .at(3.0, () -> {
                    cue(8);
                    track(ClientShaders.at(mist, "gdynworld:swarm", Shaders.billboard(2.0)
                            .color(0xFFA65C).param(0, 768).param(1, 0.04).param(2, -0.8).param(3, 0.6).seconds(4)));
                })
                .at(5.0, () -> {
                    cue(9);
                    long now = mc.level == null ? 0 : mc.level.getGameTime();
                    meshFrom = now;
                    meshTo = now + 80;
                })
                .at(LENGTH, () -> cue(10));
    }

    private void track(long handle) {
        if (handle != 0) handles.add(handle);
    }

    private static void cue(int stage) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.playSound(SoundEvents.NOTE_BLOCK_HAT.value(), 0.45F, 0.75F + stage * 0.06F);
        }
    }

    @Override public void renderWorld(WorldDraw draw) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.level == null) return;
        long tick = mc.level.getGameTime();
        if (meshFrom == Long.MAX_VALUE || tick < meshFrom || tick > meshTo) return;
        double seconds = (tick - meshFrom + draw.partialTick()) / 20.0;
        Vec3 origin = draw.camera();
        Vec3 body = player.getPosition(draw.partialTick());
        Vec3 look = player.getLookAngle();
        Vec3 fwd = new Vec3(look.x, 0, look.z);
        fwd = fwd.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : fwd.normalize();
        Vec3 right = new Vec3(-fwd.z, 0, fwd.x);

        var sparks = new MeshFx(origin, 4096);
        Mesh ball = Mesh.sphere(0.045, 6);
        Mesh halo = Mesh.ring(0.025, 0.075, 10);
        for (int i = 0; i < 24; i++) {
            double angle = seconds * 1.8 + i * Math.PI * 2 / 24;
            double radius = 1.15 + 0.15 * Math.sin(seconds * 2.3 + i);
            Vec3 p = body.add(right.scale(Math.cos(angle) * radius)).add(fwd.scale(Math.sin(angle) * radius))
                    .add(0, 0.95 + 0.3 * Math.sin(seconds * 3 + i * 0.6), 0);
            sparks.particle(i % 2 == 0 ? ball : halo, p, 1, i % 2 == 0 ? 0xFF66DDFF : 0xFFFFC857);
        }
        if (sparks.triangles() > 0) sparks.draw(draw);

        var trail = new MeshFx(origin, 2048);
        List<Vec3> points = new ArrayList<>();
        for (int i = 0; i <= 40; i++) {
            double angle = seconds * 2.2 + i * 0.28;
            double radius = 1.7 + 0.35 * Math.sin(angle * 0.7);
            Vec3 p = body.add(right.scale(Math.cos(angle) * radius)).add(fwd.scale(Math.sin(angle) * radius))
                    .add(0, 0.15 + i * 0.035 + 0.1 * Math.sin(angle), 0);
            points.add(p.subtract(origin));
        }
        trail.particle(Mesh.ribbon(points, 0.045f, Vec3.ZERO, 0xB366F6FF), origin, 1, -1);
        if (trail.triangles() > 0) trail.draw(draw);

        var sprites = new MeshFx(origin, 256);
        Vec3 up = new Vec3(0, 0.3, 0);
        int frame = (int) (seconds * 8) % 4;
        sprites.frame(body.add(fwd.scale(1.2)).add(0, 2.0, 0), right.scale(0.35), up, 2, 2, frame, 0xFFDDF6FF);
        for (String bone : List.of("head", "right_tip", "left_tip")) {
            Vec3 p = ClientBones.of(player, bone);
            if (p != null) sprites.frame(p, right.scale(0.12), up.scale(0.4), 2, 2, 0, 0xFF9FE8FF);
        }
        for (String node : List.of("wing_tip_l", "wing_tip_r")) {
            var socket = ClientBones.socket(player, "demo:aurora_wings", node);
            if (socket != null) {
                sprites.frame(socket.position(), right.scale(0.22), up.scale(0.73), 2, 2, 1, 0xFFA8F0FF);
            }
        }
        if (sprites.triangles() > 0) sprites.drawAtlas(draw, SPRITES);

        var sheet = new Mesh();
        Vec3 center = body.add(fwd.scale(1.2)).add(0, 1.6, 0).subtract(body);
        Vec3 halfRight = right.scale(0.4), halfUp = new Vec3(0, 0.3, 0);
        sheet.quad(center.subtract(halfRight).subtract(halfUp), center.add(halfRight).subtract(halfUp),
                center.add(halfRight).add(halfUp), center.subtract(halfRight).add(halfUp), 0xFFB8F4FF);
        MeshFx.vat(draw, sheet, body, VAT, (float) (seconds * 6), 0.3f);
    }

    @Override public void close() {
        if (sequence != null) {
            sequence.stop();
            sequence = null;
        }
        for (long h : handles) ClientShaders.stop(h);
        handles.clear();
        meshFrom = Long.MAX_VALUE;
        meshTo = Long.MIN_VALUE;
    }
}
