package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;

/**
 * 住在建筑里的 NPC 的简单信息（它这时是存档数据，不是实体），同步给客户端做悬停信息。
 * {@code faction} 是染料颜色序号，-1 表示没有阵营。{@code columns / values} 是要显示的数据列（下标、值），来自数据表。
 */
public record ResidentInfo(String name, float health, float maxHealth, int[] columns, float[] values, byte faction) {
    public static final StreamCodec<RegistryFriendlyByteBuf, ResidentInfo> CODEC = StreamCodec.of(
            (buf, r) -> {
                buf.writeUtf(r.name, 128);
                buf.writeFloat(r.health);
                buf.writeFloat(r.maxHealth);
                buf.writeVarIntArray(r.columns);
                buf.writeVarInt(r.values.length);
                for (float v : r.values) buf.writeFloat(v);
                buf.writeByte(r.faction);
            },
            buf -> {
                String name = buf.readUtf(128);
                float h = buf.readFloat(), mh = buf.readFloat();
                int[] cols = buf.readVarIntArray(256);
                float[] vals = new float[Math.min(buf.readVarInt(), 256)];
                for (int i = 0; i < vals.length; i++) vals[i] = buf.readFloat();
                return new ResidentInfo(name, h, mh, cols, vals, buf.readByte());
            });

    /** 从住户的存档数据读出来。 */
    public static ResidentInfo of(ServerLevel level, CompoundTag tag) {
        String name = "";
        if (tag.contains("CustomName")) {
            try {
                var c = net.minecraft.network.chat.Component.Serializer.fromJson(tag.getString("CustomName"), level.registryAccess());
                name = c != null ? c.getString() : "";
            } catch (RuntimeException ignored) {
                // 名字坏了就用默认的
            }
        }
        if (name.isEmpty()) {
            name = com.gaodynasty.gdynworld.internal.registry.GdynEntities.NPC.get().getDescription().getString();
        }
        float maxHealth = 20.0F;
        for (var t : tag.getList("attributes", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            CompoundTag a = (CompoundTag) t;
            if (a.getString("id").endsWith("max_health")) {
                maxHealth = (float) a.getDouble("base");
            }
        }
        byte faction = -1;
        if (tag.contains("Faction")) {
            var c = net.minecraft.world.item.DyeColor.byName(tag.getString("Faction"), null);
            faction = (byte) (c != null ? c.getId() : -1);
        } else if (tag.hasUUID("Owner")) {
            var c = com.gaodynasty.gdynworld.internal.faction.Factions.get(level.getServer()).of(tag.getUUID("Owner"));
            faction = (byte) (c != null ? c.getId() : -1);
        }
        // 数值从数据表取（住户在表里有一行），只要声明了显示的列
        java.util.List<Integer> cols = new java.util.ArrayList<>();
        java.util.List<Float> vals = new java.util.ArrayList<>();
        int row = tag.hasUUID("UUID") ? com.gaodynasty.gdynworld.internal.npc.data.NpcTable.rowOf(tag.getUUID("UUID")) : -1;
        float health = row >= 0 ? com.gaodynasty.gdynworld.internal.npc.data.NpcTable.health(row) : tag.getFloat("Health");
        if (row >= 0) {
            for (var c : com.gaodynasty.gdynworld.internal.npc.data.NpcTable.columns()) {
                if (c.spec.display() != null) {
                    cols.add(c.index);
                    vals.add(c.syncValue(row));
                }
            }
        }
        float[] v = new float[vals.size()];
        for (int i = 0; i < v.length; i++) v[i] = vals.get(i);
        return new ResidentInfo(name, health, maxHealth, cols.stream().mapToInt(Integer::intValue).toArray(), v, faction);
    }

    static final StreamCodec<RegistryFriendlyByteBuf, java.util.List<ResidentInfo>> LIST = CODEC.apply(ByteBufCodecs.list(64));
}
