package com.gaodynasty.gdynworld.internal.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.IntFunction;

/**
 * 空位池：只能在启动时注册的东西（药水效果，以后还有属性、物品……），启动时先注册一批通用条目，脚本运行时按自己的 ID 占一个。
 * <p>
 * 数量记在 {@code config/gdynworld-slots.json}（按池子的键），没写的用默认值。注册表启动后就锁死、进服时两端条目必须一样，
 * 所以扩容要重启：已用加上要留的空位（服务端设置 {@code slots.spare}，默认 16）超过现在的数量时，下次启动按这个数注册（不提示）；
 * 用完时这次占不到、提示 OP。只会变多；想缩小直接改配置文件（存档里占着的位要还在范围内）。
 * 客户端连上条目比自己多的服务器时（{@code RegistryManagerMixin}），按服务器的数量记下来，重启客户端就对上了。
 * <p>
 * 哪个 ID 占了哪个位跟着世界存档（{@link SlotAssignments}），读档后不会错位。
 */
public final class SlotPool<T> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<SlotPool<?>> ALL = new ArrayList<>();
    private static volatile String[] prefixes = new String[0];
    private static JsonObject counts;

    /** 配置文件里的键，也是存档里分组的键。 */
    public final String key;
    /** 注册名前缀：第 i 个是 {@code gdynworld:前缀i}。 */
    public final String prefix;
    private final List<DeferredHolder<T, T>> holders = new ArrayList<>();
    /** 条目数（数据驱动的池子没有 holder，只有数量）。 */
    private int count;

    private SlotPool(String key, String prefix) {
        this.key = key;
        this.prefix = prefix;
    }

    /** 建一个池子，按配置的数量往 {@code register} 里登记（模组构造时调）。 */
    @SuppressWarnings("unchecked")
    public static synchronized <T> SlotPool<T> create(DeferredRegister<T> register, String key, String prefix, int defaultSize,
                                                     IntFunction<? extends T> factory) {
        SlotPool<T> pool = new SlotPool<>(key, prefix);
        int n = Math.max(1, configured(key, defaultSize));
        for (int i = 0; i < n; i++) {
            int index = i;
            pool.holders.add((DeferredHolder<T, T>) (DeferredHolder<T, ?>) register.register(prefix + i, () -> factory.apply(index)));
        }
        pool.count = n;
        ALL.add(pool);
        refreshPrefixes();
        return pool;
    }

    /**
     * 数据驱动的池子（附魔、伤害类型这些进世界时从数据包读的注册表）：只记数量，条目由内存数据包按数量生成
     * （{@code DataSlots}）。客户端跟着服务器的数据包走，所以不用两端一样，扩容只要重启服务器。
     */
    public static synchronized <T> SlotPool<T> data(String key, String prefix, int defaultSize) {
        SlotPool<T> pool = new SlotPool<>(key, prefix);
        pool.count = Math.max(1, configured(key, defaultSize));
        ALL.add(pool);
        refreshPrefixes();
        return pool;
    }

    private static void refreshPrefixes() {
        String[] next = new String[ALL.size()];
        for (int i = 0; i < ALL.size(); i++) {
            next[i] = ALL.get(i).prefix;
        }
        prefixes = next;
    }

    /** 这个注册 ID 是不是本模组的内部占位空位（用于隐藏原版 /give、/setblock、/effect 补全里的占位条目）。 */
    public static boolean isSlotId(ResourceLocation id) {
        if (id == null || !GdynWorld.MOD_ID.equals(id.getNamespace())) {
            return false;
        }
        String path = id.getPath();
        for (String p : prefixes) {
            if (path.startsWith(p) && path.length() > p.length() && Character.isDigit(path.charAt(p.length()))) {
                return true;
            }
        }
        return false;
    }

    public int size() {
        return count;
    }

    public T get(int index) {
        return holders.get(index).get();
    }

    public Holder<T> holder(int index) {
        return holders.get(index);
    }

    public Collection<DeferredHolder<T, T>> holders() {
        return holders;
    }

    public static synchronized List<SlotPool<?>> all() {
        return List.copyOf(ALL);
    }

    /** 下次启动这个池子要的数量（配置文件里的值，没写就是现在的数量）。 */
    public synchronized int nextSize() {
        return Math.max(size(), configured(key, size()));
    }

    /** 下次启动至少要 {@code n} 个（只会变多）。返回写进去的数量。 */
    public static synchronized int wantAtLeast(String key, int n) {
        int old = configured(key, 0);
        if (n <= old) {
            return old;
        }
        counts.addProperty(key, n);
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(counts));
        } catch (Exception e) {
            LOGGER.warn("Could not write {}", file(), e);
        }
        LOGGER.info("Slot pool {} grows to {} on next start", key, n);
        return n;
    }

    /** 客户端收到服务器的注册表：服务器上我们的空位比本机多，就按服务器的记下来。 */
    public static synchronized void noteRemote(Collection<ResourceLocation> ids) {
        for (SlotPool<?> pool : ALL) {
            int max = -1;
            for (ResourceLocation id : ids) {
                if (!id.getNamespace().equals(GdynWorld.MOD_ID) || !id.getPath().startsWith(pool.prefix)) {
                    continue;
                }
                try {
                    max = Math.max(max, Integer.parseInt(id.getPath().substring(pool.prefix.length())));
                } catch (NumberFormatException ignored) {
                }
            }
            if (max + 1 > pool.size()) {
                wantAtLeast(pool.key, max + 1);
                LOGGER.warn("Server has {} slots of {}, this client {}: restart the client to join", max + 1, pool.key, pool.size());
            }
        }
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("gdynworld-slots.json");
    }

    private static int configured(String key, int def) {
        if (counts == null) {
            counts = new JsonObject();
            try {
                if (Files.exists(file())) {
                    counts = GSON.fromJson(Files.readString(file()), JsonObject.class);
                }
            } catch (Exception e) {
                LOGGER.warn("Could not read {}", file(), e);
            }
            if (counts == null) {
                counts = new JsonObject();
            }
        }
        return counts.has(key) ? counts.get(key).getAsInt() : def;
    }
}
