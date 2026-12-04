package player;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.PlayerScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.Vfx;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

/**
 * 示例玩家脚本：三个玩家自己的技能（不在控制模式时按 Z / X / C 放，目标是准星指着的）。默认不挂：
 * 控制模式里选中自己，按 Q+J 挂上。演示 {@link Vfx} 的现成特效。
 */
@Script
public class HeroSkills extends PlayerScript {
    /** 闪现：传送到准星指着的地方（12 格内）。 */
    @Effect(target = TargetType.POINT, range = 12, cooldown = 100, color = 0xB86BFF)
    public void blink(SkillTarget t) {
        ServerPlayer p = t.actor(ServerPlayer.class);
        Vec3 to = t.pos();
        Vfx.teleport(p, to, 0xB86BFF);
        p.teleportTo(to.x, to.y, to.z);
    }

    /** 落雷：指着的单位头上劈一道闪电，6 点伤害。 */
    @Effect(target = TargetType.UNIT, range = 32, cooldown = 160, color = 0xB8E1FF)
    public void thunder(SkillTarget t) {
        ServerPlayer p = t.actor(ServerPlayer.class);
        var victim = t.entity();
        ServerLevel level = p.serverLevel();
        Vfx.lightning(level, victim.position().add(0, 20, 0), victim.position(), 0xB8E1FF);
        victim.hurt(level.damageSources().indirectMagic(p, p), 6.0F);
    }

    /** 护盾：5 秒伤害吸收（4 颗金心）和一层能量罩。 */
    @Effect(cooldown = 400, color = 0x4DB8FF)
    public void shield(SkillTarget t) {
        ServerPlayer p = t.actor(ServerPlayer.class);
        p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 100, 1));
        com.gaodynasty.gdynworld.api.script.Shaders.on(p, "gdynworld:shield",
                com.gaodynasty.gdynworld.api.script.Shaders.billboard(1.4).seconds(5).y(1).color(0x4DB8FF));
    }
}
