package com.gaodynasty.gdynworld.internal.client.uikit.style;

import com.gaodynasty.gdynworld.api.ui.Theme;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内置主题加载与切换器（暮色 {@code dusk}、浅色「纸」{@code paper}、原版方角 {@code vanilla}）。
 */
public final class Themes {
    private static final Map<String, UssParser.Sheet> SHEETS = new LinkedHashMap<>();
    private static final Map<String, Theme> THEMES = new LinkedHashMap<>();
    private static volatile String activeId = "dusk";

    private Themes() {}

    public static List<String> available() {
        return List.of("dusk", "paper", "vanilla", "glass");
    }

    public static String activeId() {
        return activeId;
    }

    public static void setActive(String id) {
        if (id != null && available().contains(id)) {
            activeId = id;
        }
    }

    public static Theme active() {
        return byId(activeId);
    }

    public static UssParser.Sheet activeSheet() {
        return sheetById(activeId);
    }

    public static Theme dusk() { return byId("dusk"); }
    public static Theme paper() { return byId("paper"); }
    public static Theme vanilla() { return byId("vanilla"); }

    public static UssParser.Sheet duskSheet() { return sheetById("dusk"); }
    public static UssParser.Sheet paperSheet() { return sheetById("paper"); }
    public static UssParser.Sheet vanillaSheet() { return sheetById("vanilla"); }

    public static synchronized Theme byId(String id) {
        String key = available().contains(id) ? id : "dusk";
        return THEMES.computeIfAbsent(key, k -> new Theme(k, sheetById(k).vars()));
    }

    public static synchronized UssParser.Sheet sheetById(String id) {
        String key = available().contains(id) ? id : "dusk";
        return SHEETS.computeIfAbsent(key, k -> {
            String raw = loadResource("assets/gdynworld/uikit/themes/" + k + ".uss");
            if (raw == null || raw.isBlank()) raw = fallbackUss(k);
            String base = loadResource("assets/gdynworld/uikit/themes/base.uss");   // 各主题共用，写在前面所以主题能盖掉
            return UssParser.parse(k + ".uss", (base == null ? "" : base + "\n") + raw);
        });
    }

    private static String loadResource(String path) {
        try (InputStream in = Themes.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) return null;
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static String fallbackUss(String id) {
        return switch (id) {
            case "paper" -> ":root { --bg:#F4F3EF; --surface:#FFFFFF; --surface-raised:#ECEAE3; --surface-hover:#E2DFD6; --line:#00000018; --text:#1B1D22; --text-muted:#525763; --accent:#2563EB; --on-accent:#FFFFFF; --good:#15803D; --warn:#B45309; --bad:#B91C1C; }";
            case "vanilla" -> ":root { --bg:#181818; --surface:#2B2B2B; --surface-raised:#3F3F3F; --surface-hover:#525252; --line:#FFFFFF28; --text:#F0F0F0; --text-muted:#B8B8B8; --accent:#55A8FF; --on-accent:#10141A; --good:#55FF88; --warn:#FFCC44; --bad:#FF6666; }";
            default -> ":root { --bg:#101114; --surface:#17181C; --surface-raised:#1F2126; --surface-hover:#2A2D34; --line:#FFFFFF14; --text:#ECEDEF; --text-muted:#9A9EA8; --accent:#6C9EF8; --on-accent:#0B1220; --good:#5FBF8A; --warn:#E0B050; --bad:#E5686A; }";
        };
    }
}
