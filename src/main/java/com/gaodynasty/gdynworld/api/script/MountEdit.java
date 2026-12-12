package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * 一次动态挂载 / 摘掉脚本（{@link Mounts#enable}、{@link LivingEntity#addEffect(net.minecraft.world.effect.MobEffectInstance)}、{@link Mounts#disable}）的仲裁，和往行为树上加节点的仲裁
 * （{@code tree:lordera:tree/edit}）一样是修改点 {@code tree:lordera:script/mount} 上的钩子：
 * <pre>{@code
 * // NPC 脚本「霸体」：免疫控制类
 * @Before("tree:lordera:script/mount")
 * public void unstoppable(LivingEntity self, Args args) {
 *     MountEdit e = args.get(0);
 *     if (e.enabling() && e.has("control")) e.reject("fail.mymod.unstoppable");
 * }
 * // 规则脚本：Boss 身上的 debuff 时间减半
 * @Before("tree:lordera:script/mount")
 * public void bossResist(Object owner, Args args) {
 *     MountEdit e = args.get(0);
 *     if (e.enabling() && e.has("debuff") && e.ticks() > 0 && isBoss(e.target())) e.ticks(e.ticks() / 2);
 * }
 * }</pre>
 * 顺序：规则 → 维度 → 这个 NPC 自己的脚本，优先级高的在外层；最里面是内置规则：{@code @Script(cancels)} 的抵消。
 * {@code @Around} 不调 {@code orig} 就连抵消都跳过。被拒绝时挂载不生效，{@code Mounts} 的方法返回 null / false。
 * OP 在编辑器里改挂载、限时挂载自然到期不经过仲裁。
 */
public final class MountEdit {
    public enum Op { ENABLE, DISABLE }

    private final Op op;
    private final LivingEntity target;
    private final String script;
    private final Set<String> tags;
    @Nullable
    private final Object source;
    private int ticks;
    @Nullable
    private String rejected;

    public MountEdit(Op op, LivingEntity target, String script, Set<String> tags, int ticks, @Nullable Object source) {
        this.op = op;
        this.target = target;
        this.script = script;
        this.tags = tags;
        this.ticks = ticks;
        this.source = source;
    }

    public Op op() {
        return op;
    }

    public boolean enabling() {
        return op == Op.ENABLE;
    }

    /** 挂到谁身上（NPC、玩家、原版和模组生物）。 */
    public LivingEntity target() {
        return target;
    }

    /** 脚本 ID。 */
    public String script() {
        return script;
    }

    /** 这个脚本 {@code @Script(tags)} 声明的标签。 */
    public Set<String> tags() {
        return tags;
    }

    public boolean has(String tag) {
        return tags.contains(tag);
    }

    /** 谁挂的（施法者、建筑……；没说是 null）。 */
    @Nullable
    public Object source() {
        return source;
    }

    /** 限时挂载的时长（刻）；-1 = 不限时。 */
    public int ticks() {
        return ticks;
    }

    /** 改时长（只对限时挂载有效）。 */
    public void ticks(int ticks) {
        this.ticks = ticks;
    }

    /** 拒绝（语言键）。 */
    public void reject(String reason) {
        rejected = reason;
    }

    public boolean rejected() {
        return rejected != null;
    }

    @Nullable
    public String reason() {
        return rejected;
    }
}
