package com.gaodynasty.gdynworld.internal.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Client settings (config/gdynworld-client.toml), edited from the GdynWorld button in the pause
 * menu. The LLM key stays on this computer: it is never sent to servers or other players.
 */
public final class GdynClientConfig {
    /** How the unit panel shows the basic command buttons (move, stop, dig... and the building commands). */
    public enum BasicButtons {
        DEFAULT, COMPACT, HIDDEN;

        public BasicButtons next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** Request format of the LLM endpoint. */
    public enum LlmApi {
        /** OpenAI chat completions (also DeepSeek, Qwen, Ollama, LM Studio...). */
        OPENAI,
        ANTHROPIC;

        public LlmApi next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** How chatty NPCs are: per-NPC cooldown and the minimum gap between LLM requests. */
    public enum BarkFrequency {
        LOW(90_000, 6_000), MEDIUM(45_000, 3_000), HIGH(20_000, 1_500);

        public final long npcCooldownMillis;
        public final long requestGapMillis;

        BarkFrequency(long npcCooldownMillis, long requestGapMillis) {
            this.npcCooldownMillis = npcCooldownMillis;
            this.requestGapMillis = requestGapMillis;
        }

        public BarkFrequency next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<BasicButtons> BASIC_BUTTONS;
    private static final ModConfigSpec.BooleanValue LLM_ENABLED;
    private static final ModConfigSpec.EnumValue<LlmApi> LLM_API;
    private static final ModConfigSpec.ConfigValue<String> LLM_URL;
    private static final ModConfigSpec.ConfigValue<String> LLM_MODEL;
    private static final ModConfigSpec.ConfigValue<String> LLM_KEY;
    private static final ModConfigSpec.EnumValue<BarkFrequency> BARK_FREQUENCY;
    private static final ModConfigSpec.BooleanValue BARK_BUBBLES;
    private static final ModConfigSpec.BooleanValue BARK_CHAT;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        BASIC_BUTTONS = b.comment("Basic command buttons in the unit panel: DEFAULT (with hotkeys), COMPACT (no hotkey labels), HIDDEN")
                .defineEnum("basicButtons", BasicButtons.DEFAULT);
        b.push("barks");
        LLM_ENABLED = b.comment("Let an LLM write NPC lines (otherwise built-in lines are used)").define("llmEnabled", false);
        LLM_API = b.comment("OPENAI (chat completions; also DeepSeek, Qwen, Ollama...) or ANTHROPIC").defineEnum("llmApi", LlmApi.OPENAI);
        LLM_URL = b.comment("Endpoint base URL, e.g. https://api.openai.com/v1 or http://localhost:11434/v1")
                .define("llmUrl", "https://api.openai.com/v1");
        LLM_MODEL = b.comment("Model name").define("llmModel", "");
        LLM_KEY = b.comment("API key (stays on this computer)").define("llmKey", "");
        BARK_FREQUENCY = b.comment("How often NPCs talk").defineEnum("frequency", BarkFrequency.MEDIUM);
        BARK_BUBBLES = b.comment("Show lines as bubbles above NPCs").define("bubbles", true);
        BARK_CHAT = b.comment("Also log lines in chat").define("chat", false);
        b.pop();
        SPEC = b.build();
    }

    private GdynClientConfig() {}

    private static <T> T get(ModConfigSpec.ConfigValue<T> value, T fallback) {
        return SPEC.isLoaded() ? value.get() : fallback;
    }

    private static <T> void set(ModConfigSpec.ConfigValue<T> value, T v) {
        value.set(v);
        value.save();
    }

    public static BasicButtons basicButtons() {
        return get(BASIC_BUTTONS, BasicButtons.DEFAULT);
    }

    public static void setBasicButtons(BasicButtons value) {
        set(BASIC_BUTTONS, value);
    }

    public static boolean llmEnabled() {
        return get(LLM_ENABLED, false);
    }

    public static void setLlmEnabled(boolean value) {
        set(LLM_ENABLED, value);
    }

    public static LlmApi llmApi() {
        return get(LLM_API, LlmApi.OPENAI);
    }

    public static void setLlmApi(LlmApi value) {
        set(LLM_API, value);
    }

    public static String llmUrl() {
        return get(LLM_URL, "");
    }

    public static void setLlmUrl(String value) {
        set(LLM_URL, value.trim());
    }

    public static String llmModel() {
        return get(LLM_MODEL, "");
    }

    public static void setLlmModel(String value) {
        set(LLM_MODEL, value.trim());
    }

    public static String llmKey() {
        return get(LLM_KEY, "");
    }

    public static void setLlmKey(String value) {
        set(LLM_KEY, value.trim());
    }

    public static BarkFrequency barkFrequency() {
        return get(BARK_FREQUENCY, BarkFrequency.MEDIUM);
    }

    public static void setBarkFrequency(BarkFrequency value) {
        set(BARK_FREQUENCY, value);
    }

    public static boolean barkBubbles() {
        return get(BARK_BUBBLES, true);
    }

    public static void setBarkBubbles(boolean value) {
        set(BARK_BUBBLES, value);
    }

    public static boolean barkChat() {
        return get(BARK_CHAT, false);
    }

    public static void setBarkChat(boolean value) {
        set(BARK_CHAT, value);
    }
}
