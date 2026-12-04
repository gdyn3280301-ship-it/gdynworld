package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.data.NpcTable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 一个 NPC 在数据表里的那一行，不管它在世界里、住在建筑里还是没加载（{@link Update} 的 {@code DATA / BOTH} 也用它）。
 * <p>
 * 注册数据列（规则脚本里做）：
 * <pre>{@code
 * static final Column.Floats HUNGER = NpcData.floatColumn("lordera_combat:hunger", 20F,
 *         ColumnSpec.of().persistent().display("food", 0xFFE8A849, 20F, "stat.lordera_combat.hunger"));
 * }</pre>
 * 列按 NPC 或行号读写（{@code HUNGER.get(npc)}、{@code HUNGER.forEachRow(...)}），见 {@link Column}。
 */
public final class NpcData {
    private final UUID id;

    private NpcData(UUID id) {
        this.id = id;
    }

    // ---- 注册列 ----

    public static Column.Floats floatColumn(String id, float def, ColumnSpec spec) {
        return NpcTable.register(new Column.Floats(id, spec, def));
    }

    public static Column.Ints intColumn(String id, int def, ColumnSpec spec) {
        return NpcTable.register(new Column.Ints(id, spec, def));
    }

    public static Column.Bools boolColumn(String id, boolean def, ColumnSpec spec) {
        return NpcTable.register(new Column.Bools(id, spec, def));
    }

    /** 对象列：不存档、不同步（运行时缓存之类）。 */
    public static Column.Refs refColumn(String id) {
        return NpcTable.register(new Column.Refs(id, ColumnSpec.of()));
    }

    // ---- 一行 ----

    public static NpcData of(GdynNpc npc) {
        NpcTable.row(npc);
        return new NpcData(npc.getUUID());
    }

    /** 按 UUID 找；数据表里没有就是 null。 */
    @Nullable
    public static NpcData of(UUID id) {
        return NpcTable.exists(id) ? new NpcData(id) : null;
    }

    private int row() {
        return NpcTable.rowOf(id);
    }

    public UUID uuid() {
        return id;
    }

    /** 还在不在（死了就没了）。 */
    public boolean exists() {
        return row() >= 0;
    }

    /** 实体；住在建筑里、没加载时是 null。 */
    @Nullable
    public GdynNpc entity() {
        int r = row();
        return r >= 0 ? NpcTable.entity(r) : null;
    }

    public boolean isEntity() {
        return entity() != null;
    }

    /** 住在哪座建筑（没住就是 null）。 */
    @Nullable
    public BuildingInstance home(ServerLevel level) {
        int r = row();
        UUID h = r >= 0 ? NpcTable.home(r) : null;
        return h != null ? BuildingManager.get(level).get(h) : null;
    }

    /** 位置：实体的位置；住户是所住建筑的中心。 */
    public Vec3 position() {
        int r = row();
        return r >= 0 ? new Vec3(NpcTable.x(r), NpcTable.y(r), NpcTable.z(r)) : Vec3.ZERO;
    }

    public float health() {
        int r = row();
        return r >= 0 ? NpcTable.health(r) : 0;
    }

    public void setHealth(float value) {
        int r = row();
        if (r >= 0) {
            NpcTable.setHealth(r, Math.max(0, value));
        }
    }

    /** 原版属性的值（在场、室内都能读；属性表和实体用的是同一个）。 */
    public double attribute(net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute) {
        int r = row();
        var map = r >= 0 ? NpcTable.attributes(r) : null;
        return map != null && map.hasAttribute(attribute) ? map.getValue(attribute) : 0;
    }

    /** 在场时的原版存档数据（getPersistentData）；不在场时是一份临时的空数据。持久的东西请用数据列。 */
    public CompoundTag persistentData() {
        GdynNpc e = entity();
        return e != null ? e.getPersistentData() : new CompoundTag();
    }
}
