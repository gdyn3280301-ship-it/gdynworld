package creation.industry;

import com.gaodynasty.gdynworld.api.script.EffectScript;
import com.gaodynasty.gdynworld.api.script.Script;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * 感官减益「焦糊味」：代替现实嗅觉提醒玩家附近有导线/电器过载冒焦烟。
 * 不恶意扣血，仅在效果栏显示焦糊图标与倒计时，浓烈时偶发熏烟粒子。
 */
@Script(tags = "debuff")
public final class BurntSmellEffect extends EffectScript<LivingEntity> {
    public static final String SCRIPT_ID = "lordera_creation:industry/BurntSmellEffect";

    @Override
    public int color() {
        return 0x5C3A21;
    }

    @Override
    public String icon() {
        return "minecraft:charcoal";
    }

    @Override
    public void onStart(LivingEntity entity, MobEffectInstance effect) {
        if (entity instanceof ServerPlayer sp) {
            boolean strong = effect.getAmplifier() > 0;
            sp.displayClientMessage(Component.literal(strong
                    ? "§6[焦糊味] §c空气中弥漫着刺鼻的烧焦绝缘漆味！（附近电器严重过载）"
                    : "§6[焦糊味] §e隐约闻到一股电路过热的焦糊味……"), true);
        }
    }

    /** 向指定世界坐标周围半径内的玩家散发焦糊味（intensity: 0=微焦, 1=刺鼻浓焦）。 */
    public static void emit(ServerLevel level, Vec3 origin, double radius, int intensity) {
        double r2 = radius * radius;
        for (ServerPlayer sp : level.players()) {
            if (sp.position().distanceToSqr(origin) > r2) continue;
            MobEffectInstance eff = EffectScript.of(level, SCRIPT_ID, intensity > 0 ? 140 : 100, Math.clamp(intensity, 0, 1));
            if (eff != null) sp.addEffect(eff);
            if (intensity > 0 && (level.getGameTime() & 7) == 0) {
                level.sendParticles(ParticleTypes.SMOKE, sp.getX(), sp.getEyeY() - 0.15, sp.getZ(), 1, 0.25, 0.1, 0.25, 0.01);
            }
        }
    }
}
