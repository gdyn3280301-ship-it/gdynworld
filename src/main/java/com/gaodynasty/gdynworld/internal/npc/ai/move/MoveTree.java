package com.gaodynasty.gdynworld.internal.npc.ai.move;

import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.MoveModes;
import com.gaodynasty.gdynworld.api.script.Movement;
import com.gaodynasty.gdynworld.api.script.PathRequest;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.exec.Pool;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy;
import com.gaodynasty.gdynworld.internal.npc.ai.vanilla.PathCosts;
import com.gaodynasty.gdynworld.api.script.MoveMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/**
 * 走到一个点的子树。拆成可以单独替换的小步骤，每一步是一个节点（稳定 ID，脚本可以按 ID 包装或换掉）：
 * <pre>
 * 懒展开的子树（排队时只是个壳子，开始走才展开，走完放回池子）
 * └─ lordera:move/path（整棵；攻击移动 = 规则脚本在这里套「见敌就打，否则接着走」）
 *  └─ sequence
 *    ├─ lordera:move/plan         定走法（开始时、之后每次重新找路最多每秒一次）
 *    │  ├─ lordera:move/rules     走法规则：改这一次的 PathRequest（默认不改；清路、游泳 = 规则脚本套在这里）
 *    │  └─ lordera:move/apply     套用：原版寻路代价 + 移动方式的 apply（地面：能不能挖、垫、开门）
 *    └─ drive（到了成功，卡住失败，否则每刻挑一步）
 *       ├─ lordera:move/arrive    最后一小段：寻路只到方块，精确的点直接挪过去
 *       ├─ lordera:move/find      找路：这段走完了 / 一个间隔没进展 / 跟随的目标挪远了
 *       │  ├─ lordera:move/leg    这一段去哪：远的分段（移动方式的 leg），跟随时近处隔墙绕到侧面
 *       │  └─ lordera:move/route  按这一段找路并开始走（移动方式的 pathTo）
 *       ├─ lordera:move/clear     清障：路上要挖障碍、垫方块，这一刻申请手（拿到了导航才动手）
 *       └─ lordera:move/follow    跟着路走（导航自己推进，这一步只看进展）
 * </pre>
 * 和「怎么动」有关的全部问移动方式适配器 {@link MoveMode}（NPC 当前的，默认地面 = 原版地面导航，可以换成飞行）：找路、停下、直接挪、
 * 剩多远、算不算到、能不能直接挪、远的怎么分段、动不动手。寻路代价交给 {@link PathCosts}（原版的寻路代价，所有原版导航都认）。
 * 一棵树（步骤节点 + 运行状态）是一个池子里的对象，开始时拿、结束时还：节点定义复用，不每次重建。
 * <p>
 * 跟随模式（{@link #follow}）：目标是会动的（追敌人、走到技能射程里、送货给人），每刻按函数取目标位置，目标挪远了才重新找路；
 * 走到了也不结束（由外面的节点决定什么时候停），卡住不判失败、重新找路。攻击、技能接近、送货都用它，所以小键盘 0/1/2 的修饰对它们同样有效。
 */
public final class MoveTree implements com.gaodynasty.gdynworld.api.script.Movement {
    static final double MAX_LEG = 40.0;
    static final int REPATH_INTERVAL = 20;
    static final int FOLLOW_GAP = 10, RETRY = 10;
    static final int STUCK_LIMIT = 100;
    static final double SPEED = 1.0;

    private static final Pool<MoveTree> POOL = new Pool<>(MoveTree::new, MoveTree::reset, 256);

    // ---- 这一次的参数 ----
    Vec3 target = Vec3.ZERO;
    Set<String> modifiers = Set.of();
    /** 跟随模式：每刻取目标（null = 目标没了，失败）。 */
    @org.jetbrains.annotations.Nullable
    java.util.function.Function<GdynNpc, Vec3> follow;
    /** 跟随模式：离目标多近算到（0 = 走到那个点；挖、放方块是够得着的距离，目标本身可以是实心方块）。 */
    double reach;
    /** 跟随模式：近处隔墙看不见目标时绕到侧面（追单位用）。 */
    boolean clearSide;
    /** 跟随模式：上次找路时目标在哪。 */
    @org.jetbrains.annotations.Nullable
    Vec3 followGoal;
    // ---- 运行状态 ----
    PathPolicy basePolicy;
    final PathCosts costs = new PathCosts();
    /** 上次找路的时刻（跟随模式两次找路至少隔 {@link #FOLLOW_GAP} 刻）。 */
    int lastRoute;
    /** 没找到路时，到这一刻之前不重找。 */
    int retryAt;
    int stuckTicks;
    double bestDistance;
    int lastPlan;
    boolean arriving;
    boolean clearing;
    boolean needPath;
    /** 这一段去哪（null = 不用找路，比如已经绕到侧面了）。 */
    @org.jetbrains.annotations.Nullable
    Vec3 legGoal;
    /** 这次移动开始时的移动方式（中途换了会重新找路）。 */
    MoveMode mode;

    /** 整棵树（步骤是这棵树自己的实例，读写上面的状态）。 */
    final Node root;
    /** 定走法：规则（默认什么也不改；脚本按修饰套一层）+ 套用。每次定走法跑一遍。 */
    private final Node planner;
    /** 这一次的走法。 */
    private PathRequest request;

    private MoveTree() {
        Node rules = Nodes.id("lordera:move/rules", Nodes.run("", npc -> {}));
        Node apply = Nodes.id("lordera:move/apply", Nodes.run("", this::apply));
        planner = Nodes.id("lordera:move/plan", Nodes.sequence(rules, apply));
        Node plan = Nodes.action("pathing", npc -> {
            plan(npc);
            return Behavior.Status.SUCCESS;
        });
        Node arrive = Nodes.id("lordera:move/arrive", Nodes.action("arriving", npc -> {
            mode(npc).steer(npc, target, SPEED);
            return Behavior.Status.RUNNING;
        }));
        Node leg = Nodes.id("lordera:move/leg", Nodes.run("", this::leg));
        Node route = Nodes.id("lordera:move/route", Nodes.run("", npc -> {
            // Rounding up can end a ground route outside the requested arrival radius.
            int accuracy = legGoal != target ? 2 : !clearSide && mode(npc) instanceof GroundMode
                    ? (int)Math.floor(reach) : (int)Math.ceil(reach);
            if (legGoal != null && !mode(npc).pathTo(npc, legGoal, accuracy, SPEED)) {
                retryAt = npc.tickCount + RETRY;   // 没找到路：过一会儿再试（不每刻重找）
            }
            needPath = false;
        }));
        Node find = Nodes.id("lordera:move/find", Nodes.sequence(leg, route));
        Node clear = Nodes.id("lordera:move/clear", Nodes.uses(BodyParts.LEGS.bit() | BodyParts.HANDS.bit(),
                Nodes.action("clearing", npc -> Behavior.Status.RUNNING)));
        Node follow = Nodes.id("lordera:move/follow", Nodes.uses(BodyParts.LEGS.bit(),
                Nodes.action("pathing", npc -> Behavior.Status.RUNNING)));
        Node step = Nodes.select(
                Nodes.when(npc -> arriving, arrive),
                Nodes.when(npc -> needPath, find),
                Nodes.when(npc -> clearing, clear),
                Nodes.otherwise(follow));
        root = Nodes.id("lordera:move/path", Nodes.sequence(plan, new Drive(this, step)));
        handle = new Handle(this);
    }

    /** 跟着一个会动的目标走（不自己结束）。修饰取当前分支下令时带的。 */
    public static Node follow(java.util.function.Function<GdynNpc, Vec3> target) {
        return follow(target, 0, true);
    }

    /** 同上，{@code reach}：离目标多近算到（到了站着等）；{@code clearSide}：近处隔墙时绕到侧面。 */
    public static Node follow(java.util.function.Function<GdynNpc, Vec3> target, double reach, boolean clearSide) {
        return Nodes.subtree(BodyParts.LEGS.bit(), npc -> {
            MoveTree t = POOL.acquire();
            var b = com.gaodynasty.gdynworld.internal.exec.Exec.branch();
            t.modifiers = b != null ? b.marks() : Set.of();
            t.follow = target;
            t.reach = Math.max(0, reach);
            t.clearSide = clearSide;
            Vec3 first = target.apply(npc);
            t.target = first != null ? first : npc.position();
            t.basePolicy = npc.pathPolicy();
            return t.handle;
        }, h -> POOL.release(((Handle) h).tree));
    }

    /** 这棵树对外的节点（和树一起进出池子）。 */
    private final Handle handle;

    /** 一棵走到 {@code target} 的懒展开子树。 */
    public static Node goTo(Vec3 target, Set<String> modifiers) {
        Set<String> mods = Set.copyOf(modifiers);
        return Nodes.subtree(BodyParts.LEGS.bit(), npc -> {
            MoveTree t = POOL.acquire();
            t.target = target;
            t.modifiers = mods;
            t.basePolicy = npc.pathPolicy();   // 任务给的基础走法（每次重算都从它出发，不叠加上次改过的）
            return t.handle;
        }, h -> POOL.release(((Handle) h).tree));
    }

    @Override
    public Vec3 target() {
        return target;
    }

    @Override
    public Set<String> modifiers() {
        return modifiers;
    }

    @Override
    public boolean following() {
        return follow != null;
    }

    @Override
    public PathRequest request() {
        return request != null ? request : new PathRequest(null, target, modifiers);
    }

    /** 池子统计（性能采样用）。 */
    public static int pooledCreated() {
        return POOL.created();
    }

    private void reset() {
        request = null;
        target = Vec3.ZERO;
        modifiers = Set.of();
        follow = null;
        followGoal = null;
        reach = 0;
        clearSide = false;
        basePolicy = null;
        legGoal = null;
        mode = null;
    }

    static MoveMode mode(GdynNpc npc) {
        return npc.moveMode();
    }

    @Override
    public MoveMode mode() {
        return mode != null ? mode : MoveModes.ground();
    }

    // ---- 步骤用的逻辑 ----

    // Distant pursuit can share the approach. Keep close combat and custom movement independent.
    public boolean groupedCombat() {
        return follow instanceof com.gaodynasty.gdynworld.internal.npc.ai.CombatApproach approach && approach.grouped();
    }

    public boolean permitsMarchField() {
        return modifiers.isEmpty() && request != null && request.malus.isEmpty()
                && !request.swim && !request.dig && !request.place;
    }

    void begin(GdynNpc npc) {
        lastPlan = -1;
        lastRoute = Integer.MIN_VALUE / 2;
        retryAt = 0;
        bestDistance = Double.MAX_VALUE;
        stuckTicks = 0;
        arriving = false;
        clearing = false;
        needPath = true;
        mode = npc.moveMode();
        mode.hands(npc, false);   // 先只拿腿，路上要动手时再申请
    }

    /** 定走法：从基础走法出发，跑一遍 lordera:move/plan（规则改这一次的走法，再套用）。代价结束时恢复。 */
    void plan(GdynNpc npc) {
        lastPlan = npc.tickCount;
        costs.restore(npc);
        PathPolicy base = basePolicy != null ? basePolicy : npc.pathPolicy();
        PathRequest req = new PathRequest(npc, target, modifiers);
        req.dig = base.dig;
        req.place = base.place;
        request = req;
        try {
            planner.start(npc);
            for (int i = 0; i < 8 && planner.tick(npc) == Behavior.Status.RUNNING; i++) {
                // 规则和套用应当当刻做完；写成多步的最多给 8 步
            }
        } finally {
            planner.stop(npc);
        }
    }

    /** lordera:move/apply：寻路代价（原版的，所有原版导航都认）+ 移动方式自己的套用。 */
    private void apply(GdynNpc npc) {
        PathRequest req = request();
        if (req.swim) {
            req.malus.putIfAbsent(PathType.WATER, 0.0F);
        }
        costs.apply(npc, req.malus);
        mode(npc).apply(npc, req);
    }

    /** lordera:move/leg：这一段去哪。 */
    private void leg(GdynNpc npc) {
        lastRoute = npc.tickCount;
        if (lastPlan < 0 || npc.tickCount - lastPlan >= REPATH_INTERVAL) {
            plan(npc);   // 找不到路时每刻都来，事件按间隔重发
        }
        MoveMode m = mode(npc);
        if (follow != null) {
            followGoal = target;
            if (clearSide && m.remaining(npc, target) < 6 && com.gaodynasty.gdynworld.internal.npc.ai.Moves.tryClearSide(npc, target)) {
                legGoal = null;   // 近处隔着障碍：绕到目标侧面看得见的地方
                return;
            }
        }
        legGoal = m.leg(npc, target, MAX_LEG);
    }

    void end(GdynNpc npc) {
        MoveMode m = mode(npc);
        m.stop(npc);
        m.hands(npc, true);
        clearing = false;
        costs.restore(npc);
    }

    /** 每刻：到了成功，卡住失败；否则更新「这一刻该哪一步」，再跑选中的那一步。 */
    static final class Drive implements Node {
        private final MoveTree t;
        private final Node step;

        Drive(MoveTree t, Node step) {
            this.t = t;
            this.step = step;
        }

        @Override
        public void start(GdynNpc npc) {
            t.begin(npc);
            step.start(npc);
        }

        @Override
        public Status tick(GdynNpc npc) {
            if (t.follow != null) {
                Vec3 now = t.follow.apply(npc);
                if (now == null) {
                    return Status.FAILURE;   // 目标没了
                }
                t.target = now;
                if (t.followGoal != null && t.followGoal.distanceToSqr(now) > 1.5 * 1.5 && npc.tickCount - t.lastRoute >= FOLLOW_GAP) {
                    t.needPath = true;   // 目标挪远了（最多半秒重找一次）
                }
            }
            MoveMode d = mode(npc);
            if (d != t.mode) {
                t.mode = d;   // 中途换了移动方式（起飞、落地）：按新的方式重新定走法、找路
                t.lastPlan = -1;
                t.needPath = true;
            }
            if (d.arrived(npc, t.target, t.reach)) {
                if (t.follow == null) {
                    return Status.SUCCESS;
                }
                d.stop(npc);   // 跟随：到了就站着，等目标动
                t.bestDistance = 0;
                t.stuckTicks = 0;
                return Status.RUNNING;
            }
            double remaining = d.remaining(npc, t.target);
            // 这一刻能跑说明上一刻声明的部位都拿到了：上一刻在清路（声明了手）才放行动手
            t.clearing = d.hands(npc, t.clearing);
            if (t.clearing || remaining < t.bestDistance - 0.1) {   // 上台阶也算有进展
                t.bestDistance = remaining;
                t.stuckTicks = 0;
            } else if (++t.stuckTicks > STUCK_LIMIT) {
                if (t.follow == null) {
                    return Status.FAILURE;   // 到不了：放弃，不一直撞墙
                }
                t.stuckTicks = 0;   // 跟随：不放弃，重新找路（停不停由外面决定）
                t.bestDistance = Double.MAX_VALUE;
                t.needPath = true;
            }
            t.arriving = !t.clearing && t.reach == 0 && d.canSteer(npc, t.target);
            // 不定时重算：路上方块变了由原版通知导航重算（后台找），卡住由原版导航的卡住检测停下，这一段走完了才找下一段
            if (!t.arriving && !t.needPath && d.idle(npc) && npc.tickCount >= t.retryAt) {
                t.needPath = true;
            }
            Status s = step.tick(npc);
            if (s != Status.RUNNING) {
                step.stop(npc);   // 一步做完（比如找完路）：下一刻重新挑
                step.start(npc);
            }
            return Status.RUNNING;
        }

        @Override
        public void stop(GdynNpc npc) {
            step.stop(npc);
            t.end(npc);
        }

        @Override
        public void resumed(GdynNpc npc) {
            t.needPath = true;   // 暂停时交出了导航：恢复后重新找路
            t.lastPlan = -1;
            t.retryAt = 0;
            t.bestDistance = Double.MAX_VALUE;   // 可能被炸远了：按现在的位置重新算有没有进展
            t.stuckTicks = 0;
        }

        @Override
        public String phase() {
            return t.stuckTicks > STUCK_LIMIT / 2 ? Nodes.PREFIX + "blocked" : step.phase();
        }

        /** 只读查看：步骤选择器（到达 / 找路 / 清障 / 跟着路走）。 */
        @Override
        public java.util.List<? extends com.gaodynasty.gdynworld.internal.exec.Behavior<GdynNpc>> children() {
            return java.util.List.of(step);
        }

        @Override
        public long body() {
            long legs = t.mode != null ? t.mode.body() : BodyParts.LEGS.bit();
            return t.clearing ? legs | BodyParts.HANDS.bit() : legs;
        }

        @Override
        public long fullBody() {
            return BodyParts.LEGS.bit() | BodyParts.HANDS.bit();
        }

        @Override
        public String failReason() {
            return "fail.gdynworld.no_path";
        }
    }

    /** 池子里的一棵树对外的样子（子树节点拿到的就是它）。 */
    static final class Handle extends com.gaodynasty.gdynworld.internal.npc.ai.Wrap {
        final MoveTree tree;

        Handle(MoveTree tree) {
            super(tree.root);
            this.tree = tree;
        }

        @Override
        public void start(GdynNpc npc) {
            Movement.Stack.push(tree);
            try {
                super.start(npc);
            } finally {
                Movement.Stack.pop();
            }
        }

        @Override
        public Status tick(GdynNpc npc) {
            Movement.Stack.push(tree);
            try {
                return super.tick(npc);
            } finally {
                Movement.Stack.pop();
            }
        }

        @Override
        public void stop(GdynNpc npc) {
            Movement.Stack.push(tree);
            try {
                super.stop(npc);
            } finally {
                Movement.Stack.pop();
            }
        }

        @Override
        public void resumed(GdynNpc npc) {
            Movement.Stack.push(tree);
            try {
                super.resumed(npc);
            } finally {
                Movement.Stack.pop();
            }
        }

        @Override
        public BlockPos displayTarget() {
            return BlockPos.containing(tree.target);
        }
    }
}
