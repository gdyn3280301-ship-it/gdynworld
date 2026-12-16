package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 脚本按键空位：原版只认启动时登记的按键，所以先登记一批 {@code key.gdynworld.script_N}，客户端脚本按 ID 占一个
 * （{@code ClientKeys.define}）。占过的位记在本机 {@code config/gdynworld-keys.json}，玩家在「选项 → 按键」里改过的键原版照常存。
 * 已用加上要留的空位（同一个文件的 {@code spare}，默认 4）超过现在的数量时，下次启动按这个数登记；用完这次占不到。
 */
public final class ScriptKeys {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String CATEGORY = "key.categories." + GdynWorld.MOD_ID + ".script";
    private static final List<KeyMapping> SLOTS = new ArrayList<>();
    /** 脚本按键 ID → 空位号（跟着本机存）。 */
    private static final Map<String, Integer> ASSIGNED = new HashMap<>();
    private static int size = 16;
    /** 已用之外留几个空的。 */
    private static int spare = 4;

    private ScriptKeys() {}

    static void register(RegisterKeyMappingsEvent event) {
        load();
        for (int i = 0; i < size; i++) {
            KeyMapping k = new KeyMapping("key." + GdynWorld.MOD_ID + ".script_" + i, InputConstants.UNKNOWN.getValue(), CATEGORY);
            SLOTS.add(k);
            event.register(k);
            ScriptLanguage.alias(k.getName(), "key." + GdynWorld.MOD_ID + ".script_empty", "-");
        }
        ASSIGNED.forEach((id, i) -> name(i, id));
    }

    /** 占一个（同一个 ID 一直是同一个位）。第一次占时按脚本给的默认键设好。没空位了返回 null。 */
    @Nullable
    public static KeyMapping claim(String id, int defaultKey, @Nullable IKeyConflictContext context) {
        Integer i = ASSIGNED.get(id);
        boolean fresh = i == null;
        if (fresh) {
            for (int n = 0; n < SLOTS.size(); n++) {
                if (!ASSIGNED.containsValue(n)) {
                    i = n;
                    break;
                }
            }
            if (i == null) {
                int next = ASSIGNED.size() + 1 + spare;
                LOGGER.warn("Out of script key slots ({}), {} not bound; next start has {}", size, id, next);
                save(next);
                return null;
            }
            ASSIGNED.put(id, i);
            save(ASSIGNED.size() + spare);
        }
        KeyMapping k = SLOTS.get(i);
        InputConstants.Key def = defaultKey < 0 ? InputConstants.UNKNOWN : InputConstants.Type.KEYSYM.getOrCreate(defaultKey);
        if (!def.equals(k.getDefaultKey())) {
            k.defaultKey = def;
            if (fresh || k.getKey().equals(InputConstants.UNKNOWN)) {
                k.setKey(def);   // 新占的位：当前键也设成默认（玩家以后改的原版自己存）
                KeyMapping.resetMapping();
                Minecraft.getInstance().options.save();
            }
        }
        k.setKeyConflictContext(context != null ? context : KeyConflictContext.IN_GAME);
        name(i, id);
        return k;
    }

    private static void name(int i, String id) {
        String path = id.replace(':', '.').replace('/', '.');
        ScriptLanguage.alias("key." + GdynWorld.MOD_ID + ".script_" + i, "key." + path, id);
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("gdynworld-keys.json");
    }

    private static void load() {
        try {
            if (Files.exists(file())) {
                JsonObject o = GSON.fromJson(Files.readString(file()), JsonObject.class);
                size = Math.max(1, o.has("size") ? o.get("size").getAsInt() : size);
                spare = Math.max(0, o.has("spare") ? o.get("spare").getAsInt() : spare);
                if (o.has("ids")) {
                    o.getAsJsonObject("ids").entrySet().forEach(e -> {
                        int i = e.getValue().getAsInt();
                        if (i >= 0 && i < size) {
                            ASSIGNED.put(e.getKey(), i);
                        }
                    });
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Could not read {}", file(), e);
        }
    }

    private static void save(int nextSize) {
        JsonObject o = new JsonObject();
        o.addProperty("size", Math.max(size, nextSize));
        o.addProperty("spare", spare);
        JsonObject ids = new JsonObject();
        ASSIGNED.forEach(ids::addProperty);
        o.add("ids", ids);
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(o));
        } catch (Exception e) {
            LOGGER.warn("Could not write {}", file(), e);
        }
    }
}
