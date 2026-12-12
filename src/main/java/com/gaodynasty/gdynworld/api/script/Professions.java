package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 自动职业的框架。核心只管：每个 NPC 一个职业（存档），职业是一张「任务类型 → 偏好倍率」的表，
 * 打分（{@link Consider}）时自动乘上去（最低 {@link #FLOOR}：矿工也能打仗，只是排得靠后）。
 * <b>什么时候转职、经验怎么算</b>全在附属：听 {@link WorkDone} 记经验，够了调 {@link #change}。
 * 玩家在 I 详情里锁定后，自动转职（{@link #change}）不生效，{@link #set} 照样能改。
 * <pre>{@code
 * Professions.register("mymod:miner", "profession.mymod.miner", Map.of(Work.MINE, 2.0, Work.COMBAT, 0.2));
 * WorkDone.on("mymod:miner_xp", e -> { if (e.success() && Work.MINE.equals(e.work()) && ++mined(e.npc()) > 50)
 *         Professions.change(e.npc(), "mymod:miner"); });
 * }</pre>
 * 每个人一开始都是通才（{@link #GENERALIST}，所有任务 1 倍）。
 */
public final class Professions {
    public static final String GENERALIST = "lordera:generalist";
    /** 职业偏好最低按这个算。 */
    public static final double FLOOR = 0.15;

    private record Type(String langKey, Map<String, Double> preference) {}

    private static final Map<String, Type> TYPES = new LinkedHashMap<>();
    private static final Map<String, Consumer<Changed>> LISTENERS = new LinkedHashMap<>();

    /** 职业变了。{@code auto}：自动转的（{@link #change}）还是直接设的（{@link #set}）。 */
    public record Changed(GdynNpc npc, String from, String to, boolean auto) {}

    static final Column.Strings PROFESSION = NpcData.stringColumn("lordera:profession", GENERALIST, ColumnSpec.of().persistent());
    static final Column.Bools LOCKED = NpcData.boolColumn("lordera:profession_locked", false, ColumnSpec.of().persistent());

    static {
        register(GENERALIST, "profession.lordera.generalist", Map.of());
    }

    private Professions() {}

    /** 核心启动时调：让职业的两列在读档前登记。 */
    public static void init() {}

    /** 登记一个职业：任务类型 → 偏好倍率（没写的按 1）。同 ID 再登记覆盖。 */
    public static synchronized void register(String id, String langKey, Map<String, Double> preference) {
        TYPES.put(id, new Type(langKey, Map.copyOf(preference)));
    }

    public static synchronized Map<String, String> all() {
        Map<String, String> out = new LinkedHashMap<>();
        TYPES.forEach((k, v) -> out.put(k, v.langKey));
        return Collections.unmodifiableMap(out);
    }

    public static synchronized String langKey(String id) {
        Type t = TYPES.get(id);
        return t != null ? t.langKey : "profession." + id.replace(':', '.');
    }

    /** 这个职业对这种任务的偏好（没登记的职业、没写的类型都是 1；最低 {@link #FLOOR}）。 */
    public static synchronized double preference(String profession, String work) {
        Type t = TYPES.get(profession);
        Double f = t != null && work != null ? t.preference.get(work) : null;
        return f == null ? 1 : Math.max(FLOOR, f);
    }

    public static String get(GdynNpc npc) {
        return PROFESSION.get(npc);
    }

    public static boolean locked(GdynNpc npc) {
        return LOCKED.get(npc);
    }

    public static void lock(GdynNpc npc, boolean on) {
        LOCKED.set(npc, on);
    }

    /** 直接设（玩家、命令、剧情用；锁定也能改）。 */
    public static void set(GdynNpc npc, String id) {
        apply(npc, id, false);
    }

    /** 自动转职（附属按经验调）：锁定了不转。返回转没转。 */
    public static boolean change(GdynNpc npc, String id) {
        return !locked(npc) && apply(npc, id, true);
    }

    private static boolean apply(GdynNpc npc, String id, boolean auto) {
        String from = get(npc);
        if (from.equals(id)) {
            return false;
        }
        PROFESSION.set(npc, id);
        List<Consumer<Changed>> list;
        synchronized (Professions.class) {
            list = List.copyOf(LISTENERS.values());
        }
        Changed c = new Changed(npc, from, id, auto);
        for (Consumer<Changed> l : list) {
            try {
                l.accept(c);
            } catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().error("profession listener failed", e);
            }
        }
        return true;
    }

    public static synchronized void onChanged(String id, Consumer<Changed> listener) {
        LISTENERS.put(id, listener);
    }

    public static synchronized void removeListener(String id) {
        LISTENERS.remove(id);
    }
}
