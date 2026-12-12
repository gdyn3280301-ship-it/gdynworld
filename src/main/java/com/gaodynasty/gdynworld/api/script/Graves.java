package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.data.NpcTable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * NPC 死亡记录和复活。原版死亡流程照走；确认死亡以后、清理之前，规则脚本表决要不要留记录（{@link RuleScript#keepRecord}），
 * 有一个说留就留。记录：原 UUID、死亡维度、精确坐标、完整存档数据。
 * <p>
 * 复活（{@link #revive}）用同一个 UUID 重建实体；在场、住在建筑里、还在数据表里的都算「还活着」，不会出现两个。
 */
public final class Graves extends SavedData {
    private static final String NAME = GdynWorld.MOD_ID + "_graves";

    /** 一条记录。 */
    public record Grave(UUID id, ResourceKey<Level> dimension, Vec3 pos, CompoundTag data, long time) {}

    private final Map<UUID, Grave> graves = new LinkedHashMap<>();

    public static Graves get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Graves::new, Graves::load, null), NAME);
    }

    /** 引擎在 NPC 死亡时调。 */
    public void record(GdynNpc npc) {
        CompoundTag data = new CompoundTag();
        npc.saveWithoutId(data);
        graves.put(npc.getUUID(), new Grave(npc.getUUID(), npc.level().dimension(), npc.position(), data, npc.level().getGameTime()));
        setDirty();
    }

    public Collection<Grave> all() {
        return graves.values();
    }

    @Nullable
    public Grave get(UUID id) {
        return graves.get(id);
    }

    /**
     * 从记录复活：同一个 UUID，满血，放在 {@code at}（null 就是死的地方）。还活着（任何形式）或者没有记录时返回空。
     */
    public Optional<GdynNpc> revive(MinecraftServer server, UUID id, @Nullable Vec3 at) {
        Grave g = graves.get(id);
        if (g == null || NpcTable.exists(id)) {
            return Optional.empty();
        }
        for (ServerLevel l : server.getAllLevels()) {
            if (l.getEntity(id) != null) {
                return Optional.empty();
            }
        }
        ServerLevel level = server.getLevel(g.dimension());
        if (level == null) {
            return Optional.empty();
        }
        Vec3 p = at != null ? at : g.pos();
        GdynNpc npc = NpcSpawn.at(level, p).reason(SpawnReason.REVIVE).record(g.data()).keepUuid()
                .yaw(g.data().getList("Rotation", 5).getFloat(0)).spawn();
        if (npc == null) {
            return Optional.empty();
        }
        graves.remove(id);
        setDirty();
        Properties.ownerBack(server, id);
        return Optional.of(npc);
    }

    private static Graves load(CompoundTag tag, HolderLookup.Provider registries) {
        Graves g = new Graves();
        CompoundTag all = tag.getCompound("Graves");
        for (String k : all.getAllKeys()) {
            CompoundTag t = all.getCompound(k);
            UUID id = UUID.fromString(k);
            g.graves.put(id, new Grave(id, ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.parse(t.getString("Dim"))), new Vec3(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z")),
                    t.getCompound("Data"), t.getLong("Time")));
        }
        return g;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag all = new CompoundTag();
        graves.forEach((id, g) -> {
            CompoundTag t = new CompoundTag();
            t.putString("Dim", g.dimension().location().toString());
            t.putDouble("X", g.pos().x);
            t.putDouble("Y", g.pos().y);
            t.putDouble("Z", g.pos().z);
            t.put("Data", g.data());
            t.putLong("Time", g.time());
            all.put(id.toString(), t);
        });
        tag.put("Graves", all);
        return tag;
    }
}
