package creation.survival;

import com.gaodynasty.gdynworld.api.render.SkyState;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientEnv;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.LightLayer;

/**
 * 夜晚全黑规则脚本（{@code creation.survival.TrueDarknessScript}）。
 * <p>
 * 启用后，主世界夜晚与无天空光洞穴将变为伸手不见五指的纯黑（无视原版最高亮度设置），
 * 仅火把、灯笼、岩浆、工业灯等真实光源以及夜视药水能照亮周围。默认关闭，可在脚本管理界面一键开关与调参。
 */
@Script(defaultOn = false)
public final class TrueDarknessScript extends RuleScript {
    public static final class Client extends ClientScript {
        static final Param<Double> STRENGTH = Param.decimal("strength", 1.0)
                .range(0.0, 1.0).step(0.05)
                .label("param.lordera_creation.darkness.strength");
        static final Param<Boolean> CAVES = Param.bool("caves", true)
                .label("param.lordera_creation.darkness.caves");
        static final Param<Boolean> MOONLIGHT = Param.bool("moonlight", false)
                .label("param.lordera_creation.darkness.moonlight");
        static final Param<Boolean> STARS = Param.bool("stars", true)
                .label("param.lordera_creation.darkness.stars");

        private static final String ENV_ID = "lordera_creation:pitch_black_night";
        private static final String SHADER_ID = "gdynworld:survival/pitch_black_night";

        private long postHandle = 0L;
        private float smoothedDark = 0.0F;

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            ClientLevel level = mc.level;
            var player = mc.player;
            if (level == null || player == null) {
                clearEffects();
                return;
            }

            // 夜视药水下自动平滑解除全黑
            if (player.hasEffect(MobEffects.NIGHT_VISION)) {
                updateDarkness(0.0F, 0.0F, 0.0F);
                return;
            }

            SkyState sky = SkyState.current();
            float target = 0.0F;
            float floor = 0.0F;

            if (sky != null && sky.skyLight() && sky.effects() == SkyState.Effects.OVERWORLD) {
                // 太阳落山（sun.y 从 +0.08 降到 -0.14）平滑过渡到纯黑夜晚
                double sunY = sky.sun().y;
                float night = (float) Math.clamp((0.08 - sunY) / 0.22, 0.0, 1.0);
                target = Math.max(target, night);

                if (MOONLIGHT.get(this) && night > 0.01F) {
                    // 满月保留极微弱月光底光，新月彻底 0% 纯黑
                    float moon = level.getMoonBrightness();
                    floor = moon * 0.045F;
                }
            }

            if (CAVES.get(this)) {
                BlockPos eyePos = BlockPos.containing(player.getEyePosition());
                int skyLight = level.getBrightness(LightLayer.SKY, eyePos);
                if (skyLight <= 2) {
                    float caveFactor = (2 - skyLight) / 2.0F;
                    target = Math.max(target, caveFactor);
                }
            }

            target *= STRENGTH.get(this).floatValue();
            float stars = STARS.get(this) ? 1.0F : 0.0F;
            updateDarkness(target, stars, floor);
        }

        private void updateDarkness(float target, float stars, float floor) {
            smoothedDark += (target - smoothedDark) * 0.14F;
            if (smoothedDark < 0.005F) {
                smoothedDark = 0.0F;
                clearEffects();
                return;
            }

            if (postHandle == 0L) {
                postHandle = ClientShaders.screen(SHADER_ID,
                        Shaders.screen().loop().uniform("WorldPost", 1).uniform("PostOrder", 190).param(0, 0));
            }
            ClientShaders.set(postHandle, "Params", smoothedDark, stars, floor, 0.0F);
            // 不再使用黑雾遮挡远处火把/工厂灯光，完全由后处理着色器按真实亮度压黑
            ClientEnv.clear(ENV_ID);
        }

        private void clearEffects() {
            if (postHandle != 0L) {
                ClientShaders.stop(postHandle);
                postHandle = 0L;
            }
            ClientEnv.clear(ENV_ID);
        }

        @Override
        public void close() {
            clearEffects();
        }
    }
}
