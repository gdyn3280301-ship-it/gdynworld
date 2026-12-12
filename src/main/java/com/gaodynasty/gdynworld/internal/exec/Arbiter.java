package com.gaodynasty.gdynworld.internal.exec;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 仲裁 = 往行为树上加、撤、挪节点的那个函数上的钩子。执行器的根下面一开始什么都没有，下令、自主、派单、常驻都是调执行器的
 * {@code submit / remove / reorder / stop} 往根下面改；每次改之前先到这里：
 * <ul>
 *   <li>原逻辑是内置规则（听令时拒绝自主的和上层派的新分支）；</li>
 *   <li>脚本在修改点 {@code tree:lordera:tree/edit} 上挂 {@code @Before / @Around / @After}（参数是 {@link Edit}），
 *       和别的钩子一样按规则 → 维度 → NPC 脚本的顺序包在外面：可以改入队方式、位置、优先级，{@code edit.reject} 拒绝，
 *       {@code @Around} 不调 {@code orig} 就连内置规则都跳过。</li>
 * </ul>
 * 脚本运行时在启动时登记 {@link #scripts}；核心不依赖脚本。
 */
public final class Arbiter {
    /** 内置规则（按登记顺序）。 */
    private static final List<Consumer<Edit>> BUILTIN = new ArrayList<>();
    /** 修改点上的脚本钩子链（脚本运行时登记）：拿到这次修改和原逻辑（内置规则）。 */
    private static BiConsumer<Edit, Runnable> scripts = (e, orig) -> orig.run();

    static {
        // 听令（H）：只接受玩家的命令。自主的、上层派的新分支一律拒绝（常驻区照装，只是暂停）。
        BUILTIN.add(e -> {
            if (e.branch() != null && e.branch().autonomous() && e.op() != Edit.Op.RESIDENT
                    && e.op() != Edit.Op.REMOVE && e.op() != Edit.Op.REORDER && e.actor() instanceof Obeys o && o.obeying()) {
                e.reject("fail.gdynworld.obeying");
            }
        });
    }

    private Arbiter() {}

    /** 会听令的执行者（NPC）。 */
    public interface Obeys {
        boolean obeying();
    }

    public static synchronized void builtin(Consumer<Edit> rule) {
        BUILTIN.add(rule);
    }

    public static void scripts(BiConsumer<Edit, Runnable> s) {
        scripts = s;
    }

    /** 裁决一次。返回通过没有。 */
    public static boolean arbitrate(Edit e) {
        scripts.accept(e, () -> builtin(e));
        return !e.rejected();
    }

    private static void builtin(Edit e) {
        for (Consumer<Edit> r : BUILTIN) {
            if (e.rejected()) {
                return;
            }
            r.accept(e);
        }
    }
}
