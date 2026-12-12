package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.api.script.Footing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/** 移动台阶(下面的车道调查)。 */
public final class Moves {
    private static final float[] CLEAR_SIDE_ANGLES = {1.2F, -1.2F, 2.4F, -2.4F};

    private Moves() {}

    /**
     * 走到指定点：一棵懒展开的移动子树（找路、跟路、清障、最后一段，见 {@link com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree}）。
     * 远的分段找路（原版寻路范围有限），最后一段直接走到精确点，持续没进展判失败。
     */
    public static Node goTo(Vec3 target) {
        return com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree.goTo(target, java.util.Set.of());
    }

    /** 同上，带命令修饰快照：每次开始寻路都发布寻路事件（{@link com.gaodynasty.gdynworld.api.script.PathRequest}），规则脚本据此改这一次的走法。 */
    public static Node goTo(Vec3 target, java.util.Set<String> modifiers) {
        return com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree.goTo(target, modifiers);
    }

    /**
     * 跟着一个（会动的）实体走：普通移动子树的跟随模式（{@link com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree#follow}），
     * 带下令时的修饰（清路、游泳、攻击移动照样生效）。永远不会自己结束；目标没了失败。
     */
    public static Node approach(Function<GdynNpc, LivingEntity> target) {
        return com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree.follow(npc -> {
            LivingEntity t = target.apply(npc);
            if (t == null) {
                return null;
            }
            npc.getLookControl().setLookAt(t, 30.0F, 30.0F);
            return t.position();
        });
    }

    /** 跟着一个会动的位置走（技能接近目标点）。永远不会自己结束；位置没了失败。 */
    public static Node approachPos(Function<GdynNpc, Vec3> target) {
        return com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree.follow(target, 0, false);
    }

    /**
     * 任务里面「边干活边走」用的：要走时 {@link #toward} 每刻调（目标变了自动跟上），不走了 {@link #stop}。
     * 里面是普通移动子树的跟随模式（带下令时的修饰、清路、对象池），挖、建、进屋都用它，不直接调原版导航。
     * 任务的 {@code stop} / {@code resumed} 里要转给它。
     */
    public static final class Walker {
        @Nullable
        private Node walk;
        private Vec3 goal = Vec3.ZERO;
        private final double reach;

        /** {@code reach}：离目标多近算到（0 = 走到那个点；挖、放方块填够得着的距离，目标可以是实心方块）。 */
        public Walker(double reach) {
            this.reach = reach;
        }

        /** 往 {@code target} 走一刻。返回子树的状态（跟随模式不会自己成功；失败 = 子树出错）。 */
        public Node.Status toward(GdynNpc npc, Vec3 target) {
            goal = target;
            if (walk == null) {
                walk = com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree.follow(n -> goal, reach, false);
                walk.start(npc);
            }
            Node.Status s = walk.tick(npc);
            if (s == Node.Status.FAILURE) {
                stop(npc);
            }
            return s;
        }

        /** 不走了：停导航、把子树放回池子。没在走什么也不做。 */
        public void stop(GdynNpc npc) {
            if (walk != null) {
                Node w = walk;
                walk = null;
                w.stop(npc);
            }
        }

        public void resumed(GdynNpc npc) {
            if (walk != null) {
                walk.resumed(npc);
            }
        }

        public boolean walking() {
            return walk != null;
        }

        /** 这一刻走路要的部位（没在走是 0）。 */
        public long body() {
            return walk != null ? walk.body() : 0;
        }
    }

    /** 近处隔着障碍看不见目标时，找目标侧面一个站得住、看得见、走得到的位置走过去。找到了返回 true。 */
    public static boolean tryClearSide(GdynNpc npc, Vec3 target) {
        if (npc.level().clip(new ClipContext(npc.getEyePosition(), target.add(0, 1, 0), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, npc)).getType() == HitResult.Type.MISS) {
            return false;   // 看得见：直接走
        }
        return moveToClearSide(npc, target);
    }

    private static boolean moveToClearSide(GdynNpc npc, Vec3 target) {
        Vec3 side = npc.position().subtract(target).multiply(1, 0, 1).normalize();
        if (side.lengthSqr() < 0.01) {
            return false;
        }
        var level = npc.level();
        var navigation = npc.getNavigation();
        for (float angle : CLEAR_SIDE_ANGLES) {
            BlockPos feet = BlockPos.containing(target.add(side.yRot(angle).scale(1.65)));
            if (!level.isLoaded(feet) || !level.getWorldBorder().isWithinBounds(feet)) {
                continue;
            }
            Vec3 stand = Footing.snap(level, Vec3.atBottomCenterOf(feet));
            if (stand == null) {
                continue;
            }
            Vec3 eyes = stand.add(0, npc.getEyeHeight(), 0);
            if (!level.noCollision(npc, npc.getBoundingBox().move(stand.subtract(npc.position())))
                    || level.clip(new ClipContext(eyes, target.add(0, 1, 0), ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, npc)).getType() != HitResult.Type.MISS) {
                continue;
            }
            if (navigation.moveTo(stand.x, stand.y, stand.z, 0, 1.1)
                    && navigation.getPath() != null && navigation.getPath().canReach()) {
                return true;
            }
        }
        return false;
    }

    /** 永远不会自行结束。 */
    public static Node guard() {
        return Nodes.action("guarding", npc -> {
            npc.getNavigation().stop();
            return Node.Status.RUNNING;
        });
    }
}
