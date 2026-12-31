package com.gaodynasty.gdynworld.internal.script;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One reload generation. Resolve names and defaults once, then reconcile by
 * attachment identity so unaffected instances keep their timers and state. */
final class AttachmentReload {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    final int[] counts = new int[2];
    private final int generation;
    private final Map<String, ScriptType> lookup;
    private final List<ScriptType> defaults = new ArrayList<>();

    AttachmentReload(Map<String, ScriptType> types, int generation) {
        this.generation = generation;
        lookup = new HashMap<>(types);
        for (ScriptType type : types.values()) {
            lookup.putIfAbsent(type.id, type);
            if (type.defaultOn) defaults.add(type);
        }
    }

    private boolean unchanged(ScriptHost host, AttachmentList list, ScriptType.Kind kind) {
        int index = 0;
        for (var rec : list.recs()) {
            if (!rec.on) continue;
            ScriptType type = lookup.get(rec.script);
            if (type == null || !kind.accepts(type.kind)) continue;
            if (index == host.attached.size()) return false;
            var current = host.attached.get(index++);
            if (current.rec() != rec || current.type() != type) return false;
        }
        return index == host.attached.size();
    }

    /** 一个宿主就地更新。返回挂载动没动。 */
    boolean update(ScriptHost host, AttachmentList list, ScriptType.Kind kind, boolean rebindAnyway) {
        counts[1]++;
        for (ScriptType t : defaults) {
            if (kind.defaults(t.kind)) list.applyDefault(host.level.getServer(), t.id);
        }
        if (unchanged(host, list, kind)) {
            host.generation = generation;
            if (rebindAnyway) ScriptRuntime.rebindHost(host);
            return false;
        }
        List<ScriptHost.Attached> fresh = new ArrayList<>();
        reconcile(host, list, kind, fresh);
        host.generation = generation;
        ScriptRuntime.rebindHost(host);
        counts[0]++;
        long now = host.level.getGameTime();
        for (ScriptHost.SkillEntry entry : host.skills) {
            if (fresh.contains(entry.from)) PassiveSkills.schedule(host, entry, now);
        }
        for (ScriptHost.Attached a : fresh) {
            if (!a.type().has(ScriptType.ATTACH)) continue;
            try {
                ScriptLifecycle.attach(a, host);
            } catch (Throwable t) {
                LOGGER.error("Script {} failed in onAttach", a.type().name, t);
            }
        }
        return true;
    }

    /** 按挂载列表和这一代的类型对一遍：类型换了的、不该挂的摘掉，缺的挂上（挂上的放进 {@code fresh}），按列表顺序排。 */
    private void reconcile(ScriptHost host, AttachmentList list, ScriptType.Kind kind, List<ScriptHost.Attached> fresh) {
        List<AttachmentList.Rec> want = new ArrayList<>();
        for (AttachmentList.Rec rec : list.recs()) {
            ScriptType type = lookup.get(rec.script);
            if (rec.on && type != null && kind.accepts(type.kind)) want.add(rec);
        }
        Set<AttachmentList.Rec> wanted = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        wanted.addAll(want);
        Set<AttachmentList.Rec> kept = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        List<ScriptHost.Attached> gone = new ArrayList<>();
        for (ScriptHost.Attached a : host.attached) {
            if (wanted.contains(a.rec()) && lookup.get(a.rec().script) == a.type()) kept.add(a.rec());
            else gone.add(a);
        }
        List<AttachmentList.Rec> add = new ArrayList<>();
        for (AttachmentList.Rec rec : want) if (!kept.contains(rec)) add.add(rec);
        ScriptRuntime.indexSkills(host, false);   // 技能索引按重绑时的实际挂载重建
        for (ScriptHost.Attached a : gone) detachInstance(host, a);
        for (AttachmentList.Rec rec : add) {
            ScriptHost.Attached a = ScriptRuntime.attachOne(host, host.level, rec, lookup.get(rec.script));
            if (a != null) fresh.add(a);
        }
        Map<AttachmentList.Rec, Integer> order = new java.util.IdentityHashMap<>();
        for (AttachmentList.Rec rec : want) order.put(rec, order.size());
        host.attached.sort(java.util.Comparator.comparingInt(a -> order.getOrDefault(a.rec(), Integer.MAX_VALUE)));
    }

    /** 摘掉宿主上的一份挂载：调它的 onDetach，放回参数槽位，冷却存回挂载实例，摘掉它的技能。 */
    private static void detachInstance(ScriptHost host, ScriptHost.Attached a) {
        ScriptLifecycle.detachOne(host, a);
        for (java.util.Iterator<ScriptHost.SkillEntry> it = host.skills.iterator(); it.hasNext(); ) {
            ScriptHost.SkillEntry e = it.next();
            if (e.from != a) continue;
            a.rec().state.put("cd." + e.defId, e.skill.saveCooldown());
            PassiveSkills.cancel(e);
            e.broken = true;
            e.skill.attributes().release();
            it.remove();
        }
        host.attached.remove(a);
    }
}
