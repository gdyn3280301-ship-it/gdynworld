package com.gaodynasty.gdynworld.api.script;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个界面视图的数据：服务端的规则脚本在 {@code RuleScript.view} 里填，客户端的排版脚本（{@code ClientUi.panel}）读出来排版。
 * 只放这个界面要的东西（数、字符串、语言键、子列表），不放整个实体。
 * <pre>{@code
 * out.put("health", npc.getHealth()).put("task", npc.taskLabel());
 * ViewData row = out.add("columns");   // 子列表的一项
 * row.put("label", "column.mymod.mana").put("value", 12).put("max", 20);
 * }</pre>
 */
public final class ViewData {
    public static final ViewData EMPTY = new ViewData(new CompoundTag());

    private final CompoundTag tag;

    public ViewData() {
        this(new CompoundTag());
    }

    public ViewData(CompoundTag tag) {
        this.tag = tag;
    }

    public ViewData put(String key, double value) {
        tag.putDouble(key, value);
        return this;
    }

    public ViewData put(String key, int value) {
        tag.putInt(key, value);
        return this;
    }

    public ViewData put(String key, boolean value) {
        tag.putBoolean(key, value);
        return this;
    }

    public ViewData put(String key, String value) {
        tag.putString(key, value == null ? "" : value);
        return this;
    }

    /** 往子列表 {@code key} 里加一项，返回这一项让你接着填。 */
    public ViewData add(String key) {
        ListTag list = tag.getList(key, Tag.TAG_COMPOUND);
        if (!tag.contains(key, Tag.TAG_LIST)) {
            tag.put(key, list);
        }
        CompoundTag item = new CompoundTag();
        list.add(item);
        return new ViewData(item);
    }

    public boolean has(String key) {
        return tag.contains(key);
    }

    public double number(String key) {
        return tag.getDouble(key);
    }

    public int integer(String key) {
        return tag.getInt(key);
    }

    public boolean flag(String key) {
        return tag.getBoolean(key);
    }

    public String text(String key) {
        return tag.getString(key);
    }

    public List<ViewData> list(String key) {
        ListTag l = tag.getList(key, Tag.TAG_COMPOUND);
        List<ViewData> out = new ArrayList<>(l.size());
        for (int i = 0; i < l.size(); i++) {
            out.add(new ViewData(l.getCompound(i)));
        }
        return out;
    }

    public boolean isEmpty() {
        return tag.isEmpty();
    }

    /** 引擎用：网络传输。 */
    public CompoundTag tag() {
        return tag;
    }
}
