package com.gaodynasty.gdynworld.internal.script;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 一个宿主（NPC、建筑、规则、维度）上挂的脚本，存档。每份挂载有全服唯一的持久 ID，自己存参数和状态（冷却等），
 * 重载、入住、读档都跟着走。脚本对象本身不存，重载后按新类型重建，再从这里恢复。
 */
public final class AttachmentList {
    /** 一份挂载。 */
    public static final class Rec {
        public final long id;
        /** 脚本 ID（来源:路径）。 */
        public final String script;
        public boolean on = true;
        /** {@code @Param} 的值（字段名 → 数）。 */
        public final CompoundTag params;
        /** 冷却、技能模式等运行状态。 */
        public final CompoundTag state;

        Rec(long id, String script, CompoundTag params, CompoundTag state) {
            this.id = id;
            this.script = script;
            this.params = params;
            this.state = state;
        }
    }

    private final List<Rec> recs = new ArrayList<>();
    /** 已经处理过「默认启用」的脚本：挂过一次以后，被关掉也不会再自动挂回来。 */
    private final Set<String> defaultsDone = new LinkedHashSet<>();

    public List<Rec> recs() {
        return Collections.unmodifiableList(recs);
    }

    public boolean isEmpty() {
        return recs.isEmpty();
    }

    /** 挂的脚本 ID，按挂载顺序。 */
    public List<String> scripts() {
        return recs.stream().map(r -> r.script).toList();
    }

    @Nullable
    public Rec find(String script) {
        for (Rec r : recs) {
            if (r.script.equals(script)) {
                return r;
            }
        }
        return null;
    }

    /** 挂一份。单开的脚本已经挂过就返回原来那份。 */
    public Rec add(MinecraftServer server, String script, boolean multi) {
        if (!multi) {
            Rec old = find(script);
            if (old != null) {
                return old;
            }
        }
        Rec r = new Rec(ScriptState.get(server).nextId(), script, new CompoundTag(), new CompoundTag());
        recs.add(r);
        return r;
    }

    public boolean remove(long id) {
        return recs.removeIf(r -> r.id == id);
    }

    /** 按给的脚本顺序排挂载（顺序就是改写、钩子的先后）。不在列表里的排在后面。 */
    void reorderInstances(List<Rec> ordered) {
        // Leave hidden records in their original positions.
        var visible = new java.util.HashSet<>(ordered);
        int next = 0;
        for (int i = 0; i < recs.size(); i++) {
            if (visible.contains(recs.get(i))) recs.set(i, ordered.get(next++));
        }
    }

    /** 让挂载正好是这些脚本（编辑器用）：留下的保留原来的挂载（参数、冷却不丢），新的挂上，没有的卸掉。 */
    public void setScripts(MinecraftServer server, List<String> scripts) {
        recs.removeIf(r -> !scripts.contains(r.script));
        for (String s : scripts) {
            add(server, s, false);
        }
    }

    /** 默认启用的脚本：没处理过就挂上并记下。返回挂没挂。 */
    public boolean applyDefault(MinecraftServer server, String script) {
        if (!defaultsDone.add(script)) {
            return false;
        }
        add(server, script, false);
        return true;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (Rec r : recs) {
            CompoundTag t = new CompoundTag();
            t.putLong("Id", r.id);
            t.putString("Script", r.script);
            t.putBoolean("On", r.on);
            t.put("Params", r.params);
            t.put("State", r.state);
            list.add(t);
        }
        tag.put("List", list);
        ListTag done = new ListTag();
        defaultsDone.forEach(s -> done.add(StringTag.valueOf(s)));
        tag.put("Defaults", done);
        return tag;
    }

    public static AttachmentList of(CompoundTag tag) {
        var out = new AttachmentList();
        out.load(tag);
        return out;
    }

    public void load(CompoundTag tag) {
        recs.clear();
        defaultsDone.clear();
        ListTag list = tag.getList("List", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            Rec r = new Rec(t.getLong("Id"), t.getString("Script"), t.getCompound("Params"), t.getCompound("State"));
            r.on = !t.contains("On") || t.getBoolean("On");
            recs.add(r);
        }
        tag.getList("Defaults", Tag.TAG_STRING).forEach(s -> defaultsDone.add(s.getAsString()));
    }
}
