package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 选择树的节点值和服务端提供的发令玩家。 */
public final class SelectedArgs {
    public static final SelectedArgs EMPTY = new SelectedArgs(Map.of());

    private final Map<String, List<Object>> values;
    private final @Nullable ServerPlayer player;

    public SelectedArgs(Map<String, List<Object>> values) {
        this(values, null);
    }

    private SelectedArgs(Map<String, List<Object>> values, @Nullable ServerPlayer player) {
        this.values = values;
        this.player = player;
    }

    public static SelectedArgs of(Map<String, List<Object>> values) {
        return of(values, null);
    }

    static SelectedArgs of(Map<String, List<Object>> values, @Nullable ServerPlayer player) {
        return new SelectedArgs(new LinkedHashMap<>(values), player);
    }

    /** 发出技能请求的玩家。没有玩家来源的调用返回 null。 */
    public @Nullable ServerPlayer player() {
        return player;
    }

    public boolean has(String id) {
        return values.containsKey(id) && !values.get(id).isEmpty();
    }

    public List<LivingEntity> entities(String id) {
        List<LivingEntity> out = new ArrayList<>();
        for (Object o : values.getOrDefault(id, List.of())) {
            if (o instanceof LivingEntity e) {
                out.add(e);
            }
        }
        return out;
    }

    @Nullable
    public LivingEntity entity(String id) {
        List<LivingEntity> l = entities(id);
        return l.isEmpty() ? null : l.get(0);
    }

    @Nullable
    public BuildingInstance building(String id) {
        for (Object o : values.getOrDefault(id, List.of())) {
            if (o instanceof BuildingInstance b) {
                return b;
            }
        }
        return null;
    }

    @Nullable
    public Vec3 point(String id) {
        for (Object o : values.getOrDefault(id, List.of())) {
            if (o instanceof Vec3 v) {
                return v;
            }
        }
        return null;
    }

    /** 选的已有任务的 ID。 */
    @Nullable
    public UUID task(String id) {
        for (Object o : values.getOrDefault(id, List.of())) {
            if (o instanceof UUID u) {
                return u;
            }
        }
        return null;
    }

    public String string(String id) {
        for (Object o : values.getOrDefault(id, List.of())) {
            if (o instanceof String s) {
                return s;
            }
        }
        return "";
    }

    /** 模式节点选的是不是这个值。 */
    public boolean is(String id, String value) {
        return string(id).equals(value);
    }

    public Map<String, List<Object>> raw() {
        return Collections.unmodifiableMap(values);
    }
}
