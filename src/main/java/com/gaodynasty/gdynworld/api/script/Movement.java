package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Set;

/**
 * 正在跑的那棵移动子树（{@code Moves.goTo}）：只在它的节点开始、每刻、停下期间有值，给改移动树的脚本读这一次移动的参数。
 * <pre>{@code
 * // 小键盘 1（清路）：在「走法规则」节点上套一层，允许挖
 * @Around("tree:lordera:move/rules")
 * public Node clear(GdynNpc npc, Orig<Node> orig) {
 *     var m = Movement.current();
 *     if (m == null || !m.has("lordera:clear")) return orig.call();
 *     return Nodes.sequence(Nodes.run("", n -> { m.request().dig = true; m.request().place = true; }), orig.call());
 * }
 * }</pre>
 * 移动子树的节点 ID：{@code lordera:move/path}（整棵）、{@code lordera:move/plan}（定走法）、{@code lordera:move/rules}（走法规则，默认什么也不改）、
 * {@code lordera:move/apply}（套用代价和移动方式）、{@code lordera:move/find}（找路）、{@code lordera:move/leg}（这一段去哪）、
 * {@code lordera:move/route}（按这一段找路）、{@code lordera:move/follow}（跟路）、{@code lordera:move/clear}（清障）、{@code lordera:move/arrive}（最后一段）。
 * 「怎么动」全部问 NPC 当前的移动方式 {@link MoveMode}（地面、飞行……），见 {@link MoveModes}。
 */
public interface Movement {
    /** 目的地。 */
    Vec3 target();

    /** 这次移动用的移动方式（适配器）。 */
    MoveMode mode();

    /** 下这次移动时带的命令修饰（建树时的快照）。 */
    Set<String> modifiers();

    /** 跟着一个会动的目标走（追敌人、走到技能射程里、送货给人），不是走到一个固定点。 */
    boolean following();

    default boolean has(String modifier) {
        return modifiers().contains(modifier);
    }

    /** 这一次的走法（挖不挖、垫不垫、游不游、开不开门、额外代价）。{@code lordera:move/rules} 节点跑的时候改它。 */
    PathRequest request();

    /** 当前的移动（不在移动子树里是 null）。 */
    @Nullable
    static Movement current() {
        return Stack.FRAMES.peekFirst();
    }

    /** 引擎用：进出移动子树。 */
    final class Stack {
        static final ArrayDeque<Movement> FRAMES = new ArrayDeque<>();

        private Stack() {}

        public static void push(Movement m) {
            FRAMES.addFirst(m);
        }

        public static void pop() {
            FRAMES.pollFirst();
        }
    }
}
