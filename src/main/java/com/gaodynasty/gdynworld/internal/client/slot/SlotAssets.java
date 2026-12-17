package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.asset.ClientAssets;
import com.gaodynasty.gdynworld.internal.slot.content.ContentSlots;
import com.gaodynasty.gdynworld.internal.slot.content.ContentSpec;
import com.gaodynasty.gdynworld.internal.slot.content.SlotBlock;
import com.gaodynasty.gdynworld.internal.slot.content.SlotItem;
import com.gaodynasty.gdynworld.internal.slot.content.SpecialItems;
import com.gaodynasty.gdynworld.internal.slot.content.ArmorSlots;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.fluid.FluidSlots;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.renderer.texture.MipmapGenerator;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 按绑定生成内存资源包（{@code MemoryPack}）的内容，变了就让它生效：
 * <ol>
 *   <li>外置文件（{@code local:} 引用）先下齐（{@link ClientAssets}，按哈希缓存在本机）；最多等 10 秒，没到的先用透明贴图顶上，到了再来一次。</li>
 *   <li>和现在的内容比：完全一样什么都不做；只有贴图像素变了（尺寸、透明轮廓、是不是动画都没变）就<b>原地改图集</b>
 *       （新贴图连同各级 mipmap 直接写进方块图集里那一格，不重载、不卡）；其余（新绑定、换模型、换尺寸……）重载一次资源。</li>
 * </ol>
 * 物品平面贴图的厚度边是原版烘焙时按透明轮廓生成的，所以轮廓变了也得重载。3D 几何体物品和着色器特效不进图集，贴图直接换（不重载）。
 * <p>包里的东西按<b>内容 ID 和外置文件路径</b>命名，不按空位：空位的模型和方块状态是固定占位，画的时候由 {@link SlotModels}
 * 按绑定转发。所以换世界、空位重新分配只换转发目标，不重载。生成的内容和上次的取并集（上限 {@value #UNION_LIMIT} 条），
 * 回到去过的世界也不用重载；只有出现没见过的 ID、贴图或模型改了才重载一次。
 */
public final class SlotAssets {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String NS = GdynWorld.MOD_ID;
    /** 合并连续变化：最后一次变化后等这么多刻再算。 */
    private static final int DEBOUNCE = 10;
    /** 外置文件最多等多少刻。 */
    private static final int WAIT_LIMIT = 200;

    private static final int CACHE_MAGIC = 0x4C455343; // "LESC"
    private static final int CACHE_VERSION = 2;
    /** 并集最多留这么多条，超了只留这次的。 */
    private static final int UNION_LIMIT = 4096;
    private static volatile Map<ResourceLocation, byte[]> content;
    private static boolean dirty;
    private static int quietTicks, waitedTicks;
    /** 上次因为没下完而先用了占位的：文件到了再算一次。 */
    private static boolean incomplete;
    /**
     * 上一次生成时有外置文件还没读到 / 下到，先沿用了上次包里同一条的内容（键不变，不重载）；它到了再生成一次，
     * 像素变了走原地写图集。只改 GLB、脚本逻辑时外置贴图可能被挤出内存缓存、或排在大文件下载后面，没有这条会等
     * {@link #WAIT_LIMIT} 后换成占位贴图、改了模型 JSON，白重载两次资源。
     */
    private static boolean stale;
    private static final int STALE_INTERVAL = 40, STALE_RETRIES = 30;
    private static int staleRetries;
    /** 上次画区块时方块空位的绑定（ID 和朝向）；变了要重建区块网格。 */
    private static String blockSignature = "";

    private SlotAssets() {}

    /** 现在资源包的内容（首次启动优先预载上次本地快照，进同一存档时免去二次重载；缺失或槽位数变动时回退默认占位）。 */
    static Map<ResourceLocation, byte[]> content() {
        Map<ResourceLocation, byte[]> c = content;
        if (c == null) {
            c = loadCache();
            if (c == null) {
                c = build(new boolean[2], Map.of());
            }
            content = c;
        }
        return c;
    }

    /** 绑定或外置文件变了（任何线程）。 */
    public static void markDirty() {
        Minecraft.getInstance().execute(() -> {
            dirty = true;
            quietTicks = 0;
            SlotModels.invalidate();   // 物品马上按新绑定找模型
        });
    }

    /** 外置文件下好了一份。 */
    public static void onAssetArrived() {
        if (incomplete || stale) {
            incomplete = stale = false;
            markDirty();
        }
    }

    /** 每个客户端刻。 */
    static void tick() {
        if (!dirty || ++quietTicks < DEBOUNCE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            dirty = false;
            return;   // 不在世界里（主菜单/退服清空阶段）：保留现有已烘焙模型与缓存，避免退服白重载一次
        }
        if (mc.getOverlay() instanceof LoadingOverlay) {
            return;   // 正在重载资源：等它完
        }
        boolean[] missing = new boolean[2];   // [0] 新文件还没到（要等）；[1] 沿用了上次的内容
        Map<ResourceLocation, byte[]> next = build(missing, content());
        if (missing[0] && ++waitedTicks < WAIT_LIMIT) {
            return;   // 还在下载：下一刻再看（请求已经发出去了）
        }
        incomplete = missing[0];
        stale = missing[1];
        waitedTicks = 0;
        dirty = false;
        if (stale && ++staleRetries <= STALE_RETRIES) {
            dirty = true;   // 大文件下载占着请求名额时它可能没被要到、也就不会有「到了」的通知：隔一会儿再看
            quietTicks = DEBOUNCE - STALE_INTERVAL;
        } else if (!stale) {
            staleRetries = 0;
        }
        boolean reloaded = apply(merge(content(), next));
        SlotModels.invalidate();
        String signature = blockSignature();
        if (!signature.equals(blockSignature)) {
            blockSignature = signature;
            if (!reloaded) {
                mc.levelRenderer.allChanged();   // 区块网格里是旧绑定的面
            }
        }
    }

    /** 这次生成的盖在上次的上面；太多了只留这次的。 */
    private static Map<ResourceLocation, byte[]> merge(Map<ResourceLocation, byte[]> now, Map<ResourceLocation, byte[]> next) {
        Map<ResourceLocation, byte[]> m = new HashMap<>(now);
        m.putAll(next);
        return m.size() > UNION_LIMIT ? next : Map.copyOf(m);
    }

    private static String blockSignature() {
        StringBuilder sb = new StringBuilder();
        for (SlotBlock b : ContentSlots.blocks()) {
            if (b.boundId != null) {
                sb.append(b.pool.prefix()).append(b.index).append('=').append(b.boundId)
                        .append(b.spec != null && b.spec.facing() ? "^" : "")
                        .append(b.spec != null ? b.spec.stages().size() : 0).append(';');
            }
        }
        return sb.toString();
    }

    // ---- 生效 ----

    /** 让 {@code next} 生效；重载了资源返回 true。 */
    private static boolean apply(Map<ResourceLocation, byte[]> next) {
        Map<ResourceLocation, byte[]> now = content();
        if (sameContent(now, next)) {
            return false;
        }
        boolean patched = tryPatchAtlas(now, next);
        content = next;
        if (!incomplete && !stale) {
            saveCache(next);
        }
        if (patched) {
            return false;
        }
        LOGGER.info("New script item / block resources: reloading resources");
        Minecraft.getInstance().reloadResourcePacks();
        return true;
    }

    private static Path cacheFile() {
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("asset_cache").resolve("slot_pack_cache.bin");
    }

    private static String poolSignature() {
        StringBuilder sb = new StringBuilder();
        for (var pool : com.gaodynasty.gdynworld.internal.slot.SlotPool.all()) {
            sb.append(pool.key).append('=').append(pool.size()).append(';');
        }
        return sb.toString();
    }

    @Nullable
    private static Map<ResourceLocation, byte[]> loadCache() {
        Path file = cacheFile();
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != CACHE_MAGIC || in.readInt() != CACHE_VERSION) {
                return null;
            }
            if (!poolSignature().equals(in.readUTF())) {
                return null;
            }
            int count = in.readInt();
            if (count <= 0 || count > 100_000) {
                return null;
            }
            Map<ResourceLocation, byte[]> map = new HashMap<>(count * 2);
            for (int i = 0; i < count; i++) {
                ResourceLocation id = ResourceLocation.tryParse(in.readUTF());
                int len = in.readInt();
                if (id == null || len < 0 || len > 16 * 1024 * 1024) {
                    return null;
                }
                byte[] bytes = in.readNBytes(len);
                if (bytes.length != len) {
                    return null;
                }
                map.put(id, bytes);
            }
            LOGGER.info("Preloaded cached script resource pack ({} entries)", map.size());
            return map;
        } catch (Throwable t) {
            LOGGER.debug("Ignoring stale or unreadable script resource pack cache", t);
            return null;
        }
    }

    private static void saveCache(Map<ResourceLocation, byte[]> data) {
        Path file = cacheFile();
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))) {
                out.writeInt(CACHE_MAGIC);
                out.writeInt(CACHE_VERSION);
                out.writeUTF(poolSignature());
                out.writeInt(data.size());
                for (var e : data.entrySet()) {
                    out.writeUTF(e.getKey().toString());
                    byte[] bytes = e.getValue();
                    out.writeInt(bytes.length);
                    out.write(bytes);
                }
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Throwable t) {
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (Throwable ignored) {
                LOGGER.debug("Could not write script resource pack cache", t);
            }
        }
    }

    private static boolean sameContent(Map<ResourceLocation, byte[]> a, Map<ResourceLocation, byte[]> b) {
        if (!a.keySet().equals(b.keySet())) {
            return false;
        }
        for (var e : a.entrySet()) {
            if (!Arrays.equals(e.getValue(), b.get(e.getKey()))) {
                return false;
            }
        }
        return true;
    }

    /** 只有贴图像素变了时原地写进图集；做不到返回 false（一张都不改）。 */
    private static boolean tryPatchAtlas(Map<ResourceLocation, byte[]> now, Map<ResourceLocation, byte[]> next) {
        if (!now.keySet().equals(next.keySet())) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        TextureAtlas atlas;
        try {
            atlas = mc.getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS);
        } catch (Throwable t) {
            return false;
        }
        Map<TextureAtlasSprite, NativeImage> uploads = new HashMap<>();
        List<ResourceLocation> released = new java.util.ArrayList<>();
        try {
            for (var e : next.entrySet()) {
                ResourceLocation key = e.getKey();
                byte[] old = now.get(key);
                if (Arrays.equals(old, e.getValue())) {
                    continue;
                }
                String path = key.getPath();
                if (path.startsWith("textures/models/armor/") && path.endsWith(".png")) {
                    released.add(key);   // 不进图集：放掉，下次画时重读
                    continue;
                }
                if (!path.startsWith("textures/") || !path.endsWith(".png")) {
                    return false;   // 模型、方块状态、动画描述变了
                }
                if (now.containsKey(key.withPath(path + ".mcmeta"))) {
                    return false;   // 动画贴图：帧数可能变了
                }
                ResourceLocation spriteId = key.withPath(path.substring("textures/".length(), path.length() - ".png".length()));
                TextureAtlasSprite sprite = atlas.getSprite(spriteId);
                SpriteContents sc = sprite.contents();
                if (!sc.name().equals(spriteId)) {
                    return false;   // 图集里没有（没被用到）
                }
                NativeImage img = NativeImage.read(new ByteArrayInputStream(e.getValue()));
                uploads.put(sprite, img);
                if (img.getWidth() != sc.width() || img.getHeight() != sc.height()
                        || path.startsWith("textures/item/") && !sameAlphaMask(old, img)) {
                    return false;
                }
            }
            atlas.bind();
            for (var u : uploads.entrySet()) {
                SpriteContents sc = u.getKey().contents();
                NativeImage[] oldMips = sc.byMipLevel;
                sc.byMipLevel = MipmapGenerator.generateMipLevels(new NativeImage[] {u.getValue()}, oldMips.length - 1);
                u.getKey().uploadFirstFrame();
                for (NativeImage m : oldMips) {
                    m.close();
                }
            }
            released.forEach(mc.getTextureManager()::release);
            LOGGER.info("Script textures patched in place: {}", uploads.size() + released.size());
            uploads.clear();
            return true;
        } catch (IOException ex) {
            return false;
        } finally {
            uploads.values().forEach(NativeImage::close);   // 没用上的（失败时）
        }
    }

    /** 透明轮廓一样吗（平面物品的厚度边按它烘焙）。 */
    private static boolean sameAlphaMask(byte[] oldPng, NativeImage now) {
        try (NativeImage old = NativeImage.read(new ByteArrayInputStream(oldPng))) {
            if (old.getWidth() != now.getWidth() || old.getHeight() != now.getHeight()) {
                return false;
            }
            for (int y = 0; y < now.getHeight(); y++) {
                for (int x = 0; x < now.getWidth(); x++) {
                    if ((old.getPixelRGBA(x, y) >>> 24 == 0) != (now.getPixelRGBA(x, y) >>> 24 == 0)) {
                        return false;
                    }
                }
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    // ---- 生成 ----

    private static Map<ResourceLocation, byte[]> build(boolean[] missing, Map<ResourceLocation, byte[]> previous) {
        Map<ResourceLocation, byte[]> out = new HashMap<>();
        Builder b = new Builder(out, missing, previous);
        out.put(rl("textures/item/slot_empty.png"), EMPTY_PNG);
        for (SlotItem item : ContentSlots.items()) {
            b.item(item);
        }
        for (var kind : SpecialItems.Kind.values()) {
            for (int i = 0; i < kind.pool.size(); i++) {
                b.putJson("models/item/" + kind.pool.prefix + i + ".json", PLACEHOLDER_ITEM);
            }
        }
        for (var item : SpecialItems.bindings()) {
            b.specialItem(item);
        }
        b.armorTextures();
        b.soundNames();
        for (int slot = 0; slot < FluidSlots.POOL.size(); slot++) b.fluid(slot);
        for (SlotBlock block : ContentSlots.blocks()) {
            b.block(block);
        }
        return Map.copyOf(out);
    }

    /** 外置贴图在方块图集里的名字（按文件路径，哪个空位、什么种类都一样）。 */
    static ResourceLocation extSprite(String path) {
        return rl("item/ext/" + path);
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(NS, path);
    }

    private static byte[] json(JsonObject o) {
        return o.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static final byte[] EMPTY_PNG;
    /** 空位物品自己的模型：没绑定或 ID 的模型还没烘焙时画这个。 */
    private static final String PLACEHOLDER_ITEM = """
            {"parent":"minecraft:item/generated","textures":{"layer0":"gdynworld:item/slot_empty"}}""";

    static {
        byte[] png;
        try (NativeImage img = new NativeImage(16, 16, true)) {
            png = img.asByteArray();
        } catch (IOException e) {
            png = new byte[0];
        }
        EMPTY_PNG = png;
    }

    private record Builder(Map<ResourceLocation, byte[]> out, boolean[] missing, Map<ResourceLocation, byte[]> previous) {
        /**
         * 外置文件内容；没有这个文件返回 null。还没读到 / 下完时去要：上次包里有它生成的那一条（{@code key}）就先沿用那份
         * （生成结果和上次一样，不触发重载），否则记下要等。
         */
        @Nullable
        byte[] ext(String path, @Nullable ResourceLocation key) {
            if (!ClientAssets.exists(path)) {
                return null;
            }
            byte[] d = ClientAssets.bytes(path);
            if (d == null) {
                byte[] kept = key == null ? null : previous.get(key);
                if (kept != null) {
                    missing[1] = true;
                    return kept;
                }
                missing[0] = true;
            }
            return d;
        }

        /** 贴图引用：外置的拷进包里（{@code textures/item/ext/路径.png}，有动画描述一起），返回包里的 ID；内置原样。 */
        String texture(String ref) {
            if (!com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(ref)) {
                return ref;
            }
            String path = com.gaodynasty.gdynworld.internal.pack.Packs.refKey(ref);
            ResourceLocation id = extSprite(path);
            ResourceLocation pngKey = rl("textures/" + id.getPath() + ".png"), metaKey = rl("textures/" + id.getPath() + ".png.mcmeta");
            byte[] png = ext(path + ".png", pngKey);
            if (png == null) {
                return NS + ":item/slot_empty";
            }
            out.put(pngKey, png);
            byte[] meta = ext(path + ".png.mcmeta", metaKey);
            if (meta != null) {
                out.put(metaKey, meta);
            }
            return id.toString();
        }

        /** 外置 Java 模型 json：改写里面的外置贴图和父模型后拷进包里（{@code models/ext/路径.json}），返回模型 ID；读不到返回 null。 */
        @Nullable
        String model(String ref, int depth) {
            String path = com.gaodynasty.gdynworld.internal.pack.Packs.refKey(ref);
            // 沿用上次时拿到的是改写过的 json：里面的引用已经不是外置的，再改写一遍结果不变
            byte[] data = ext(path + ".json", rl("models/ext/" + path + ".json"));
            if (data == null || depth > 8) {
                return null;
            }
            try {
                JsonObject o = JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject();
                if (o.has("textures")) {
                    JsonObject tex = o.getAsJsonObject("textures");
                    for (String k : List.copyOf(tex.keySet())) {
                        JsonElement v = tex.get(k);
                        if (v.isJsonPrimitive() && com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(v.getAsString())) {
                            tex.addProperty(k, texture(v.getAsString()));
                        }
                    }
                }
                if (o.has("parent") && com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(o.get("parent").getAsString())) {
                    String parent = model(o.get("parent").getAsString(), depth + 1);
                    o.addProperty("parent", parent != null ? parent : "minecraft:item/generated");
                }
                String id = "ext/" + path;
                out.put(rl("models/" + id + ".json"), json(o));
                return NS + ":" + id;
            } catch (RuntimeException e) {
                LOGGER.warn("Script model {} is not valid JSON", ref, e);
                return null;
            }
        }

        /** OBJ：拷 .obj 和它引用的 .mtl（mtl 里的 {@code local:} 贴图改写），返回 OBJ 加载器的模型 json。 */
        JsonObject obj(String ref) {
            JsonObject o = new JsonObject();
            String path = ref.substring(ref.indexOf(':') + 1);
            if (!com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(ref)) {
                o.addProperty("loader", "neoforge:obj");
                o.addProperty("model", ref);
                return o;
            }
            String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/') + 1) : "";
            String base = "models/ext/" + dir;
            byte[] objData = ext(path + ".obj", rl(base + path.substring(dir.length()) + ".obj"));
            if (objData == null) {
                o.addProperty("parent", "minecraft:item/generated");
                o.add("textures", tex("layer0", NS + ":item/slot_empty"));
                return o;
            }
            String text = new String(objData, StandardCharsets.UTF_8);
            out.put(rl(base + path.substring(dir.length()) + ".obj"), objData);
            for (String line : text.split("\\R")) {
                if (line.startsWith("mtllib ")) {
                    String lib = line.substring(7).trim();
                    byte[] mtl = ext(dir + lib, rl(base + lib));
                    if (mtl != null) {
                        StringBuilder sb = new StringBuilder();
                        for (String m : new String(mtl, StandardCharsets.UTF_8).split("\\R")) {
                            String[] words = m.trim().split("\\s+");
                            String last = words[words.length - 1];
                            int at = words.length > 1 && com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(last) ? m.lastIndexOf(last) : -1;
                            sb.append(at >= 0 ? m.substring(0, at) + texture(last) : m).append('\n');
                        }
                        out.put(rl(base + lib), sb.toString().getBytes(StandardCharsets.UTF_8));
                    }
                }
            }
            o.addProperty("loader", "neoforge:obj");
            o.addProperty("model", NS + ":" + base + path.substring(dir.length()) + ".obj");
            o.addProperty("flip_v", true);
            o.addProperty("parent", "minecraft:block/block");
            return o;
        }

        // ---- 物品 ----

        void item(SlotItem item) {
            putJson("models/item/item_slot_" + item.index + ".json", PLACEHOLDER_ITEM);
            String p = SlotModels.idPath(item.boundId);
            ContentSpec s = item.spec;
            if (p == null || s == null) {
                return;
            }
            out.put(rl("models/" + SlotModels.itemBase(p) + ".json"), json(itemBase(s)));
            if (SlotModels.custom(s)) {
                out.put(rl("models/" + SlotModels.itemFx(p) + ".json"), json(builtin(s)));
            }
        }

        void specialItem(SpecialItems.Binding item) {
            String p = SlotModels.idPath(item.id());
            if (p == null) {
                return;
            }
            String name = SlotModels.special(item.kind(), p);
            var kind = item.kind();
            ContentSpec spec = item.spec();
            JsonObject model = spec == null || spec.textures().isEmpty() && spec.look() == ContentSpec.FLAT
                    ? flat(List.of(NS + ":item/slot_empty"), false, false, "") : itemBase(spec);
            var overrides = new JsonArray();
            var frames = item.data().getList("frames", net.minecraft.nbt.Tag.TAG_STRING);
            switch (kind) {
                case BOW, CROSSBOW -> {
                    boolean bow = kind == SpecialItems.Kind.BOW;
                    for (int i = 0; i < 3; i++) {
                        String fallback = "minecraft:item/" + (bow ? "bow" : "crossbow") + "_pulling_" + i;
                        if (i < frames.size()) {
                            String frame = name + "_pulling_" + i;
                            out.put(rl("models/" + frame + ".json"),
                                    json(flat(List.of(texture(frames.getString(i))), false, false, "")));
                            fallback = NS + ":" + frame;
                        }
                        JsonObject predicate = new JsonObject();
                        predicate.addProperty("pulling", 1);
                        if (i > 0) predicate.addProperty("pull", bow ? (i == 1 ? 0.65 : 0.9) : (i == 1 ? 0.58 : 1.0));
                        addOverride(overrides, predicate, fallback);
                    }
                    if (!bow) {
                        JsonObject charged = new JsonObject();
                        charged.addProperty("charged", 1);
                        addOverride(overrides, charged, "minecraft:item/crossbow_arrow");
                        JsonObject firework = charged.deepCopy();
                        firework.addProperty("firework", 1);
                        addOverride(overrides, firework, "minecraft:item/crossbow_firework");
                    }
                }
                case SHIELD -> {
                    if (!frames.isEmpty()) {
                        JsonObject blocking = new JsonObject();
                        blocking.addProperty("blocking", 1);
                        String frame = name + "_blocking";
                        out.put(rl("models/" + frame + ".json"),
                                json(flat(List.of(texture(frames.getString(0))), false, false, "")));
                        addOverride(overrides, blocking, NS + ":" + frame);
                    }
                }
                case SPAWN_EGG -> {
                    if (spec == null || spec.textures().isEmpty() && spec.look() == ContentSpec.FLAT) {
                        model = new JsonObject();
                        model.addProperty("parent", "minecraft:item/template_spawn_egg");
                    }
                }
                default -> {}
            }
            if (!overrides.isEmpty()) model.add("overrides", overrides);
            out.put(rl("models/" + name + ".json"), json(model));
        }

        private void addOverride(JsonArray overrides, JsonObject predicate, String model) {
            var row = new JsonObject();
            row.add("predicate", predicate);
            row.addProperty("model", model);
            overrides.add(row);
        }

        void fluid(int slot) {
            String name = FluidSlots.name(slot);
            var settings = FluidSlots.settings(slot);
            for (ResourceLocation ref : List.of(settings.still(), settings.flowing())) {
                if (com.gaodynasty.gdynworld.internal.pack.Packs.externalNamespace(ref.getNamespace())) texture(ref.toString());
            }
            // 独立的液面蒙版，颜色由物品染色回调逐次读取，换色不重新烘焙桶模型。
            putJson("models/item/" + name + "_bucket.json", """
                    {"parent":"minecraft:item/generated","textures":{"layer0":"minecraft:item/bucket",
                    "layer1":"neoforge:item/mask/bucket_fluid"}}
                    """);
            putJson("blockstates/" + name + ".json", """
                    {"variants":{"":{"model":"gdynworld:block/%s"}}}
                    """.formatted(name));
            putJson("models/block/" + name + ".json", """
                    {"textures":{"particle":"minecraft:block/water_still"}}
                    """);
        }

        private void putJson(String path, String value) {
            out.put(rl(path), value.getBytes(StandardCharsets.UTF_8));
        }

        /** 盔甲穿在身上的贴图不进图集（原版按需读），按外置路径命名（{@link ArmorSlots#textureId}）。 */
        void armorTextures() {
            var kind = AdditionalSlots.Kind.ARMOR;
            for (int i = 0; i < ArmorSlots.POOL.size(); i++) {
                var layers = AdditionalSlots.data(kind, i).getList("layers", net.minecraft.nbt.Tag.TAG_STRING);
                for (int j = 0; j < layers.size(); j++) {
                    String ref = layers.getString(j);
                    if (!com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(ref)) continue;
                    String model = ArmorSlots.textureId(ref).getPath();
                    for (int layer = 1; layer <= 2; layer++) {
                        ResourceLocation key = rl("textures/models/armor/" + model + "_layer_" + layer + ".png");
                        byte[] png = ext(com.gaodynasty.gdynworld.internal.pack.Packs.refKey(ref) + "_layer_" + layer + ".png", key);
                        if (png != null) out.put(key, png);
                    }
                }
            }
        }

        /** 声音名按整个池子列（固定内容，换绑定不重载）。 */
        void soundNames() {
            var pool = com.gaodynasty.gdynworld.internal.slot.sound.SoundSlots.POOL;
            var names = new JsonObject();
            for (int i = 0; i < pool.size(); i++) {
                var entry = new JsonObject();
                // Native command completion reads the sound-manager index; audio comes from ClientSounds.
                entry.add("sounds", new JsonArray());
                names.add(pool.prefix + i, entry);
            }
            if (!names.isEmpty()) out.put(rl("sounds.json"), json(names));
        }

        private JsonObject itemBase(ContentSpec s) {
            return switch (s.look()) {
                case ContentSpec.FLAT, ContentSpec.HANDHELD -> flat(s.textures().stream().map(this::texture).toList(),
                        s.look() == ContentSpec.HANDHELD, s.emissive(), s.renderType());
                case ContentSpec.MODEL -> {
                    String parent = com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(s.model()) ? model(s.model(), 0) : s.model();
                    JsonObject o = new JsonObject();
                    o.addProperty("parent", parent != null ? parent : "minecraft:item/generated");
                    if (parent == null) {
                        o.add("textures", tex("layer0", NS + ":item/slot_empty"));
                    }
                    yield o;
                }
                case ContentSpec.OBJ -> obj(s.model());
                default -> flat(List.of(NS + ":item/slot_empty"), false, false, "");   // 几何体：普通模型用不上
            };
        }

        private JsonObject flat(List<String> layers, boolean handheld, boolean emissive, String renderType) {
            JsonObject o = new JsonObject();
            o.addProperty("parent", handheld ? "minecraft:item/handheld" : "minecraft:item/generated");
            JsonObject t = new JsonObject();
            for (int i = 0; i < layers.size(); i++) {
                t.addProperty("layer" + i, layers.get(i));
            }
            if (layers.isEmpty()) {
                t.addProperty("layer0", NS + ":item/slot_empty");
            }
            o.add("textures", t);
            if (emissive || !renderType.isEmpty()) {
                o.addProperty("loader", "neoforge:item_layers");
                int n = Math.max(1, layers.size());
                if (emissive) {
                    JsonObject data = new JsonObject(), byLayer = new JsonObject();
                    for (int i = 0; i < n; i++) {
                        JsonObject full = new JsonObject();
                        full.addProperty("block_light", 15);
                        full.addProperty("sky_light", 15);
                        byLayer.add(Integer.toString(i), full);
                    }
                    data.add("layers", byLayer);
                    o.add("neoforge_data", data);
                }
                if (!renderType.isEmpty()) {
                    JsonObject rt = new JsonObject();
                    JsonArray all = new JsonArray();
                    for (int i = 0; i < n; i++) {
                        all.add(i);
                    }
                    rt.add("minecraft:" + renderType, all);
                    o.add("render_types", rt);
                }
            }
            return o;
        }

        /** 交给自定义渲染器（{@link SlotItemRenderer}）画：3D 几何体、着色器特效。 */
        private JsonObject builtin(ContentSpec s) {
            JsonObject o = new JsonObject();
            o.addProperty("parent", "minecraft:builtin/entity");
            boolean flatLook = s.look() == ContentSpec.FLAT || s.look() == ContentSpec.HANDHELD;
            o.addProperty("gui_light", flatLook ? "front" : "side");
            JsonElement customDisplay = null;
            if (s.look() == ContentSpec.MODEL && com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(s.model())) {
                String srcPath = com.gaodynasty.gdynworld.internal.pack.Packs.refKey(s.model());
                byte[] raw = ext(srcPath + ".json", rl("models/ext/" + srcPath + ".json"));
                if (raw != null) {
                    try {
                        JsonObject src = JsonParser.parseString(new String(raw, StandardCharsets.UTF_8)).getAsJsonObject();
                        if (src.has("display")) {
                            customDisplay = src.get("display");
                        }
                    } catch (RuntimeException ignored) {
                    }
                }
            }
            o.add("display", customDisplay != null ? customDisplay : JsonParser.parseString(s.look() == ContentSpec.FLAT ? GENERATED_DISPLAY
                    : s.look() == ContentSpec.HANDHELD ? HANDHELD_DISPLAY : BLOCK_DISPLAY));
            return o;
        }

        // ---- 方块 ----

        void block(SlotBlock block) {
            String name = block.pool.prefix() + block.index;
            // 空位自己的：固定占位（朝向由 SlotModels 在转发时转）
            putJson("models/block/" + name + ".json", """
                    {"parent":"minecraft:block/cube_all","textures":{"all":"minecraft:block/stone"}}""");
            // 所有朝向、状态共用一份（只烘焙一次）；按状态、朝向选哪份模型在 SlotModels 里
            putJson("blockstates/" + name + ".json", "{\"variants\":{\"\":{\"model\":\"" + NS + ":block/" + name + "\"}}}");
            putJson("models/item/" + name + ".json", "{\"parent\":\"" + NS + ":block/" + name + "\"}");
            String p = SlotModels.idPath(block.boundId);
            ContentSpec s = block.spec;
            if (p == null || s == null) {
                return;
            }
            int stages = Math.max(1, s.stages().size());
            for (int i = 0; i < stages; i++) {
                out.put(rl("models/" + SlotModels.blockModel(p, i) + ".json"), json(blockModel(block, s.stage(i))));
            }
            if (SlotModels.custom(s)) {
                out.put(rl("models/" + SlotModels.blockItemFx(p) + ".json"), json(builtin(s)));   // 3D、特效交给 SlotItemRenderer
            }
        }

        private JsonObject blockModel(SlotBlock block, ContentSpec s) {
            JsonObject model = switch (s.look()) {
                case ContentSpec.MODEL -> {
                    String parent = com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(s.model()) ? model(s.model(), 0) : s.model();
                    JsonObject o = new JsonObject();
                    o.addProperty("parent", parent != null ? parent : "minecraft:block/stone");
                    yield o;
                }
                case ContentSpec.OBJ -> obj(s.model());
                case ContentSpec.GEO -> {   // 方块实体画；方块模型只留破坏粒子
                    JsonObject o = new JsonObject();
                    o.add("textures", tex("particle", texture(s.textures().size() > 1 ? s.textures().get(1) : "minecraft:block/stone")));
                    yield o;
                }
                default -> cube(s);
            };
            String rt = !s.renderType().isEmpty() ? s.renderType()
                    : block.pool == ContentSlots.BlockPool.SOLID ? "" : "cutout";
            if (!rt.isEmpty()) {
                model.addProperty("render_type", "minecraft:" + rt);
            }
            return model;
        }

        private JsonObject cube(ContentSpec s) {
            List<String> t = s.textures().stream().map(this::texture).toList();
            String top = t.get(0), side = t.size() == 3 ? t.get(1) : t.get(0), bottom = t.size() == 3 ? t.get(2) : t.get(0);
            JsonObject o = new JsonObject();
            JsonObject textures = new JsonObject();
            textures.addProperty("particle", side);
            textures.addProperty("top", top);
            textures.addProperty("side", side);
            textures.addProperty("bottom", bottom);
            o.add("textures", textures);
            o.addProperty("parent", "minecraft:block/block");
            JsonObject faces = new JsonObject();
            for (String f : new String[] {"down", "up", "north", "south", "west", "east"}) {
                JsonObject face = new JsonObject();
                face.addProperty("texture", f.equals("up") ? "#top" : f.equals("down") ? "#bottom" : "#side");
                face.addProperty("cullface", f);
                if (s.emissive()) {
                    JsonObject data = new JsonObject();
                    data.addProperty("block_light", 15);
                    data.addProperty("sky_light", 15);
                    data.addProperty("ambient_occlusion", false);
                    face.add("neoforge_data", data);
                }
                faces.add(f, face);
            }
            JsonObject element = new JsonObject();
            element.add("from", JsonParser.parseString("[0,0,0]"));
            element.add("to", JsonParser.parseString("[16,16,16]"));
            element.add("faces", faces);
            JsonArray elements = new JsonArray();
            elements.add(element);
            o.add("elements", elements);
            return o;
        }

        private static JsonObject tex(String key, String value) {
            JsonObject t = new JsonObject();
            t.addProperty(key, value);
            return t;
        }
    }

    private static final String GENERATED_DISPLAY = """
            {"ground":{"rotation":[0,0,0],"translation":[0,2,0],"scale":[0.5,0.5,0.5]},
             "head":{"rotation":[0,180,0],"translation":[0,13,7],"scale":[1,1,1]},
             "thirdperson_righthand":{"rotation":[0,0,0],"translation":[0,3,1],"scale":[0.55,0.55,0.55]},
             "firstperson_righthand":{"rotation":[0,-90,25],"translation":[1.13,3.2,1.13],"scale":[0.68,0.68,0.68]},
             "fixed":{"rotation":[0,180,0],"scale":[1,1,1]}}""";
    private static final String HANDHELD_DISPLAY = """
            {"ground":{"rotation":[0,0,0],"translation":[0,2,0],"scale":[0.5,0.5,0.5]},
             "head":{"rotation":[0,180,0],"translation":[0,13,7],"scale":[1,1,1]},
             "thirdperson_righthand":{"rotation":[0,-90,55],"translation":[0,4,0.5],"scale":[0.85,0.85,0.85]},
             "thirdperson_lefthand":{"rotation":[0,90,-55],"translation":[0,4,0.5],"scale":[0.85,0.85,0.85]},
             "firstperson_righthand":{"rotation":[0,-90,25],"translation":[1.13,3.2,1.13],"scale":[0.68,0.68,0.68]},
             "firstperson_lefthand":{"rotation":[0,90,-25],"translation":[1.13,3.2,1.13],"scale":[0.68,0.68,0.68]},
             "fixed":{"rotation":[0,180,0],"scale":[1,1,1]}}""";
    private static final String BLOCK_DISPLAY = """
            {"gui":{"rotation":[30,225,0],"translation":[0,0,0],"scale":[0.625,0.625,0.625]},
             "ground":{"rotation":[0,0,0],"translation":[0,3,0],"scale":[0.25,0.25,0.25]},
             "fixed":{"rotation":[0,0,0],"translation":[0,0,0],"scale":[0.5,0.5,0.5]},
             "thirdperson_righthand":{"rotation":[75,45,0],"translation":[0,2.5,0],"scale":[0.375,0.375,0.375]},
             "firstperson_righthand":{"rotation":[0,45,0],"translation":[0,0,0],"scale":[0.4,0.4,0.4]},
             "firstperson_lefthand":{"rotation":[0,225,0],"translation":[0,0,0],"scale":[0.4,0.4,0.4]}}""";
}
