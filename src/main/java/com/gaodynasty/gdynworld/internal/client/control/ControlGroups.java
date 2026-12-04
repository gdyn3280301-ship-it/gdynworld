package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 编队（星际 2 风格）：Ctrl+数字 编队，Shift+数字 把选中的加进去，数字 选回（连按两下镜头跳过去）。
 * 一队可以是 NPC 也可以是建筑（和选择一样互斥）。按 UUID 记，存在 {@code gdynworld/groups/<世界>.json}，重进游戏还在。
 * 单位面板上方一排小格子显示有人的编队，点一下选中，双击镜头跳过去。
 */
final class ControlGroups {
    private static final int COUNT = 9;
    private static final int CELL_W = 22, CELL_H = 11;

    private record Group(Set<UUID> npcs, Set<UUID> buildings) {
        boolean isEmpty() {
            return npcs.isEmpty() && buildings.isEmpty();
        }
    }

    private static final Map<Integer, Group> groups = new HashMap<>();
    private static String loadedFor = "";

    private ControlGroups() {}

    /** 这个世界的存档名（单人）或服务器地址（多人），文件名用。 */
    private static String worldKey() {
        Minecraft mc = Minecraft.getInstance();
        String key = mc.getSingleplayerServer() != null ? "sp_" + mc.getSingleplayerServer().getWorldData().getLevelName()
                : mc.getCurrentServer() != null ? "mp_" + mc.getCurrentServer().ip : "unknown";
        return key.replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    private static Path file() {
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("groups").resolve(worldKey() + ".json");
    }

    private static void ensureLoaded() {
        String key = worldKey();
        if (key.equals(loadedFor)) {
            return;
        }
        loadedFor = key;
        groups.clear();
        try {
            Path f = file();
            if (!Files.exists(f)) {
                return;
            }
            JsonObject root = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            for (String k : root.keySet()) {
                JsonObject g = root.getAsJsonObject(k);
                Set<UUID> npcs = new LinkedHashSet<>(), bs = new LinkedHashSet<>();
                g.getAsJsonArray("npcs").forEach(e -> npcs.add(UUID.fromString(e.getAsString())));
                g.getAsJsonArray("buildings").forEach(e -> bs.add(UUID.fromString(e.getAsString())));
                groups.put(Integer.parseInt(k), new Group(npcs, bs));
            }
        } catch (Exception ignored) {
            // 文件坏了就当没有
        }
    }

    private static void save() {
        try {
            JsonObject root = new JsonObject();
            groups.forEach((i, g) -> {
                if (g.isEmpty()) {
                    return;
                }
                JsonObject o = new JsonObject();
                JsonArray n = new JsonArray(), b = new JsonArray();
                g.npcs().forEach(u -> n.add(u.toString()));
                g.buildings().forEach(u -> b.add(u.toString()));
                o.add("npcs", n);
                o.add("buildings", b);
                root.add(String.valueOf(i), o);
            });
            Path f = file();
            Files.createDirectories(f.getParent());
            Files.writeString(f, root.toString(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            // 存不了就算了，只是下次进游戏没了
        }
    }

    private static Set<UUID> selectedNpcUuids() {
        Set<UUID> out = new LinkedHashSet<>();
        for (GdynNpc npc : ControlSelection.npcs()) {
            out.add(npc.getUUID());
        }
        return out;
    }

    private static Set<UUID> selectedBuildings() {
        Set<UUID> out = new LinkedHashSet<>();
        ControlSelection.buildingViews().forEach(v -> out.add(v.id()));
        return out;
    }

    /** Ctrl+数字：现在选中的就是这一队。 */
    static void assign(int group) {
        ensureLoaded();
        groups.put(group, new Group(selectedNpcUuids(), selectedBuildings()));
        save();
    }

    /** Shift+数字：把选中的加进这一队（和队里不是同一类的不加）。 */
    static void add(int group) {
        ensureLoaded();
        Group g = groups.computeIfAbsent(group, k -> new Group(new LinkedHashSet<>(), new LinkedHashSet<>()));
        if (g.buildings().isEmpty()) {
            g.npcs().addAll(selectedNpcUuids());
        }
        if (g.npcs().isEmpty()) {
            g.buildings().addAll(selectedBuildings());
        }
        save();
    }

    /** 数字：选回这一队（还在的）。队空了返回 false。 */
    static boolean recall(int group) {
        ensureLoaded();
        Group g = groups.get(group);
        if (g == null || g.isEmpty()) {
            return false;
        }
        ControlSelection.clear();
        if (!g.npcs().isEmpty()) {
            for (Entity e : entities(g)) {
                ControlSelection.add(e);
            }
        } else {
            for (UUID id : g.buildings()) {
                if (ClientBuildings.building(id) != null) {
                    ControlSelection.addBuilding(id);
                }
            }
        }
        return !ControlSelection.isEmpty() || ControlSelection.hasBuildings();
    }

    private static List<Entity> entities(Group g) {
        List<Entity> out = new ArrayList<>();
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return out;
        }
        for (Entity e : level.entitiesForRendering()) {
            if (e instanceof GdynNpc && e.isAlive() && g.npcs().contains(e.getUUID())) {
                out.add(e);
            }
        }
        return out;
    }

    /** 还活着（在附近）的人数 / 还在的建筑数。 */
    private static int alive(Group g) {
        if (!g.npcs().isEmpty()) {
            return entities(g).size();
        }
        int n = 0;
        for (UUID id : g.buildings()) {
            if (ClientBuildings.building(id) != null) {
                n++;
            }
        }
        return n;
    }

    // ---- 编队栏 ----

    private static long lastClick;
    private static int lastClicked = -1;

    /** 在 (x, bottom) 往上画一排编队格子，返回点到的编队（-1 = 没点到）用的命中区。 */
    static void render(GuiGraphics g, Font font, int x, int bottom, int mouseX, int mouseY) {
        ensureLoaded();
        int cx = x;
        for (int i = 0; i < COUNT; i++) {
            Group grp = groups.get(i);
            if (grp == null || grp.isEmpty()) {
                continue;
            }
            int y = bottom - CELL_H;
            boolean hot = mouseX >= cx && mouseX < cx + CELL_W && mouseY >= y && mouseY < bottom;
            UiDraw.raised(g, cx, y, CELL_W, CELL_H, hot ? UiTheme.BUTTON_HOVER : UiTheme.BODY, 0.95F);
            g.drawString(font, String.valueOf(i + 1), cx + 3, y + 2, 0xFFFFD866, false);
            String n = (grp.buildings().isEmpty() ? "" : "▣") + alive(grp);
            g.drawString(font, n, cx + CELL_W - 2 - font.width(n), y + 2, UiTheme.TEXT_SUBTLE, false);
            cx += CELL_W + 2;
        }
    }

    /** 点编队栏：选中那一队（双击 = 再把镜头移过去，返回 2）。返回 0 = 没点到，1 = 选中了。 */
    static int click(int x, int bottom, double mx, double my) {
        ensureLoaded();
        int cx = x;
        for (int i = 0; i < COUNT; i++) {
            Group grp = groups.get(i);
            if (grp == null || grp.isEmpty()) {
                continue;
            }
            if (mx >= cx && mx < cx + CELL_W && my >= bottom - CELL_H && my < bottom) {
                recall(i);
                long now = net.minecraft.Util.getMillis();
                boolean dbl = lastClicked == i && now - lastClick < 350;
                lastClicked = i;
                lastClick = now;
                return dbl ? 2 : 1;
            }
            cx += CELL_W + 2;
        }
        return 0;
    }
}
