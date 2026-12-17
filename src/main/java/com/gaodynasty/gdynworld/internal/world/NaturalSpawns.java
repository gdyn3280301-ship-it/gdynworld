package com.gaodynasty.gdynworld.internal.world;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.HookPoints;
import com.gaodynasty.gdynworld.api.script.NaturalSpawn;
import com.gaodynasty.gdynworld.api.script.NpcSpawn;
import com.gaodynasty.gdynworld.api.script.NpcTags;
import com.gaodynasty.gdynworld.api.script.NpcTemplates;
import com.gaodynasty.gdynworld.api.script.SpawnReason;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 包里的自然刷新规则 {@code packs/<包>/spawns/<名字>.json}（规则 ID {@code 包:名字}），按模板刷 NPC。两种方式：
 * <ul>
 *   <li>{@code "mode": "custom"}（默认）：自己的刷怪器，照原版巡逻队、幻翼，每个玩家按 {@code interval} 试一次，
 *       自己的名额（{@code cap} 个 / {@code radius} 格），不占原版怪物名额。</li>
 *   <li>{@code "mode": "vanilla"}：登记进原版刷怪表（{@code category}），原版算位置、光照、名额，刷出来那一刻换成模板 NPC。</li>
 * </ul>
 * 刷之前都过修改点 {@link NaturalSpawn#HOOK}。刷出来的 NPC 带标签 {@code lordera:spawn/<规则ID>}。文件改了自动重读。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class NaturalSpawns {
    private static final Logger LOGGER = LogUtils.getLogger();

    record Pick(String template, int weight) {}

    record Rule(String id, List<Pick> templates, boolean vanilla, MobCategory category, List<ResourceLocation> dimensions,
                Biomes biomes, int weight, int min, int max, int maxLight, String time, int minDistance, int maxDistance,
                int cap, int radius, int interval, double chance, boolean factionSet, @Nullable DyeColor faction, List<String> tags) {
        String tag() {
            return "lordera:spawn/" + id;
        }
    }

    /** 群系条件：ID 或 {@code #标签}，空 = 都行。 */
    record Biomes(List<ResourceLocation> ids, List<TagKey<Biome>> tags) {
        boolean test(Holder<Biome> b) {
            if (ids.isEmpty() && tags.isEmpty()) return true;
            for (var t : tags) if (b.is(t)) return true;
            for (var id : ids) if (b.is(id)) return true;
            return false;
        }

        static Biomes of(@Nullable JsonElement e) {
            List<ResourceLocation> ids = new ArrayList<>();
            List<TagKey<Biome>> tags = new ArrayList<>();
            if (e != null) {
                for (String s : strings(e)) {
                    if (s.startsWith("#")) tags.add(TagKey.create(Registries.BIOME, ResourceLocation.parse(s.substring(1))));
                    else ids.add(ResourceLocation.parse(s));
                }
            }
            return new Biomes(List.copyOf(ids), List.copyOf(tags));
        }
    }

    private static volatile List<Rule> rules = List.of();
    private static final Packs.Watcher WATCH = Packs.watcher();
    private static long stamp = Long.MIN_VALUE;
    private static volatile long lastCheckMs;
    /** 玩家 → 规则 → 下次试的刻。 */
    private static final Map<UUID, Map<String, Long>> NEXT = new HashMap<>();

    private NaturalSpawns() {}

    public static List<Rule> rules() {
        long now = System.currentTimeMillis();
        if (stamp != Long.MIN_VALUE && now - lastCheckMs < 1000L) {
            return rules;
        }
        synchronized (NaturalSpawns.class) {
            if (stamp != Long.MIN_VALUE && now - lastCheckMs < 1000L) {
                return rules;
            }
            lastCheckMs = now;
            if (stamp == Long.MIN_VALUE || WATCH.changed()) {
                long s = Packs.stamp(Packs.SPAWNS, false, ".json");
                if (s != stamp) {
                    stamp = s;
                    rules = load();
                }
            }
            return rules;
        }
    }

    private static List<Rule> load() {
        List<Rule> out = new ArrayList<>();
        for (var root : Packs.roots(Packs.SPAWNS, false)) {
            if (!Files.isDirectory(root.dir())) continue;
            try (var walk = Files.walk(root.dir())) {
                for (Path f : (Iterable<Path>) walk::iterator) {
                    if (!Files.isRegularFile(f) || !f.toString().endsWith(".json") || Packs.ignored(root.dir(), f)) continue;
                    String rel = root.dir().relativize(f).toString().replace('\\', '/');
                    String id = root.namespace() + ":" + rel.substring(0, rel.length() - 5);
                    try {
                        out.add(parse(id, root.namespace(), JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject()));
                    } catch (Exception e) {
                        LOGGER.warn("Bad spawn rule {} ({}): {}", id, f, e.toString());
                    }
                }
            } catch (IOException e) {
                LOGGER.warn("Could not scan spawn rules in {}", root.dir(), e);
            }
        }
        return List.copyOf(out);
    }

    private static Rule parse(String id, String pack, JsonObject o) {
        List<Pick> picks = new ArrayList<>();
        if (o.has("template")) picks.add(new Pick(ref(pack, o.get("template").getAsString()), 1));
        if (o.has("templates")) {
            for (var e : o.getAsJsonArray("templates")) {
                if (e.isJsonPrimitive()) picks.add(new Pick(ref(pack, e.getAsString()), 1));
                else {
                    var t = e.getAsJsonObject();
                    picks.add(new Pick(ref(pack, t.get("id").getAsString()), t.has("weight") ? Math.max(1, t.get("weight").getAsInt()) : 1));
                }
            }
        }
        if (picks.isEmpty()) throw new IllegalArgumentException("needs \"template\" or \"templates\"");
        int[] group = o.has("group") ? ints(o.get("group")) : new int[] {1, 1};
        String mode = str(o, "mode", "custom");
        if (!mode.equals("custom") && !mode.equals("vanilla")) throw new IllegalArgumentException("mode is custom or vanilla");
        MobCategory category = java.util.Arrays.stream(MobCategory.values()).filter(c -> c.getName().equals(str(o, "category", "monster"))).findFirst().orElse(null);
        if (category == null || category == MobCategory.MISC) throw new IllegalArgumentException("bad category");
        List<ResourceLocation> dims = new ArrayList<>();
        if (o.has("dimensions")) strings(o.get("dimensions")).forEach(d -> dims.add(ResourceLocation.parse(d)));
        boolean factionSet = o.has("faction");
        DyeColor faction = factionSet && !o.get("faction").isJsonNull() ? DyeColor.byName(o.get("faction").getAsString(), null) : null;
        if (factionSet && !o.get("faction").isJsonNull() && faction == null) throw new IllegalArgumentException("bad faction color");
        List<String> tags = o.has("tags") ? strings(o.get("tags")) : List.of();
        String time = str(o, "time", "any");
        if (!List.of("any", "day", "night").contains(time)) throw new IllegalArgumentException("time is any, day or night");
        return new Rule(id, List.copyOf(picks), mode.equals("vanilla"), category, List.copyOf(dims), Biomes.of(o.get("biomes")),
                Math.max(1, num(o, "weight", 10)), Math.max(1, group[0]), Math.max(group[0], group[group.length - 1]),
                num(o, "maxLight", -1), time, num(o, "minDistance", 0), num(o, "maxDistance", 0),
                Math.max(1, num(o, "cap", 4)), Math.max(8, num(o, "radius", 64)), Math.max(20, num(o, "interval", 1200)),
                o.has("chance") ? Math.max(0, Math.min(1, o.get("chance").getAsDouble())) : 1.0, factionSet, faction, List.copyOf(tags));
    }

    /** 不带命名空间的模板 ID 当作本包的。 */
    static String ref(String pack, String id) {
        return id.indexOf(':') < 0 ? pack + ":" + id : id;
    }

    static List<String> strings(JsonElement e) {
        List<String> out = new ArrayList<>();
        if (e.isJsonArray()) for (var x : (JsonArray) e) out.add(x.getAsString());
        else out.add(e.getAsString());
        return out;
    }

    private static int[] ints(JsonElement e) {
        if (e.isJsonArray()) {
            var a = e.getAsJsonArray();
            return a.size() == 1 ? new int[] {a.get(0).getAsInt(), a.get(0).getAsInt()} : new int[] {a.get(0).getAsInt(), a.get(1).getAsInt()};
        }
        return new int[] {e.getAsInt(), e.getAsInt()};
    }

    static String str(JsonObject o, String k, String def) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString().toLowerCase(Locale.ROOT) : def;
    }

    static int num(JsonObject o, String k, int def) {
        return o.has(k) ? o.get(k).getAsInt() : def;
    }

    // ---- 条件 ----

    private static boolean fits(Rule r, ServerLevel level, BlockPos pos) {
        if (!r.dimensions.isEmpty() && !r.dimensions.contains(level.dimension().location())) return false;
        if (r.time.equals("day") && !level.isDay() || r.time.equals("night") && level.isDay()) return false;
        if (r.maxLight >= 0 && level.getMaxLocalRawBrightness(pos) > r.maxLight) return false;
        if (r.minDistance > 0 || r.maxDistance > 0) {
            double d = Math.sqrt(pos.distSqr(level.getSharedSpawnPos()));
            if (d < r.minDistance || r.maxDistance > 0 && d > r.maxDistance) return false;
        }
        return r.biomes.test(level.getBiome(pos));
    }

    private static boolean underCap(Rule r, ServerLevel level, Vec3 pos) {
        int n = level.getEntitiesOfClass(GdynNpc.class, new AABB(pos, pos).inflate(r.radius), npc -> NpcTags.has(npc, r.tag())).size();
        return n < r.cap;
    }

    @Nullable
    private static String pickTemplate(Rule r, RandomSource rnd) {
        int total = 0;
        for (Pick p : r.templates) total += p.weight;
        int k = rnd.nextInt(total);
        for (Pick p : r.templates) {
            if ((k -= p.weight) < 0) return p.template;
        }
        return null;
    }

    /** 站得住：脚下是顶面完整的方块，身子两格没有方块和液体。 */
    private static boolean standable(ServerLevel level, BlockPos feet) {
        BlockPos below = feet.below();
        return level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP)
                && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty() && level.getFluidState(feet).isEmpty()
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty();
    }

    /** 过修改点再按模板生成。返回刷出几个。 */
    private static int spawn(Rule r, ServerLevel level, Vec3 at, int count, boolean vanilla) {
        String template = pickTemplate(r, level.random);
        if (template == null) return 0;
        NaturalSpawn ns = HookPoints.wrap(level, NaturalSpawn.HOOK,
                new NaturalSpawn(level, r.id, vanilla, at, template, count, r.factionSet, r.faction));
        if (ns.cancelled() || ns.count() <= 0) return 0;
        if (!NpcTemplates.exists(ns.template())) {
            LOGGER.warn("Spawn rule {} uses missing NPC template {}", r.id, ns.template());
            return 0;
        }
        int n = 0;
        for (int i = 0; i < ns.count(); i++) {
            Vec3 p = ns.pos();
            if (i > 0) {   // 一组里的其余几个就近找能站的地方
                BlockPos b = BlockPos.containing(p.x + level.random.nextInt(7) - 3, p.y, p.z + level.random.nextInt(7) - 3);
                b = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, b);
                if (!standable(level, b) || Math.abs(b.getY() - p.y) > 3) continue;
                p = Vec3.atBottomCenterOf(b);
            }
            var s = NpcSpawn.at(level, p).template(ns.template()).reason(SpawnReason.NATURAL).tag(r.tag())
                    .yaw(level.random.nextFloat() * 360F);
            for (String t : r.tags) s.tag(t);
            if (ns.factionSet()) s.faction(ns.faction());
            if (s.spawn() != null) n++;
        }
        return n;
    }

    // ---- 独立刷怪器 ----

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % 20 != 7) return;
        if (!level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)) return;
        List<Rule> all = rules();
        if (all.isEmpty()) return;
        long now = level.getGameTime();
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) continue;
            Map<String, Long> next = NEXT.computeIfAbsent(player.getUUID(), k -> new HashMap<>());
            for (Rule r : all) {
                if (r.vanilla) continue;
                Long due = next.get(r.id);
                if (due == null) {   // 第一次：错开，别一进服就刷
                    next.put(r.id, now + level.random.nextInt(r.interval) + 1);
                    continue;
                }
                if (now < due) continue;
                next.put(r.id, now + (long) (r.interval * (0.75 + level.random.nextDouble() * 0.5)));
                if (level.random.nextDouble() >= r.chance) continue;
                tryCustom(r, level, player);
            }
        }
    }

    private static void tryCustom(Rule r, ServerLevel level, ServerPlayer player) {
        double angle = level.random.nextDouble() * Math.PI * 2, dist = 24 + level.random.nextDouble() * 40;
        int x = (int) Math.floor(player.getX() + Math.cos(angle) * dist), z = (int) Math.floor(player.getZ() + Math.sin(angle) * dist);
        if (!level.hasChunkAt(new BlockPos(x, 0, z))) return;
        BlockPos feet = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z));
        if (!standable(level, feet) || !fits(r, level, feet)) return;
        Vec3 at = Vec3.atBottomCenterOf(feet);
        if (level.getNearestPlayer(at.x, at.y, at.z, 24, false) != null) return;   // 别刷在玩家眼前
        if (!underCap(r, level, at)) return;
        spawn(r, level, at, r.min + level.random.nextInt(r.max - r.min + 1), false);
    }

    // ---- 原版刷怪 ----

    @SubscribeEvent
    static void onPotentialSpawns(LevelEvent.PotentialSpawns event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        for (Rule r : rules()) {
            if (r.vanilla && r.category == event.getMobCategory() && fitsStatic(r, level, event.getPos())) {
                event.addSpawnerData(new MobSpawnSettings.SpawnerData(GdynEntities.SPAWN_MARKER.get(), r.weight, r.min, r.max));
            }
        }
    }

    /** 登记进刷怪表时只看不会变的条件（维度、群系、距离）；光照、时间在真刷时再看。 */
    private static boolean fitsStatic(Rule r, ServerLevel level, BlockPos pos) {
        if (!r.dimensions.isEmpty() && !r.dimensions.contains(level.dimension().location())) return false;
        if (r.minDistance > 0 || r.maxDistance > 0) {
            double d = Math.sqrt(pos.distSqr(level.getSharedSpawnPos()));
            if (d < r.minDistance || r.maxDistance > 0 && d > r.maxDistance) return false;
        }
        return r.biomes.test(level.getBiome(pos));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onFinalize(FinalizeSpawnEvent event) {
        if (!(event.getEntity() instanceof SpawnMarker marker)) return;
        event.setSpawnCancelled(true);
        marker.discard();
        if (!(event.getLevel().getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = marker.blockPosition();
        MobSpawnType type = event.getSpawnType();
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.CHUNK_GENERATION) return;
        // 原版一次只刷一个：这里也只刷一个，按权重在这个位置能刷的规则里挑
        List<Rule> ok = new ArrayList<>();
        int total = 0;
        for (Rule r : rules()) {
            if (r.vanilla && fits(r, level, pos)) {
                ok.add(r);
                total += r.weight;
            }
        }
        if (ok.isEmpty()) return;
        int k = level.random.nextInt(total);
        for (Rule r : ok) {
            if ((k -= r.weight) < 0) {
                Vec3 at = Vec3.atBottomCenterOf(pos);
                if (underCap(r, level, at)) spawn(r, level, at, 1, true);
                return;
            }
        }
    }

    /** 占位按地面生物选位置（脚下实地、高度图不算树叶）。模组总线事件。 */
    @EventBusSubscriber(modid = GdynWorld.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
    static final class Placement {
        @SubscribeEvent
        static void onPlacements(net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent event) {
            event.register(GdynEntities.SPAWN_MARKER.get(), net.minecraft.world.entity.SpawnPlacementTypes.ON_GROUND,
                    Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, level, reason, pos, random) -> true,
                    net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent.Operation.REPLACE);
        }
    }

    /** 玩家退出时清掉他的计时。 */
    @SubscribeEvent
    static void onLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        NEXT.remove(event.getEntity().getUUID());
    }
}
