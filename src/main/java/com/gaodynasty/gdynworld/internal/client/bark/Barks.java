package com.gaodynasty.gdynworld.internal.client.bark;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * NPC lines ("barks"), client side.
 * <p>
 * Lines are never generated per call. They come from a cache grouped by
 * <b>personality × event × morale band × language</b>; when a group runs low (or has been used a
 * lot), one request asks the LLM for a batch of 8 new lines in the background. Until then, and
 * whenever no LLM is set up or it fails, built-in lines from the lang files are used. So barks are
 * instant, cost a few dozen requests an hour at most, and never stall the game.
 * <p>
 * Who talks: one unit per order (like StarCraft's acknowledgements), only units near the camera,
 * each with its own cooldown; LLM requests have a global minimum gap. What is sent: only the
 * personality, the event and the morale band (no names, positions or player data).
 */
public final class Barks {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final double HEAR_RANGE = 48.0;
    private static final int BATCH = 8;
    private static final int MAX_PER_GROUP = 24;
    private static final RandomSource RANDOM = RandomSource.create();

    /** Fixed personality per NPC (from its UUID), so the same NPC always sounds the same. */
    private static final String[] PERSONALITIES = {"timid", "bold", "chatty", "taciturn", "grumpy", "cheerful"};
    private static final Map<String, String> PERSONALITY_TEXT = Map.of(
            "timid", "胆小怕事、说话小心翼翼", "bold", "豪爽大胆、嗓门大", "chatty", "话痨、爱碎碎念",
            "taciturn", "寡言少语、惜字如金", "grumpy", "脾气暴躁、爱抱怨", "cheerful", "乐天开朗、爱开玩笑");
    private static final Map<String, String> MORALE_TEXT = Map.of(
            "high", "士气高昂：积极领命，带点豪气", "normal", "士气平稳：正常应答",
            "low", "士气低落：会抱怨、拖拖拉拉", "broken", "士气崩溃：满腹不满，甚至想逃跑");
    private static final Map<String, String> EVENT_TEXT = Map.ofEntries(
            Map.entry("order_move", "领主命令他去某个地方"), Map.entry("order_attack", "领主命令他去攻击敌人"),
            Map.entry("order_dig", "领主命令他去挖掘"), Map.entry("order_build", "领主命令他去盖房子/砌墙"),
            Map.entry("order_hold", "领主命令他原地坚守"), Map.entry("order_enter", "领主让他住进屋子"),
            Map.entry("hurt", "他刚被打伤了"), Map.entry("kill", "他刚打死了一个敌人"),
            Map.entry("hungry", "他饿了"));

    private record Group(List<String> lines, int[] uses) {}

    private static final Map<String, Group> CACHE = new HashMap<>();
    private static final Map<Integer, Long> LAST_SPOKE = new HashMap<>();
    private static boolean loaded;
    private static boolean requesting;
    private static long lastRequest;

    private Barks() {}

    // ---- triggers ----

    /** One unit of the selection acknowledges an order (StarCraft style): the first selected that can talk. */
    public static void order(List<GdynNpc> units, String event) {
        for (GdynNpc npc : units) {
            if (say(npc, event)) {
                return;
            }
        }
    }

    /** The NPC says something about {@code event}, if it may talk now. Returns true if it did. */
    public static boolean say(GdynNpc npc, String event) {
        if (!GdynClientConfig.barkBubbles() && !GdynClientConfig.barkChat()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameRenderer == null || mc.gameRenderer.getMainCamera().getPosition().distanceTo(npc.position()) > HEAR_RANGE) {
            return false;
        }
        long now = net.minecraft.Util.getMillis();
        Long last = LAST_SPOKE.get(npc.getId());
        if (last != null && now - last < GdynClientConfig.barkFrequency().npcCooldownMillis) {
            return false;
        }
        String group = groupKey(npc, event);
        String line = take(group);
        refillIfNeeded(group, npc, event);
        if (line == null) {
            line = builtIn(event, moraleBand(npc));
        }
        if (line == null) {
            return false;
        }
        LAST_SPOKE.put(npc.getId(), now);
        BarkBubbles.show(npc, line);
        if (GdynClientConfig.barkChat()) {
            mc.gui.getChat().addMessage(Component.translatable("gui.gdynworld.bark.chat", npc.getDisplayName(), line));
        }
        return true;
    }

    // ---- grouping ----

    static String personality(GdynNpc npc) {
        return PERSONALITIES[Math.floorMod(npc.getUUID().hashCode(), PERSONALITIES.length)];
    }

    static String moraleBand(GdynNpc npc) {
        float m = npc.morale() / GdynNpc.MAX_MORALE;
        return m >= 0.75F ? "high" : m >= 0.45F ? "normal" : m >= 0.2F ? "low" : "broken";
    }

    private static String language() {
        return Minecraft.getInstance().getLanguageManager().getSelected();
    }

    private static String groupKey(GdynNpc npc, String event) {
        return personality(npc) + "|" + event + "|" + moraleBand(npc) + "|" + language();
    }

    // ---- built-in lines (lang files) ----

    @Nullable
    private static String builtIn(String event, String band) {
        List<String> options = new ArrayList<>();
        for (String prefix : new String[] {"bark.gdynworld." + event + "." + band + ".", "bark.gdynworld." + event + "."}) {
            for (int i = 1; I18n.exists(prefix + i); i++) {
                options.add(I18n.get(prefix + i));
            }
            if (!options.isEmpty()) {
                break;
            }
        }
        return options.isEmpty() ? null : options.get(RANDOM.nextInt(options.size()));
    }

    // ---- cache ----

    @Nullable
    private static String take(String key) {
        load();
        Group g = CACHE.get(key);
        if (g == null || g.lines().isEmpty()) {
            return null;
        }
        g.uses()[0]++;
        return g.lines().get(RANDOM.nextInt(g.lines().size()));
    }

    /** Low on lines (or worn out): ask the LLM for a batch, at most one request at a time and not too often. */
    private static void refillIfNeeded(String key, GdynNpc npc, String event) {
        if (!GdynClientConfig.llmEnabled() || !LlmClient.configured() || requesting) {
            return;
        }
        Group g = CACHE.get(key);
        boolean needed = g == null || g.lines().size() < BATCH || g.uses()[0] > g.lines().size() * 3;
        long now = net.minecraft.Util.getMillis();
        if (!needed || now - lastRequest < GdynClientConfig.barkFrequency().requestGapMillis) {
            return;
        }
        requesting = true;
        lastRequest = now;
        String personality = personality(npc), band = moraleBand(npc);
        requestBatch(personality, event, band).whenComplete((lines, error) -> Minecraft.getInstance().execute(() -> {
            requesting = false;
            if (error != null || lines.isEmpty()) {
                LOGGER.debug("Bark batch failed: {}", error != null ? error.toString() : "empty");
                return;
            }
            Group group = CACHE.computeIfAbsent(key, k -> new Group(new ArrayList<>(), new int[1]));
            for (String line : lines) {
                if (!group.lines().contains(line)) {
                    group.lines().add(line);
                }
            }
            while (group.lines().size() > MAX_PER_GROUP) {
                group.lines().remove(0); // oldest lines go first
            }
            group.uses()[0] = 0;
            save();
        }));
    }

    static java.util.concurrent.CompletableFuture<List<String>> requestBatch(String personality, String event, String band) {
        String languageName = Minecraft.getInstance().getLanguageManager().getLanguage(language()) != null
                ? Minecraft.getInstance().getLanguageManager().getLanguage(language()).name() : language();
        String system = "你在为一款 Minecraft 模组里的 NPC 写简短的口头台词。NPC 是一位领主手下的村民兼士兵，生活在方块世界里，"
                + "称呼玩家为「大人」或「领主」。每句话只有一句，口语化，最多 20 个汉字（英文最多 12 个单词），"
                + "不加引号、不解释、不用表情符号、不提及 AI 或游戏机制。只输出一个 JSON 字符串数组。";
        String user = "用" + languageName + "写 " + BATCH + " 句互不相同的台词。\n"
                + "性格：" + PERSONALITY_TEXT.getOrDefault(personality, personality) + "\n"
                + "士气：" + MORALE_TEXT.getOrDefault(band, band) + "\n"
                + "场合：" + EVENT_TEXT.getOrDefault(event, event);
        return LlmClient.complete(system, user, 400).thenApply(Barks::parseLines);
    }

    /** The model's reply as lines: a JSON array if there is one, otherwise one line per row. */
    static List<String> parseLines(String text) {
        List<String> out = new ArrayList<>();
        int a = text.indexOf('['), b = text.lastIndexOf(']');
        if (a >= 0 && b > a) {
            try {
                JsonArray array = JsonParser.parseString(text.substring(a, b + 1)).getAsJsonArray();
                array.forEach(e -> out.add(clean(e.getAsString())));
            } catch (Exception ignored) {
                out.clear();
            }
        }
        if (out.isEmpty()) {
            for (String row : text.split("\\R")) {
                out.add(clean(row.replaceFirst("^\\s*(\\d+[.、)]|[-*•])\\s*", "")));
            }
        }
        out.removeIf(s -> s.isBlank() || s.length() > 60);
        return out;
    }

    private static String clean(String s) {
        return s.trim().replaceAll("^[\"“「『']+|[\"”」』']+$", "").trim();
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("gdynworld").resolve("bark_lines.json");
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            Path f = file();
            if (Files.exists(f)) {
                var json = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
                json.entrySet().forEach(e -> {
                    List<String> lines = new ArrayList<>();
                    e.getValue().getAsJsonArray().forEach(l -> lines.add(l.getAsString()));
                    CACHE.put(e.getKey(), new Group(lines, new int[1]));
                });
            }
        } catch (Exception e) {
            LOGGER.warn("Could not read bark cache", e);
        }
    }

    private static void save() {
        try {
            var json = new com.google.gson.JsonObject();
            CACHE.forEach((k, g) -> {
                JsonArray a = new JsonArray();
                g.lines().forEach(a::add);
                json.add(k, a);
            });
            Files.createDirectories(file().getParent());
            Files.writeString(file(), json.toString(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("Could not save bark cache", e);
        }
    }

    /** For the settings screen's test button: one tiny request. */
    public static java.util.concurrent.CompletableFuture<String> testConnection() {
        long start = System.currentTimeMillis();
        return LlmClient.complete("Reply with the single word OK.", "Ping", 10)
                .thenApply(reply -> LlmClient.shorten(reply.trim()) + " (" + (System.currentTimeMillis() - start) + " ms)");
    }

    static float clamp01(float v) {
        return Mth.clamp(v, 0.0F, 1.0F);
    }

    static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
