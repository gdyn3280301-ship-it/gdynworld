package core;

import com.gaodynasty.gdynworld.api.script.IntentShapes;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientIntent;
import com.gaodynasty.gdynworld.api.script.client.ClientIntents;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * 战斗附属内置客户端脚本 lordera_combat:BasicTelegraph：预告（服务端 {@code Intents}）的默认画法。圆、环、扇形从里往外填满，线从起点往终点填满，
 * 单体目标脚下一圈；快落地时闪。都用内置着色器 {@code gdynworld:telegraph}（{@code Params.x} = 进度）。
 * 只登记画法，核心不画：关掉它就没有默认预警；附属可以用同一个形状 ID 换成自己的，或者在声明里 {@code look(...)} 指定别的画法。
 * 另外：打到本机玩家的预告快落地时屏幕边缘泛红（可关）。服务端这边没有东西。
 */
@Script(defaultOn = false)
public class BasicTelegraph extends NpcScript {
    public static class Client extends ClientScript {
        static final Param<Boolean> WARN = Param.bool("warn", true).label("hud.gdynworld.param.telegraph_warn");
        static final String SHADER = "gdynworld:telegraph";
        /** 圆、环的网格（不随朝向变，按参数缓存）。 */
        private final Map<Long, Mesh> rings = new HashMap<>();

        @Override
        public void init() {
            ClientIntents.shape(IntentShapes.CIRCLE, (i, d, pt) -> flat(i, d, pt, ring(0, i.shape()[0]), 0));
            ClientIntents.shape(IntentShapes.RING, (i, d, pt) -> flat(i, d, pt, ring(i.shape()[1], i.shape()[0]), 0));
            ClientIntents.shape(IntentShapes.LINE, (i, d, pt) -> flat(i, d, pt, line(i.dir(), i.shape()[0], i.shape()[1]), 1));
            ClientIntents.shape(IntentShapes.CONE, (i, d, pt) -> flat(i, d, pt, cone(i.dir(), i.shape()[0], i.shape()[1]), 1));
            ClientIntents.shape(IntentShapes.UNIT, this::unit);
        }

        private void flat(ClientIntent i, WorldDraw d, float pt, Mesh mesh, int edges) {
            d.shaderMesh(SHADER, mesh, i.pos(pt), Shaders.ground(1).y(0.03).color(i.color())
                    .param(0, i.progress(pt)).param(1, edges));
        }

        private void unit(ClientIntent i, WorldDraw d, float pt) {
            Entity t = i.target();
            if (t != null) {
                float r = Math.max(0.6F, t.getBbWidth());
                d.shaderMesh(SHADER, ring(r * 0.7F, r), t.getPosition(pt), Shaders.ground(1).y(0.03).color(i.color())
                        .param(0, i.progress(pt)));
            }
        }

        private Mesh ring(float inner, float outer) {
            long key = ((long) Float.floatToIntBits(inner) << 32) | Float.floatToIntBits(outer);
            Mesh m = rings.get(key);
            if (m == null) {
                if (rings.size() > 64) {
                    rings.clear();
                }
                m = Mesh.ring(inner, outer, Math.clamp((int) (outer * 12), 24, 96));
                rings.put(key, m);
            }
            return m;
        }

        /** 从原点沿 {@code dir} 长 {@code len}、半宽 {@code w} 的一条（斜线就是斜的面）：uv.y 沿长度，uv.x 横跨。 */
        private static Mesh line(Vec3 dir, float len, float w) {
            Vec3 side = new Vec3(-dir.z, 0, dir.x);
            side = side.lengthSqr() < 1.0E-6 ? new Vec3(w, 0, 0) : side.normalize().scale(w);
            Vec3 end = dir.scale(len);
            Mesh m = new Mesh();
            m.triangle(side.reverse(), 0, 0, end.subtract(side), 0, 1, end.add(side), 1, 1, 0xFFFFFFFF);
            return m.triangle(side.reverse(), 0, 0, end.add(side), 1, 1, side, 1, 0, 0xFFFFFFFF);
        }

        /** 扇形：uv.y 从尖到弧，uv.x 从一边到另一边。 */
        private static Mesh cone(Vec3 dir, float r, float angle) {
            double yaw = Math.atan2(dir.z, dir.x), half = Math.toRadians(angle) / 2;
            int n = Math.clamp((int) (angle / 6), 4, 48);
            Mesh m = new Mesh();
            for (int k = 0; k < n; k++) {
                double a0 = yaw - half + 2 * half * k / n, a1 = yaw - half + 2 * half * (k + 1) / n;
                m.triangle(Vec3.ZERO, (k + 0.5F) / n, 0,
                        new Vec3(Math.cos(a0) * r, 0, Math.sin(a0) * r), (float) k / n, 1,
                        new Vec3(Math.cos(a1) * r, 0, Math.sin(a1) * r), (float) (k + 1) / n, 1, 0xFFFFFFFF);
            }
            return m;
        }

        @Override
        public void renderHud(GuiGraphics g, float partialTick) {
            if (!WARN.get(this)) {
                return;
            }
            float danger = 0;
            for (ClientIntent i : ClientIntents.all()) {
                if (i.progress(partialTick) > 0.5F && i.coversMe()) {
                    danger = Math.max(danger, i.progress(partialTick));
                }
            }
            if (danger <= 0) {
                return;
            }
            var mc = Minecraft.getInstance();
            int w = g.guiWidth(), h = g.guiHeight(), t = 6;
            float pulse = 0.5F + 0.5F * (float) Math.sin((mc.level != null ? mc.level.getGameTime() + partialTick : 0) * 0.9);
            int a = (int) (60 + 90 * danger * pulse);
            int c = (a << 24) | 0xFF2020;
            g.fillGradient(0, 0, w, t, c, c & 0xFFFFFF);
            g.fillGradient(0, h - t, w, h, c & 0xFFFFFF, c);
            g.fill(0, 0, 2, h, c);
            g.fill(w - 2, 0, w, h, c);
        }
    }
}
