package core;

import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.client.ClientAnimations;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.content.animation.BasicNpcAnimations;
import com.gaodynasty.gdynworld.internal.client.npc.NpcModel;
import net.minecraft.resources.ResourceLocation;

import java.util.Set;

/**
 * 核心内置脚本 core:NpcAnimations：NPC 的所有动作都在这里声明（内核只放中立姿势、按优先级混合）。附属按 ID 替换、加更高优先级的层，
 * 或者 {@code removeBase} / {@code setDefault(状态, null)} 停掉。
 * <ul>
 *   <li>底层（最低）：原版人形动作——走路摆臂、空闲时手臂轻摆、头跟着看、挥砍（服务端挥手同步过来）、拉弓、蹲、坐；</li>
 *   <li>状态默认：空闲用基础库的轻微呼吸，持枪守卫用守卫姿势；</li>
 *   <li>动作：基础库的进食、挖掘，由服务端 {@code NpcAnimation.play} 放（进食的头和手盖过走路，腿接着走）。</li>
 * </ul>
 * 服务端这边没有东西（不挂到 NPC 上）。
 */
@Script(defaultOn = false)
public class NpcAnimations extends NpcScript {
    public static class Client extends ClientScript {
        private static final Set<String> ALL = Set.of("head", "body", "right_arm", "left_arm", "right_leg", "left_leg");
        /** 优先级：原版动作最低；状态默认在它上面；动作再往上，进食的头和手盖过挖掘。 */
        private static final int VANILLA = -100, STATE = 0, GUARD = 5, MINE = 10, EAT = 20;

        private static ResourceLocation id(String path) {
            return ResourceLocation.fromNamespaceAndPath("gdynworld", path);
        }

        @Override
        public void init() {
            // 原版人形动作：一直开着的底层，写全部骨骼
            ClientAnimations.registerProcedural(id("npc/vanilla_motion"), ALL, VANILLA,
                    (model, f) -> ((NpcModel) model).vanillaMotion(f));
            ClientAnimations.addBase(id("npc/vanilla_motion"));
            // 持枪守卫：两只手
            ClientAnimations.registerProcedural(id("npc/guard_hold"), Set.of("right_arm", "left_arm"), GUARD,
                    (model, f) -> ((NpcModel) model).guardHold(f.ageInTicks() + (f.npc().getId() % 7) * 1.7F));
            ClientAnimations.setDefault("guard", id("npc/guard_hold"));
            // 基础动画库：空闲呼吸、走路、进食、挖掘
            BasicNpcAnimations.definitions().forEach((anim, def) -> {
                String path = anim.getPath();
                int priority = path.contains("eat") ? EAT : path.contains("mine") ? MINE : STATE;
                ClientAnimations.register(anim, def, priority);
            });
            ClientAnimations.setDefault("idle", id("npc/idle"));
            // 走路用原版底层的摆臂（跟着实际速度）；基础库的 npc/walk 留着，附属可以 setDefault("walk", ...) 换上
        }
    }
}
