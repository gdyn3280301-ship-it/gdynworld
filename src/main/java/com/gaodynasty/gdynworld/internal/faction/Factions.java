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
 * 阵营使用原版的 16 种染料颜色，各有对应的语言键 {@code faction.gdynworld.<colour>}。用 {@code /lordera faction <colour>} 加入阵营后，
 * 玩家的建筑为阵营主张领地，建筑中可变色的方块也会使用阵营颜色。阵营信息随世界保存。
 */
public final class Factions extends SavedData {
    private static final String NAME = GdynWorld.MOD_ID + "_factions";

    private static final SavedData.Factory<Factions> FACTORY = new SavedData.Factory<>(Factions::new, Factions::load, null);
    private static final String[] SIDES = new String[DyeColor.values().length];
    private static final String[][] PAIRS = new String[SIDES.length][SIDES.length];
    private static final Map<String, DyeColor> COLORS = new HashMap<>();
    static {
        for (DyeColor color : DyeColor.values()) {
            String key = "f:" + color.getName();
            SIDES[color.ordinal()] = key;
            COLORS.put(key, color);
        }
        for (int i = 0; i < SIDES.length; i++) {
            for (int j = 0; j <= i; j++) {
                PAIRS[i][j] = PAIRS[j][i] = orderedPair(SIDES[i], SIDES[j]);
            }
        }
    }

    private final Map<UUID, DyeColor> members = new HashMap<>();

    // Cache the live SavedData, never relation results. A new overworld owns a different storage.
    private record Loaded(java.lang.ref.WeakReference<net.minecraft.world.level.storage.DimensionDataStorage> storage,
                          java.lang.ref.WeakReference<Factions> data) {}
    private static volatile Loaded current;

    public static Factions get(MinecraftServer server) {
        var storage = server.overworld().getDataStorage();
        if (!com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization())
            return storage.computeIfAbsent(FACTORY, NAME);
        var hit = current;
        if (hit != null && hit.storage.refersTo(storage)) {
            Factions cached = hit.data.get();
            if (cached != null) return cached;
        }
        Factions data = storage.computeIfAbsent(FACTORY, NAME);
        current = new Loaded(new java.lang.ref.WeakReference<>(storage), new java.lang.ref.WeakReference<>(data));
        return data;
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
        CompoundTag r = tag.getCompound("Scores");
        for (String key : r.getAllKeys()) {
            f.scores.put(key, clamp(r.getInt(key)));
        }
        return f;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag m = new CompoundTag();
        members.forEach((uuid, color) -> m.putString(uuid.toString(), color.getName()));
        tag.put("Members", m);
        CompoundTag r = new CompoundTag();
        scores.forEach(r::putInt);
        tag.put("Scores", r);
        return tag;
    }

    // ---- 阵营之间的关系 ----

    // 外交积分：每一对阵营一个分数（-100～100），关系由分数推出来。没设过的是默认分（敌对）。
    public static final int MIN = -100, MAX = 100;
    /** 新的一对阵营的默认分。 */
    public static final int DEFAULT_SCORE = -50;
    /** 小于等于这个是敌对，大于等于 {@link #ALLY_AT} 是同盟，中间中立。 */
    public static final int HOSTILE_AT = -30, ALLY_AT = 30;

    /** 两方（归属键）设过的分数，键是排好序的「a|b」。 */
    private final Map<String, Integer> scores = new HashMap<>();

    private static int clamp(int v) {
        return Math.max(MIN, Math.min(MAX, v));
    }

    /** 分数对应的关系。 */
    public static com.gaodynasty.gdynworld.api.script.Relation ofScore(int score) {
        return score <= HOSTILE_AT ? com.gaodynasty.gdynworld.api.script.Relation.HOSTILE
                : score >= ALLY_AT ? com.gaodynasty.gdynworld.api.script.Relation.ALLY : com.gaodynasty.gdynworld.api.script.Relation.NEUTRAL;
    }

    /** 两方的分数（同一方、无主的没有分数，返回 0）。 */
    public int score(@Nullable String a, @Nullable String b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty() || a.equals(b)) {
            return 0;
        }
        return lookup(a, b);
    }

    /** 设两方的分数（夹在 -100～100）。所有改外交的都走这里。 */
    public void setScore(String a, String b, int score) {
        if (a.isEmpty() || b.isEmpty() || a.equals(b)) {
            return;
        }
        int v = clamp(score);
        if (v == DEFAULT_SCORE) {
            scores.remove(pair(a, b));
        } else {
            scores.put(pair(a, b), v);
        }
        setDirty();
    }

    /** 加减分。 */
    public void addScore(String a, String b, int delta) {
        setScore(a, b, score(a, b) + delta);
    }

    private int lookup(String a, String b) {
        return scores.isEmpty() ? DEFAULT_SCORE : scores.getOrDefault(pair(a, b), DEFAULT_SCORE);
    }

    private static String pair(String a, String b) {
        DyeColor left = COLORS.get(a), right = COLORS.get(b);
        return left != null && right != null ? PAIRS[left.ordinal()][right.ordinal()] : orderedPair(a, b);
    }

    private static String orderedPair(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
    }

    /**
     * 两方的关系（归属键，{@code null} / 空串是无主）：同一方 SELF；有一边无主 NONE；设过的按设的；其余敌对。
     * 一次哈希查表，随便调。
     */
    public com.gaodynasty.gdynworld.api.script.Relation relation(@Nullable String a, @Nullable String b) {
        boolean noA = a == null || a.isEmpty(), noB = b == null || b.isEmpty();
        if (noA && noB) {
            return com.gaodynasty.gdynworld.api.script.Relation.NEUTRAL;   // 两个都无阵营：中立
        }
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return com.gaodynasty.gdynworld.api.script.Relation.NONE;
        }
        if (a.equals(b)) {
            return com.gaodynasty.gdynworld.api.script.Relation.SELF;
        }
        if (a.startsWith("p:") && b.startsWith("p:")) {
            return com.gaodynasty.gdynworld.api.script.Relation.NEUTRAL;   // 两个都没加入阵营的玩家之间：中立
        }
        return ofScore(lookup(a, b));
    }

    /** 直接设成某种关系（OP 命令）：同盟 50、中立 0、敌对 -50。 */
    public void setRelation(String a, String b, com.gaodynasty.gdynworld.api.script.Relation r) {
        setScore(a, b, switch (r) {
            case ALLY -> 50;
            case NEUTRAL -> 0;
            default -> DEFAULT_SCORE;
        });
    }

    /** 所有设过分数的对的关系（同步给客户端）。 */
    public Map<String, com.gaodynasty.gdynworld.api.script.Relation> relations() {
        Map<String, com.gaodynasty.gdynworld.api.script.Relation> out = new HashMap<>();
        scores.forEach((k, v) -> out.put(k, ofScore(v)));
        return out;
    }

    /** 阵营的归属键。 */
    public static String sideOf(DyeColor color) {
        return SIDES[color.ordinal()];
    }

    @Nullable
    /** 阵营数据每改一次加一（NPC 每刻只比这个数，变了才重新查自己的阵营色）。 */
    private static volatile int version;

    public static int version() {
        return version;
    }

    @Override
    public void setDirty() {
        super.setDirty();
        version++;
    }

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
     * 土地和建筑物属于谁：玩家的派系，如果他们有一个 ("f:red"),否则玩家独自 ("p:&lt;uuid&gt;").
     */
    public String ownerKey(@Nullable UUID player) {
        DyeColor c = of(player);
        return c != null ? sideOf(c) : "p:" + player;
    }

    public static Component name(DyeColor color) {
        return Component.translatable("faction.gdynworld." + color.getName());
    }

    /** RGB一个派别的颜色(原版染色)。 */
    public static int rgb(DyeColor color) {
        return color.getTextureDiffuseColor() & 0xFFFFFF;
    }
}
