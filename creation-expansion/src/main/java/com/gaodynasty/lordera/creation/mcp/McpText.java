package com.gaodynasty.lordera.creation.mcp;

import net.minecraft.locale.Language;

final class McpText {
    static final String PREFIX = "settings.lordera_creation.mcp.";
    private McpText() {}

    static String tr(String key) {
        return Language.getInstance().getOrDefault(PREFIX + key);
    }
}
