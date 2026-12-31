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
    static final int HOOKS = 19;
    private static final Attached[] NONE = new Attached[0];

    /** 一份挂载：类型、这一代的脚本对象、存档里的挂载实例（ID、参数、状态）。 */
    record Attached(ScriptType type, ScriptBase script, AttachmentList.Rec rec, UpdateScheduler.State state) {
        Attached(ScriptType type, ScriptBase script, AttachmentList.Rec rec) {
            this(type, script, rec, type.updates.isEmpty() ? null : new UpdateScheduler.State(type));
        }
    }

    /** 一次挂载中的一个技能。{@code key} 使用 Script.effectId 格式，重复挂载使用同一个键。 */
    static final class SkillEntry {
        final String key;
        final Attached from;
        final Skill<Object> skill;
        /** 技能在脚本里的 ID（类名）。 */
        String defId = "";
        /** 可手动点击的被动技能。 */
        boolean manual;
        /** 完整的选择树（{@code Skill.tree()}：脚本写的加上注解生成的），挂载时建一次。谁能放、目标条件都从这里读。 */
        com.gaodynasty.gdynworld.api.script.SelectionSpec spec = com.gaodynasty.gdynworld.api.script.SelectionSpec.root();
        /** 听令时也自动触发（{@code @Effect(whileObeying)}）。 */
        boolean whileObeying;
        /** 显示在技能栏里（{@code @Effect(button)}）。 */
        boolean button = true;
        /** 技能类型标签。 */
        String[] tags = new String[0];
        /** 交互：菜单里的顺序、排在前面（默认右键）。 */
        int order;
        boolean isDefault;
        /** 被动技能下一次自动触发的游戏时间（按钮上显示倒计时）。 */
        long nextFire;
        // Queue membership only while scheduled. Owned by the level thread.
        int passiveIndex = -1;
        ScriptHost passiveHost;

        boolean broken;
        /** 放出来、还没结束的行为树有几棵（玩家技能在途时不能再放，免得读条期间连按排好几次）。 */
        int inFlight;

        SkillEntry(String key, Attached from, Skill<Object> skill) {
            this.key = key;
            this.from = from;
            this.skill = skill;
        }

    }

    final Object owner;
    final ServerLevel level;
    /** 建成时（或上次就地更新到）的脚本代数。 */
    int generation;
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
                            .add(new Hooks.Link(d, ScriptInherit.target(a.script(), d.path()), Hooks.kindRank(a.type().kind), Hooks.originRank(a.type().origin), order));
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

    // 回调可以同步挂载、卸载或重排脚本。只在重建索引时替换数组，已开始的遍历持有旧数组。
    private Attached[] updates = NONE;

    Attached[] updates() { return updates; }

    boolean activeUpdate(Attached[] snapshot, Attached entry) {
        if (!alive || !entry.rec().on) return false;
        if (snapshot == updates) return true;
        // 同一条存档记录被关掉再开启时，旧实例不能继续执行。
        for (Attached current : updates) if (current == entry) return true;
        return false;
    }

    void index() {
        hasParams = false;
        if (attached.isEmpty()) {
            updates = NONE;
            java.util.Arrays.fill(byHook,NONE);
            return;
        }
        int[] counts = new int[HOOKS];
        int scheduled = 0;
        for (Attached a : attached) {
            if (!a.type().updates.isEmpty()) scheduled++;
            hasParams |= !a.type().params.isEmpty();
            for (int bits=a.type().hooks; bits!=0; bits&=bits-1)
                counts[Integer.numberOfTrailingZeros(bits)]++;
        }
        updates = scheduled == 0 ? NONE : new Attached[scheduled];
        for (int i=0; i<HOOKS; i++)
            byHook[i] = counts[i] == 0 ? NONE : new Attached[counts[i]];
        java.util.Arrays.fill(counts,0);
        int updateIndex = 0;
        for (Attached a : attached) {
            if (!a.type().updates.isEmpty()) updates[updateIndex++] = a;
            for (int bits=a.type().hooks; bits!=0; bits&=bits-1) {
                int i = Integer.numberOfTrailingZeros(bits);
                byHook[i][counts[i]++] = a;
            }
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
}
