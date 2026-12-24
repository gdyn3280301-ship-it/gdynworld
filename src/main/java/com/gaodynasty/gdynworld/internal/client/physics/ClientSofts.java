package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.physics.soft.Lattice;
import com.gaodynasty.gdynworld.internal.physics.soft.SoftSync;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.HashMap;
import java.util.Map;

/** 画软的东西：两次收到的位置之间插值，法线按现在的样子重算，亮度每个点自己取。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientSofts {
    private static final Map<Integer, Entry> ALL = new HashMap<>();
    private static ClientLevel level;
    private static long ticks;

    private static final class Entry {
        final Lattice lattice;
        final int[] quads;
        final float[] uv;
        final SoftSync.Add look;
        /** 上次画到的、要去的、现在的。 */
        double[] from, to, now;
        final float[] normal;
        final int[] light;
        double since;
        AABB box;
        TextureAtlasSprite[] sprites;
        int atlas;

        Entry(SoftSync.Add a) {
            look = a;
            lattice = a.lattice();
            quads = lattice.quads();
            uv = lattice.uv(!a.texture().isEmpty());
            from = to = a.points().clone();
            now = to.clone();
            normal = new float[to.length];
            light = new int[lattice.size()];
            arrive();
        }

        void arrive() {
            var mc = Minecraft.getInstance();
            since = ticks;
            double[] lo = {1e30, 1e30, 1e30}, hi = {-1e30, -1e30, -1e30};
            for (int i = 0; i < to.length; i++) {
                lo[i % 3] = Math.min(lo[i % 3], Math.min(from[i], to[i]));
                hi[i % 3] = Math.max(hi[i % 3], Math.max(from[i], to[i]));
            }
            box = new AABB(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]).inflate(0.2);
            if (mc.level == null) return;
            for (int i = 0; i < light.length; i++) {
                int l = WorldLight.sample(mc.level, new Vec3(to[i * 3], to[i * 3 + 1] + 0.1, to[i * 3 + 2]));
                light[i] = l == -1 ? i > 0 ? light[i - 1] : 0 : l;
            }
        }
    }

    private ClientSofts() {}

    public static void receive(CustomPacketPayload p) {
        switch (p) {
            case SoftSync.Add a -> {
                var old = ALL.get(a.id());
                var e = new Entry(a);
                if (old != null && old.now.length == e.now.length) e.from = old.now.clone();   // 只是破了，接着动
                ALL.put(a.id(), e);
            }
            case SoftSync.Move m -> {
                var e = ALL.get(m.id());
                if (e == null || e.to.length != m.points().length) return;
                e.from = e.now.clone();
                e.to = m.points();
                e.arrive();
            }
            case SoftSync.Gone g -> {
                for (int i : g.ids()) ALL.remove(i);
            }
            default -> {}
        }
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level != level) {
            level = mc.level;
            ALL.clear();
        }
        if (!mc.isPaused()) ticks++;
    }

    static boolean any() {
        return !ALL.isEmpty();
    }

    /** 主画面和阴影都从这里画，见 {@link BodyScene}。 */
    static void draw(BodyScene.Frame f) {
        var mc = Minecraft.getInstance();
        if (ALL.isEmpty() || mc.level == null || mc.level != level) return;
        Vec3 cam = f.cam;
        double time = ticks + f.partial;
        PoseStack stack = f.stack;
        var buffers = f.buffers;
        for (Entry e : ALL.values()) {
            if (!f.sees(e.box)) continue;
            double t = Math.clamp((time - e.since) / SoftSync.EVERY, 0, 1);
            for (int i = 0; i < e.now.length; i++) e.now[i] = e.from[i] + (e.to[i] - e.from[i]) * t;
            normals(e);
            boolean own = !e.look.texture().isEmpty();
            RenderType type;
            if (own) {
                var id = com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.texture(e.look.texture());
                if (id == null) continue;   // 还在下
                type = RenderType.entityCutoutNoCull(id);
            } else {
                int atlas = com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas.generation();
                if (e.sprites == null || e.atlas != atlas) {
                    e.sprites = sprites(e);
                    e.atlas = atlas;
                }
                type = ItemBlockRenderTypes.getRenderType(e.look.block(), false);
                if (e.lattice.cloth()) type = type == net.minecraft.client.renderer.Sheets.translucentCullBlockSheet() ? RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS) : RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS);
            }
            draw(stack.last(), buffers.getBuffer(type), e, cam, own);
        }
    }

    private static void draw(PoseStack.Pose pose, VertexConsumer to, Entry e, Vec3 cam, boolean own) {
        for (int q = 0; q < e.quads.length / 4; q++) {
            if (e.look.holes()[q]) continue;
            for (int c = 0; c < 4; c++) {
                int i = e.quads[q * 4 + c], o = i * 3;
                float u = e.uv[(q * 4 + c) * 2], v = e.uv[(q * 4 + c) * 2 + 1];
                if (!own) {
                    u = e.sprites[q].getU(u);
                    v = e.sprites[q].getV(v);
                }
                to.addVertex(pose, (float) (e.now[o] - cam.x), (float) (e.now[o + 1] - cam.y), (float) (e.now[o + 2] - cam.z)).setColor(-1).setUv(u, v)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(e.light[i]).setNormal(pose, e.normal[o], e.normal[o + 1], e.normal[o + 2]);
            }
        }
    }

    private static TextureAtlasSprite[] sprites(Entry e) {
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(e.look.block());
        var out = new TextureAtlasSprite[e.quads.length / 4];
        int k = 0;
        for (Direction d : e.lattice.cloth() ? new Direction[]{Direction.UP} : Direction.values()) {
            var quads = model.getQuads(e.look.block(), d, RandomSource.create(42));
            var s = quads.isEmpty() ? model.getParticleIcon() : quads.getFirst().getSprite();
            int n = switch (d.getAxis()) {
                case X -> (e.lattice.nz() - 1) * (e.lattice.ny() - 1);
                case Y -> (e.lattice.nx() - 1) * (e.lattice.nz() - 1);
                case Z -> (e.lattice.nx() - 1) * (e.lattice.ny() - 1);
            };
            for (int i = 0; i < n; i++) out[k++] = s;
        }
        return out;
    }

    private static void normals(Entry e) {
        java.util.Arrays.fill(e.normal, 0);
        double[] p = e.now;
        for (int q = 0; q < e.quads.length; q += 4) {
            int a = e.quads[q] * 3, b = e.quads[q + 1] * 3, c = e.quads[q + 2] * 3, d = e.quads[q + 3] * 3;
            double ux = p[c] - p[a], uy = p[c + 1] - p[a + 1], uz = p[c + 2] - p[a + 2], vx = p[d] - p[b], vy = p[d + 1] - p[b + 1], vz = p[d + 2] - p[b + 2];
            float x = (float) (uy * vz - uz * vy), y = (float) (uz * vx - ux * vz), z = (float) (ux * vy - uy * vx);
            for (int k = q; k < q + 4; k++) {
                int o = e.quads[k] * 3;
                e.normal[o] += x;
                e.normal[o + 1] += y;
                e.normal[o + 2] += z;
            }
        }
        for (int i = 0; i < e.normal.length; i += 3) {
            float l = (float) Math.sqrt(e.normal[i] * e.normal[i] + e.normal[i + 1] * e.normal[i + 1] + e.normal[i + 2] * e.normal[i + 2]);
            if (l < 1e-9F) l = 1;
            e.normal[i] /= l;
            e.normal[i + 1] /= l;
            e.normal[i + 2] /= l;
        }
    }
}
