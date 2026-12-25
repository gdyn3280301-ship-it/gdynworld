package demoarena;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.PlayerScript;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import demolib.Shockwaves;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * 玩法包示例：依赖 demo-lib，直接用它的 {@link Shockwaves}。脚本 ID 是 {@code demo-arena:demoarena/Stomp}，
 * 语言键放在本包的 lang/ 里。把 demo-lib 关掉（{@code /lordera packs disable demo-lib}），这个包也跟着不加载。
 */
public final class Stomp extends PlayerScript {
    /** 地上的一圈波。着色器 {@code stomp_ring.fsh} 里引用了 demo-lib 的公共文件。 */
    public static void ring(ServerLevel level, Vec3 at, double radius, int ticks) {
        Shaders.at(level, at.add(0, 0.05, 0), "demo-arena:stomp_ring", Shaders.ground(radius).color(0xFFFFC060).ticks(ticks));
    }

    @Effect(cooldown = 40)
    public static class Slam extends Skill<ServerPlayer> {
        @Override
        public Behavior<ServerPlayer> task(SkillTarget t) {
            ServerPlayer p = t.actor(ServerPlayer.class);
            int n = Shockwaves.push(p.serverLevel(), p, p.position(), 6, 1.4);
            ring(p.serverLevel(), p.position(), 6, 12);
            p.sendSystemMessage(Component.translatable("message.demoarena.stomp", n));
            return null;
        }
    }
}
