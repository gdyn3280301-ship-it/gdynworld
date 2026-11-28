package com.gaodynasty.gdynworld.internal.faction;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Factions: the 16 vanilla dye colours, each with a name of its own (lang key
 * {@code faction.gdynworld.<colour>}). A player joins one with {@code /gdyn faction <colour>}; their
 * buildings then claim land for the faction, and colour-variable blocks in them take its colour.
 * Saved with the world.
 */
public final class Factions extends SavedData {
    private static final String NAME = GdynWorld.MOD_ID + "_factions";

    private final Map<UUID, DyeColor> members = new HashMap<>();

    public static Factions get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(Factions::new, Factions::load, null), NAME);
    }

    private static Factions load(CompoundTag tag, HolderLookup.Provider registries) {
        Factions f = new Factions();
        CompoundTag m = tag.getCompound("Members");
        for (String key : m.getAllKeys()) {
            try {
                f.members.put(UUID.fromString(key), DyeColor.byName(m.getString(key), DyeColor.WHITE));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return f;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag m = new CompoundTag();
        members.forEach((uuid, color) -> m.putString(uuid.toString(), color.getName()));
        tag.put("Members", m);
        return tag;
    }

    @Nullable
    public DyeColor of(@Nullable UUID player) {
        return player != null ? members.get(player) : null;
    }

    public void set(UUID player, @Nullable DyeColor color) {
        if (color == null) {
            members.remove(player);
        } else {
            members.put(player, color);
        }
        setDirty();
    }

    /**
     * Who land and buildings belong to: the player's faction if they have one ("f:red"), otherwise
     * the player alone ("p:&lt;uuid&gt;").
     */
    public String ownerKey(@Nullable UUID player) {
        DyeColor c = of(player);
        return c != null ? "f:" + c.getName() : "p:" + player;
    }

    public static Component name(DyeColor color) {
        return Component.translatable("faction.gdynworld." + color.getName());
    }

    /** RGB of a faction's colour (vanilla dye colour). */
    public static int rgb(DyeColor color) {
        return color.getTextureDiffuseColor() & 0xFFFFFF;
    }
}
