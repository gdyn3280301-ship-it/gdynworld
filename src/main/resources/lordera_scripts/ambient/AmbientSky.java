package core.ambient;

import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

/**
 * 动态环境的夜空：流星，冷的地方晴夜的极光。画在离镜头一百多格的地方，前面有山、有屋顶自然挡住。跟着 {@link AmbientScene} 的总开关。
 */
@Script(defaultOn = true)
public final class AmbientSky extends RuleScript {

    public static final class Client extends ClientScript {
        static final Param<Boolean> METEORS = Param.bool("meteors", true).label("param.gdynworld.ambient.meteors").order(0);
        static final Param<Boolean> AURORA = Param.bool("aurora", true).label("param.gdynworld.ambient.aurora").order(1);
        private static final double FAR = 115;
        private static final Shaders.Look LOOK = Shaders.billboard(1).loop();

        private final Random random = new Random();
        private Mesh curtains;
        private double size;
        private float glow;
        /** 正在划过的那颗：起点方向、往哪划、第几刻、一共几刻。 */
        private Vec3 from, way;
        private int age, life;
        private float bright;

        @Override public void close() {
            from = null;
            glow = 0;
        }

        @Override public void tick() {
            var scene = AmbientScene.Client.now;
            var level = Minecraft.getInstance().level;
            if (scene == null || level == null) {
                close();
                return;
            }
            var a = scene.around;
            float clear = a.sky && !a.liquid ? Mth.clamp((a.night - 0.7F) / 0.3F, 0, 1) * (1 - Math.min(1, a.rain * 2)) : 0;
            float want = AURORA.get(this) && a.warm < 0.16F ? clear : 0;
            glow += Mth.clamp(want - glow, -0.01F, 0.01F);
            if (from != null && ++age >= life) from = null;
            if (from == null && METEORS.get(this) && clear > 0.9F && random.nextInt(Math.max(40, (int) (560 / AmbientScene.Client.AMOUNT.get(scene)))) == 0) launch();
        }

        /** 从半天高往斜下划。 */
        private void launch() {
            double turn = random.nextDouble() * Math.PI * 2, up = Math.toRadians(32 + random.nextDouble() * 34);
            from = new Vec3(Math.cos(turn) * Math.cos(up), Math.sin(up), Math.sin(turn) * Math.cos(up));
            Vec3 side = new Vec3(-Math.sin(turn), 0, Math.cos(turn)).scale(random.nextBoolean() ? 1 : -1);
            way = side.scale(0.35 + random.nextDouble() * 0.3).add(0, -0.18 - random.nextDouble() * 0.22, 0);
            age = 0;
            life = 9 + random.nextInt(9);
            bright = 0.75F + random.nextFloat() * 0.25F;
        }

        @Override public void renderStage(WorldDraw.Stage stage, WorldDraw draw) {
            if (stage != WorldDraw.Stage.PARTICLES || glow < 0.005F && from == null) return;
            if (glow >= 0.005F) {
                // 视距小的时候远处会被裁掉，整个缩近一点，看着一样大
                double fit = Math.min(1, Minecraft.getInstance().options.getEffectiveRenderDistance() * 64 / 380.0);
                if (curtains == null || size != fit) curtains = curtains(size = fit);
                draw.shaderMesh("gdynworld:ambient/aurora", curtains, draw.camera(), Shaders.billboard(1).loop().param(0, glow * 0.62));
            }
            if (from != null) {
                double t = (age + draw.partialTick()) / life, tail = Math.max(0, t - 0.42);
                Vec3 a = from.add(way.scale(tail)).normalize().scale(FAR), b = from.add(way.scale(t)).normalize().scale(FAR);
                Vec3 side = b.subtract(a).cross(b).normalize().scale(FAR / 190);
                int c = (int) (255 * bright * Mth.clamp(Math.min(t * 6, (1 - t) * 2.5), 0, 1)) << 24 | 0xDCEBFF;
                Mesh m = new Mesh();
                m.vertex(a.x - side.x, a.y - side.y, a.z - side.z, 14, 0, c).vertex(b.x - side.x, b.y - side.y, b.z - side.z, 15, 0, c).vertex(b.x + side.x, b.y + side.y, b.z + side.z, 15, 1, c);
                m.vertex(a.x - side.x, a.y - side.y, a.z - side.z, 14, 0, c).vertex(b.x + side.x, b.y + side.y, b.z + side.z, 15, 1, c).vertex(a.x + side.x, a.y + side.y, a.z + side.z, 14, 1, c);
                draw.shaderMesh("gdynworld:ambient/particle", m, draw.camera(), LOOK);
            }
        }

        /** 北边天上三道弯弯曲曲的帘子。 */
        private static Mesh curtains(double size) {
            Mesh m = new Mesh();
            for (int k = 0; k < 3; k++) {
                int n = 56;
                double[] was = null;
                for (int i = 0; i <= n; i++) {
                    double u = i / (double) n, turn = Math.toRadians(-90 + (u - 0.5) * (150 - k * 25) + k * 14 - 10);
                    double far = 175 + k * 22 + 26 * Math.sin(u * 9 + k * 2.1) + 10 * Math.sin(u * 23 + k), foot = 52 + k * 26 + 9 * Math.sin(u * 7 + k * 3), tall = 105 + 18 * Math.sin(u * 5 + k);
                    double[] now = {Math.cos(turn) * far * size, foot * size, Math.sin(turn) * far * size, (foot + tall) * size, k + 0.001 + u * 0.998};
                    if (was != null) {
                        m.vertex(was[0], was[1], was[2], was[4], 0, -1).vertex(now[0], now[1], now[2], now[4], 0, -1).vertex(now[0], now[3], now[2], now[4], 1, -1);
                        m.vertex(was[0], was[1], was[2], was[4], 0, -1).vertex(now[0], now[3], now[2], now[4], 1, -1).vertex(was[0], was[3], was[2], was[4], 1, -1);
                    }
                    was = now;
                }
            }
            return m;
        }
    }
}
