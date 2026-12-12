package com.gaodynasty.gdynworld.api.script;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 任务类型（任务的语义）：挖掘、搬运、战斗、休息……派活打分（{@link Consider}）、职业偏好、经验都按它算。
 * 就是一个字符串 ID，附属可以 {@link #register} 新的。转换写 {@code Process.work(...)}，自主提出的事写 {@code Autonomy.propose(npc, 急迫, 类型, 节点)}。
 * <p>
 * 「劳动」是一组类型（{@link #isLabor}）：精力这类玩法一般只压劳动，不压休息和进食。
 */
public final class Work {
    public static final String MINE = "lordera:mine";
    public static final String CHOP = "lordera:chop";
    public static final String HAUL = "lordera:haul";
    public static final String BUILD = "lordera:build";
    public static final String PRODUCE = "lordera:produce";
    public static final String COMBAT = "lordera:combat";
    public static final String PATROL = "lordera:patrol";
    public static final String HEAL = "lordera:heal";
    public static final String REST = "lordera:rest";
    public static final String EAT = "lordera:eat";
    public static final String SOCIAL = "lordera:social";

    private record Type(String langKey, boolean labor) {}

    private static final Map<String, Type> TYPES = new LinkedHashMap<>();

    static {
        register(MINE, "work.lordera.mine", true);
        register(CHOP, "work.lordera.chop", true);
        register(HAUL, "work.lordera.haul", true);
        register(BUILD, "work.lordera.build", true);
        register(PRODUCE, "work.lordera.produce", true);
        register(COMBAT, "work.lordera.combat", false);
        register(PATROL, "work.lordera.patrol", false);
        register(HEAL, "work.lordera.heal", false);
        register(REST, "work.lordera.rest", false);
        register(EAT, "work.lordera.eat", false);
        register(SOCIAL, "work.lordera.social", false);
    }

    private Work() {}

    /** 登记一种任务类型（同 ID 再登记覆盖）。{@code labor}：算不算劳动。 */
    public static synchronized void register(String id, String langKey, boolean labor) {
        TYPES.put(id, new Type(langKey, labor));
    }

    public static synchronized boolean isLabor(String id) {
        Type t = id != null ? TYPES.get(id) : null;
        return t != null && t.labor;
    }

    /** 显示名的语言键（没登记的按 ID 拼一个）。 */
    public static synchronized String langKey(String id) {
        Type t = TYPES.get(id);
        return t != null ? t.langKey : "work." + id.replace(':', '.');
    }

    /** 全部类型：ID → 语言键。 */
    public static synchronized Map<String, String> all() {
        Map<String, String> out = new LinkedHashMap<>();
        TYPES.forEach((k, v) -> out.put(k, v.langKey));
        return Collections.unmodifiableMap(out);
    }
}
