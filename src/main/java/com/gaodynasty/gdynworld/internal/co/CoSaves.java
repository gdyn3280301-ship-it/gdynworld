package com.gaodynasty.gdynworld.internal.co;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.CoFailed;
import com.gaodynasty.gdynworld.internal.script.ScriptClasses;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * 可存档协程（{@code @Coroutine(persist = true)}）的存档：主世界的 {@code lordera_coroutines}。
 * 存档时写下所有活着的可存档协程和卸载了还没回来的；读档后等脚本装好、拥有者在场再接着跑。
 * 找方法按 {@code 类名#方法名描述符}，形状哈希对不上就不接着跑（记日志）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class CoSaves implements CoStore {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String NAME = "lordera_coroutines";
    static final String LOST = "fail.gdynworld.coroutine_lost";

    /** 卸载了 / 读档后还没接上的。 */
    private final List<CompoundTag> sleeping = new ArrayList<>();
    @Nullable
    private MinecraftServer server;
    /** 这次开服脚本装好过。 */
    private boolean ready;

    /** 新类上的方法（热重载、读档后）：直接调合成方法。 */
    record HandleBody(Class<?> home, MethodHandle handle) implements CoBody {
        @Override
        public void run(CoFrame f) {
            try {
                handle.invokeExact(f);
            } catch (Throwable t) {
                throw CoSaves.<RuntimeException>sneaky(t);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> E sneaky(Throwable t) throws E {
        throw (E) t;
    }

    /** 协程方法所在的类（判断热重载换没换掉）。 */
    static Class<?> home(CoBody body) {
        return body instanceof HandleBody h ? h.home : body.getClass();
    }

    // ---- 存档数据 ----

    private final class Data extends SavedData {
        @Override
        public boolean isDirty() {
            return !sleeping.isEmpty() || !CoTask.persistent().isEmpty() || super.isDirty();
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (CompoundTag r : sleeping) list.add(r.copy());
            for (CoTask t : CoTask.persistent()) {
                CompoundTag r = write(t, registries);
                if (r != null) list.add(r);
            }
            tag.put("tasks", list);
            return tag;
        }
    }

    private Data load(CompoundTag tag, HolderLookup.Provider registries) {
        sleeping.clear();
        ListTag list = tag.getList("tasks", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) sleeping.add(list.getCompound(i));
        return new Data();
    }

    private void open(MinecraftServer server) {
        if (this.server == server) return;
        this.server = server;
        ready = false;
        server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, this::load, null), NAME);
    }

    @SubscribeEvent
    static void onStarted(ServerStartedEvent event) {
        if (CoTask.store instanceof CoSaves s) s.open(event.getServer());
    }

    // ---- CoStore ----

    @Override
    public boolean sleep(CoTask task) {
        if (server == null) return false;
        CompoundTag r = write(task, server.registryAccess());
        if (r == null) return false;
        sleeping.add(r);
        return true;
    }

    @Override
    public void wake(ServerLevel level, Entity entity) {
        if (!ready || sleeping.isEmpty()) return;
        UUID id = entity.getUUID();
        for (Iterator<CompoundTag> it = sleeping.iterator(); it.hasNext(); ) {
            CompoundTag r = it.next();
            if (!r.hasUUID("entity") || !id.equals(r.getUUID("entity"))) continue;
            it.remove();
            revive(r, entity, level);
        }
    }

    @Override
    public void scriptsReloaded() {
        MinecraftServer s = server;
        if (s == null) return;
        ready = true;
        for (CompoundTag r : List.copyOf(sleeping)) {
            ServerLevel level = s.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(r.getString("dim"))));
            if (level == null) continue;
            Object owner;
            if (r.hasUUID("entity")) {
                Entity e = level.getEntity(r.getUUID("entity"));
                if (e == null || e.isRemoved()) continue;
                owner = e;
            } else {
                owner = level;
            }
            sleeping.remove(r);
            revive(r, owner, level);
        }
    }

    @Override
    public void clear() {
        sleeping.clear();
        server = null;
        ready = false;
    }

    @Override
    @Nullable
    public Target target(String method) {
        int hash = method.indexOf('#');
        int paren = method.indexOf('(', hash);
        if (hash < 0 || paren < 0) return null;
        Class<?> c = ScriptClasses.currentServer(method.substring(0, hash));
        if (c == null) return null;
        String name = method.substring(hash + 1, paren);
        String co = CoTransform.bodyName(name, method.substring(paren));
        try {
            Method m = c.getDeclaredMethod(co, CoFrame.class);
            if (!Modifier.isStatic(m.getModifiers())) return null;
            m.setAccessible(true);
            Field shape = c.getDeclaredField(co + "$shape");
            Field locals = c.getDeclaredField(co + "$locals");
            shape.setAccessible(true);
            locals.setAccessible(true);
            Field keys=c.getDeclaredField(co+"$keys");
            keys.setAccessible(true);
            return new Target(new HandleBody(c, MethodHandles.lookup().unreflect(m)), shape.getLong(null), locals.getInt(null),(String)keys.get(null));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    // ---- 一条记录 ----

    @Nullable
    private static CompoundTag write(CoTask t, HolderLookup.Provider registries) {
        if (t.key == null || t.level == null) return null;
        CompoundTag r = new CompoundTag();
        if (t.owner instanceof Entity e) r.putUUID("entity", e.getUUID());
        else if (!(t.owner instanceof ServerLevel)) return null;
        r.putString("dim", t.level.dimension().location().toString());
        r.putString("key", t.key);
        r.putString("method", t.f.method);
        r.putLong("shape", t.f.shape);
        r.putInt("flags", t.f.flags);
        r.putInt("state", t.f.state);
        r.putLong("checkpoint",t.f.checkpoint);
        CoFrame.Kind k = t.f.kind;
        r.putString("kind", k == null ? "TICK" : k.name());
        boolean timed = k == CoFrame.Kind.SLEEP || k == CoFrame.Kind.SIGNAL && t.f.ticks >= 0;
        r.putInt("remaining", timed ? (int) Math.max(0, t.wakeAt - t.now()) : 0);
        ListTag refs = new ListTag();
        try {
            for (Object v : t.f.refs) refs.add(writeRef(v, registries));
        } catch (RuntimeException e) {
            LOGGER.warn("Coroutine {} has a local that cannot be saved: {}", t.f.method, e.getMessage());
            return null;
        }
        r.put("refs", refs);
        r.put("prims", new LongArrayTag(t.f.prims.clone()));
        return r;
    }

    private void revive(CompoundTag r, Object owner, ServerLevel level) {
        String method = r.getString("method");
        Target target = target(method);
        int state=target==null ? -1 : target.state(r.getLong("shape"),r.getInt("state"),r.getLong("checkpoint"));
        if (state<0) {
            LOGGER.warn("Saved coroutine {} ({}) no longer matches the script and was dropped", method, r.getString("key"));
            return;
        }
        String key = r.getString("key");
        if (CoTask.find(owner, key, false) != null) return;
        CoFrame f = new CoFrame(target.body(), method, target.shape(), target.locals(), r.getInt("flags"));
        f.state=state;
        f.checkpoint=r.getLong("checkpoint");
        try {
            f.kind = CoFrame.Kind.valueOf(r.getString("kind"));
        } catch (IllegalArgumentException e) {
            f.kind = CoFrame.Kind.TICK;
        }
        boolean lost = false;
        ListTag refs = r.getList("refs", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(refs.size(), f.refs.length); i++) {
            Object v;
            try {
                v = readRef(refs.getCompound(i), level, level.registryAccess());
            } catch (RuntimeException e) {
                v = null;
                lost = true;
            }
            if (v == LOST_REF) {
                v = null;
                lost = true;
            }
            f.refs[i] = v;
        }
        long[] prims = r.getLongArray("prims");
        System.arraycopy(prims, 0, f.prims, 0, Math.min(prims.length, f.prims.length));
        if (lost) {
            // 存着的实体、维度找不到了：从挂起点抛失败，脚本的 catch / finally 照常执行
            f.failure = new CoFailed(LOST);
            f.kind = CoFrame.Kind.TICK;
        }
        CoTask task = new CoTask(f, owner, level, key, false);
        task.register();
        task.restoreWait(r.getInt("remaining"));
    }

    private static final Object LOST_REF = new Object();

    private static CompoundTag writeRef(@Nullable Object v, HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        switch (v) {
            case null -> {}
            case String s -> t.putString("s", s);
            case UUID u -> t.putUUID("u", u);
            case Integer i -> t.putInt("i", i);
            case Long l -> t.putLong("l", l);
            case Double d -> t.putDouble("d", d);
            case Float x -> t.putFloat("f", x);
            case Boolean b -> t.putBoolean("z", b);
            case Short x -> t.putShort("h", x);
            case Byte x -> t.putByte("b", x);
            case Character c -> t.putInt("c", c);
            case Enum<?> e -> {
                t.putString("enum", e.getDeclaringClass().getName());
                t.putString("name", e.name());
            }
            case Entity e -> t.putUUID("entity", e.getUUID());
            case BlockPos p -> t.putLong("pos", p.asLong());
            case Vec3 p -> {
                t.putDouble("x", p.x);
                t.putDouble("y", p.y);
                t.putDouble("z", p.z);
            }
            case ResourceLocation id -> t.putString("id", id.toString());
            case ItemStack s -> t.put("item", s.isEmpty() ? new CompoundTag() : s.save(registries));
            case CompoundTag c -> t.put("tag", c.copy());
            case ServerLevel l -> t.putString("level", l.dimension().location().toString());
            default -> throw new IllegalArgumentException(v.getClass().getName());
        }
        return t;
    }

    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object readRef(CompoundTag t, ServerLevel level, HolderLookup.Provider registries) {
        if (t.isEmpty()) return null;
        if (t.contains("s")) return t.getString("s");
        if (t.hasUUID("u")) return t.getUUID("u");
        if (t.contains("i")) return t.getInt("i");
        if (t.contains("l")) return t.getLong("l");
        if (t.contains("d")) return t.getDouble("d");
        if (t.contains("f")) return t.getFloat("f");
        if (t.contains("z")) return t.getBoolean("z");
        if (t.contains("h")) return t.getShort("h");
        if (t.contains("b")) return t.getByte("b");
        if (t.contains("c")) return (char) t.getInt("c");
        if (t.contains("enum")) {
            String name = t.getString("enum");
            Class<?> c = ScriptClasses.currentServer(name);
            try {
                if (c == null) c = Class.forName(name, false, CoSaves.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                return LOST_REF;
            }
            return Enum.valueOf((Class) c, t.getString("name"));
        }
        if (t.hasUUID("entity")) {
            UUID id = t.getUUID("entity");
            for (ServerLevel l : level.getServer().getAllLevels()) {
                Entity e = l.getEntity(id);
                if (e != null) return e;
            }
            return LOST_REF;
        }
        if (t.contains("pos")) return BlockPos.of(t.getLong("pos"));
        if (t.contains("x")) return new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"));
        if (t.contains("id")) return ResourceLocation.parse(t.getString("id"));
        if (t.contains("item")) {
            CompoundTag item = t.getCompound("item");
            return item.isEmpty() ? ItemStack.EMPTY : ItemStack.parseOptional(registries, item);
        }
        if (t.contains("tag")) return t.getCompound("tag").copy();
        if (t.contains("level")) {
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(t.getString("level")));
            ServerLevel l = level.getServer().getLevel(key);
            return l != null ? l : LOST_REF;
        }
        return LOST_REF;
    }
}
