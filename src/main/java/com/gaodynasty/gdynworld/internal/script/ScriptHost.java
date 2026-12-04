package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Skill;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 保存一个 NPC 或一座建筑的脚本实例和技能。每个回调只索引重写了该方法的挂载实例，空数组无需遍历。
 */
final class ScriptHost {
    static final int HOOKS = 12;
    private static final Attached[] NONE = new Attached[0];

    /** 一份挂载：类型、这一代的脚本对象、存档里的挂载实例（ID、参数、状态）。 */
    record Attached(ScriptType type, ScriptBase script, AttachmentList.Rec rec) {}

    /** 一次挂载中的一个技能。{@code key} 使用 Script.effectId 格式，重复挂载使用同一个键。 */
    static final class SkillEntry {
        final String key;
        final Attached from;
        final Skill<Object> skill;
        /** 技能在脚本里的 ID（方法名或类名）。 */
        String defId = "";
        /** 可手动点击的被动技能。 */
        boolean manual;
        /** 完整的选择树（{@code Skill.tree()}：脚本写的加上注解生成的），挂载时建一次。谁能放、目标条件都从这里读。 */
        com.gaodynasty.gdynworld.api.script.SelectionSpec spec = com.gaodynasty.gdynworld.api.script.SelectionSpec.root();
        /** 自动触发时返回的任务有多急（{@code @Effect(urgency)}）。 */
        int urgency = com.gaodynasty.gdynworld.api.script.Urgency.NORMAL.priority;
        /** 听令时也自动触发（{@code @Effect(whileObeying)}）。 */
        boolean whileObeying;
        /** 显示在技能栏里（{@code @Effect(button)}）。 */
        boolean button = true;
        /** 允许自动施放（{@code @Effect(auto)}）。 */
        boolean auto;
        /** 技能类型标签。 */
        String[] tags = new String[0];
        /** 交互：菜单里的顺序、排在前面（默认右键）。 */
        int order;
        boolean isDefault;
        /** 当前由效用 AI 提交、尚未结束的施法任务。 */
        @Nullable CastTask automaticTask;
        /** 被动技能下一次自动触发的游戏时间（按钮上显示倒计时）。 */
        long nextFire;

        boolean broken;

        SkillEntry(String key, Attached from, Skill<Object> skill) {
            this.key = key;
            this.from = from;
            this.skill = skill;
        }

    }

    final Object owner;
    final ServerLevel level;
    final int generation;
    boolean alive = true;
    final List<Attached> attached = new ArrayList<>();
    final List<SkillEntry> skills = new ArrayList<>();
    private final Attached[][] byHook = new Attached[HOOKS][];
    /** 记录建筑上次检查时是否运作，用于触发 onWorking 和 onBroken。 */
    boolean lastFunctional;
    /** 改写生效的范围：规则宿主、这个维度的宿主、自己（由运行时在建好时设）。 */
    java.util.List<ScriptHost> scope = java.util.List.of();
    /**
     * 改写点的函数池（按点的编号 {@link Patches#slot} 取）：挂载、启停、卸载、重载时宿主重建，建好时一次绑定好。
     * 每一环绑着自己的脚本实例，多开就是多环，停掉一份只少一环。没人改的点是 null，直接走原逻辑。
     */
    private Hooks.Chain[] siteTable = new Hooks.Chain[0];
    private Hooks.Chain[] removeTable = new Hooks.Chain[0];

    /** 按 {@link #scope} 把所有改写方法绑进函数池（建好宿主、设好 scope 以后调一次）。 */
    void bindSites() {
        java.util.Map<Integer, java.util.List<Hooks.Link>> sites = new java.util.HashMap<>(), removes = new java.util.HashMap<>();
        int max = -1;
        for (ScriptHost h : scope) {
            for (int order = 0; order < h.attached.size(); order++) {
                Attached a = h.attached.get(order);
                for (Hooks.Def d : a.type().patchDefs) {
                    int slot = Patches.slot(d.key());
                    max = Math.max(max, slot);
                    (d.op() == Hooks.Op.REMOVE ? removes : sites).computeIfAbsent(slot, k -> new java.util.ArrayList<>())
                            .add(new Hooks.Link(d, a.script(), a.type().kind.ordinal(), Hooks.originRank(a.type().origin), order));
                }
            }
        }
        Hooks.Chain[] st = new Hooks.Chain[max + 1], rt = new Hooks.Chain[max + 1];
        sites.forEach((slot, links) -> st[slot] = Hooks.chainOf(links));
        removes.forEach((slot, links) -> rt[slot] = Hooks.chainOf(links));
        siteTable = st;
        removeTable = rt;
    }

    /** 这个宿主上某个改写点的链；没人改是 null。 */
    @Nullable
    Hooks.Chain siteChain(int slot) {
        Hooks.Chain[] t = siteTable;
        return slot < t.length ? t[slot] : null;
    }

    /** {@code @Remove}：优先级最高的那个说了算（void 方法 = 一直去掉，boolean 方法 = 返回 true 才去掉）。 */
    boolean removed(int slot) {
        Hooks.Chain[] t = removeTable;
        Hooks.Chain c = slot < t.length ? t[slot] : null;
        return c != null && c.removeDecision(owner);
    }

    ScriptHost(Object owner, ServerLevel level, int generation) {
        this.owner = owner;
        this.level = level;
        this.generation = generation;
        java.util.Arrays.fill(byHook, NONE);
    }

    Attached[] hook(int bit) {
        return byHook[Integer.numberOfTrailingZeros(bit)];
    }

    boolean has(int bit) {
        return hook(bit).length > 0;
    }

    /** 有没有挂着带参数 / 按钮的脚本。 */
    boolean hasParams() {
        return hasParams;
    }

    private boolean hasParams;

    void index() {
        hasParams = attached.stream().anyMatch(a -> !a.type().params.isEmpty());
        for (int i = 0; i < HOOKS; i++) {
            int bit = 1 << i;
            byHook[i] = attached.stream().filter(a -> a.type().has(bit)).toArray(Attached[]::new);
        }
    }

    /** 回调抛出异常时关闭该实例的这个回调，其他挂载继续执行。 */
    void disable(int bit, Attached which) {
        int i = Integer.numberOfTrailingZeros(bit);
        byHook[i] = java.util.Arrays.stream(byHook[i]).filter(a -> a != which).toArray(Attached[]::new);
    }

    @Nullable
    SkillEntry firstUsable(String key) {
        for (SkillEntry e : skills) {
            if (e.key.equals(key) && !e.broken) {
                return e;
            }
        }
        return null;
    }

    /** 方法形式的技能，调用脚本的 @Effect 方法及其 when 条件方法。 */
    static final class MethodSkill extends Skill<Object> {
        private final Object script;
        private final Method method;
        @Nullable
        private final Method when;
        MethodSkill(Object script, Method method, @Nullable Method when) {
            this.script = script;
            this.method = method;
            this.when = when;
        }

        /** 方法形式的 where 规则在脚本对象上。 */
        Object script() {
            return script;
        }

        /** 方法形式就是每个执行者做的事：{@code (SkillTarget)}，返回 void（马上生效）或任务（做一会儿）。 */
        @Override
        @Nullable
        public com.gaodynasty.gdynworld.internal.npc.task.NpcTask task(com.gaodynasty.gdynworld.api.script.SkillTarget target) {
            Object r = invoke(target);
            return r instanceof com.gaodynasty.gdynworld.internal.npc.task.NpcTask t ? t : null;
        }

        private Object invoke(com.gaodynasty.gdynworld.api.script.SkillTarget target) {
            try {
                return method.invoke(script, target);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw rethrow(e.getCause());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public com.gaodynasty.gdynworld.api.script.SelectionSpec selection() {
            return when == null ? super.selection() : super.selection().ownerCheck(this::checkOwner);
        }

        private com.gaodynasty.gdynworld.api.script.Usable checkOwner(Object owner) {
            try {
                Object r = when.invoke(script, owner);
                return r instanceof com.gaodynasty.gdynworld.api.script.Usable u ? u : com.gaodynasty.gdynworld.api.script.Usable.READY;
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw rethrow(e.getCause());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }

        private static RuntimeException rethrow(Throwable t) {
            return t instanceof RuntimeException r ? r : new RuntimeException(t);
        }
    }
}
