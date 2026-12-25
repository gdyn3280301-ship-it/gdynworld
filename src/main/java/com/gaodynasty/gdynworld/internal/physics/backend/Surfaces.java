package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** 刚体压在方块上时的摩擦和弹性。默认按原版的滑度换算，脚本可以改。 */
public final class Surfaces {
    /** 和求解器的默认地面一样，用不着单独记。 */
    public static final float FRICTION = 0.6F;

    private record Rule(Block block, float friction, float bounce) {}

    private static final Map<Block, List<Rule>> RULES = new IdentityHashMap<>();
    /** 改一次加一，地形看它决定要不要重抄。 */
    private static int version;

    /** 登记过的方块在原版那边该多滑，走在上面的人、掉落物、船都问原版。渲染、寻路线程也会问，所以整个换掉。 */
    private static volatile Map<Block, Float> walked = Map.of();

    private Surfaces() {}

    private static void changed() {
        version++;
        var now = new IdentityHashMap<Block, Float>();
        RULES.forEach((b, l) -> now.put(b, slick(l.get(l.size() - 1).friction)));
        walked = now;
    }

    public static Map<Block, Float> walked() {
        return walked;
    }

    /** 客户端收到的。 */
    static void walked(Map<Block, Float> m) {
        walked = m;
    }

    public static float walk(Block b, float vanilla) {
        var m = walked;
        if (m.isEmpty()) return vanilla;
        Float f = m.get(b);
        return f == null ? vanilla : f;
    }

    /** 重量、弯曲能力改了也走这里。 */
    static void touch() {
        version++;
    }

    public static int version() {
        return version;
    }

    public static Handle set(ScriptBase owner, Block block, double friction, double bounce) {
        if (!(friction >= 0 && friction <= 2.5 && bounce >= 0 && bounce <= 1)) throw new IllegalArgumentException("Invalid surface");
        var rule = new Rule(block, (float) friction, (float) bounce);
        RULES.computeIfAbsent(block, b -> new ArrayList<>()).add(rule);
        changed();
        var handle = new Handle() {
            private boolean on = true;

            @Override public void close() {
                if (!on) return;
                on = false;
                var list = RULES.get(block);
                list.removeIf(r -> r == rule);
                if (list.isEmpty()) RULES.remove(block);
                changed();
                owner.disown(this);
            }

            @Override public boolean active() {
                return on;
            }
        };
        return owner.own(handle);
    }

    private static Rule rule(BlockState s) {
        var list = RULES.isEmpty() ? null : RULES.get(s.getBlock());
        return list == null ? null : list.get(list.size() - 1);
    }

    /** 原版滑度 0.6 是普通地面，越接近 1 越滑。 */
    public static float friction(BlockState s) {
        var r = rule(s);
        if (r != null) return r.friction;
        float slick = s.getBlock().getFriction();
        return slick == 0.6F ? FRICTION : Math.max(0.01F, FRICTION * (1 - slick) / 0.4F);
    }

    /** 反过来：这样的摩擦相当于原版多滑，人走在上面用。 */
    public static float slick(float friction) {
        return Math.clamp(1 - friction * 0.4F / FRICTION, 0.6F, 0.989F);
    }

    /** 原版的滑度换成摩擦。 */
    public static double rub(float slick) {
        return Math.max(0.01, FRICTION * (1 - slick) / 0.4);
    }

    /** 和普通地面不一样才有，写给求解器的：摩擦、弹性。 */
    public static com.gaodynasty.gdynworld.internal.physics.solver.@org.jetbrains.annotations.Nullable Skin skin(BlockState s) {
        float f = friction(s), b = bounce(s);
        return f == FRICTION && b == 0 ? null : com.gaodynasty.gdynworld.internal.physics.solver.Skin.all(f, b);
    }

    public static float bounce(BlockState s) {
        var r = rule(s);
        return r != null ? r.bounce : s.getBlock() instanceof SlimeBlock ? 0.8F : 0;
    }
}
