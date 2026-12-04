package combat;

import com.gaodynasty.gdynworld.api.script.Footing;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** 保存撤出世界的首领。实体消失时核心数据行仍然保留。 */
@Script(defaultOn = true)
public class ShadowExile extends RuleScript {
    private static final ResourceLocation STORAGE = ResourceLocation.fromNamespaceAndPath("gdynworld", "shadow_exile");
    private static final String POOL = "server:shadow_god_pool";
    private static final int COUNT = 3;
    private static final Map<MinecraftServer, ShadowExile> RUNNING = new WeakHashMap<>();
    private final Map<UUID, List<NpcTask>> orders = new HashMap<>();

    @Override
    public void onAttach(MinecraftServer server) {
        RUNNING.put(server, this);
    }

    @Override
    public void onDetach(MinecraftServer server) {
        RUNNING.remove(server, this);
    }

    static boolean canBegin(ServerLevel level, GdynNpc boss) {
        MinecraftServer server = level.getServer();
        return RUNNING.containsKey(server) && !server.getCommandStorage().get(STORAGE).contains(boss.getStringUUID());
    }

    static boolean begin(ServerLevel level, GdynNpc boss) {
        if (!canBegin(level, boss)) return false;
        Vec3 origin = boss.position();
        List<GdynNpc> group = new ArrayList<>(COUNT);
        for (int i = 0; i < COUNT; i++) {
            double angle = Math.toRadians(boss.getYRot()) + i * Math.TAU / COUNT;
            for (int attempt = 0; attempt < 8; attempt++) {
                double phase = angle + (attempt % 2 == 0 ? 1 : -1) * attempt * 0.14;
                double radius = 2.7 + attempt * 0.7;
                Vec3 at = footing(level, origin.add(radius * Math.cos(phase), 0, radius * Math.sin(phase)));
                if (at == null) continue;
                GdynNpc phantom = ShadowPhantom.spawn(level, boss, at, true);
                if (phantom == null) continue;
                group.add(phantom);
                break;
            }
            if (group.size() <= i) {
                group.forEach(phantom -> phantom.remove(Entity.RemovalReason.KILLED));
                return false;
            }
        }
        CompoundTag entry = new CompoundTag();
        entry.putString("Dimension", level.dimension().location().toString());
        entry.putLong("Expires", level.getGameTime() + ShadowPhantom.POWERFUL_LIFE);
        CompoundTag phantoms = new CompoundTag();
        group.forEach(phantom -> phantoms.putUUID(phantom.getStringUUID(), phantom.getUUID()));
        entry.put("Phantoms", phantoms);
        store(level.getServer(), boss.getStringUUID(), entry);
        return true;
    }

    static void phantomGone(ServerLevel level, GdynNpc phantom) {
        UUID source = ShadowPhantom.source(phantom);
        if (source == null) return;
        MinecraftServer server = level.getServer();
        String key = source.toString();
        CompoundTag entry = server.getCommandStorage().get(STORAGE).getCompound(key).copy();
        if (entry.isEmpty()) return;
        entry.getCompound("Phantoms").remove(phantom.getStringUUID());
        store(server, key, entry);
    }

    @Update(interval = 5)
    public void update(MinecraftServer server) {
        var stored = server.getCommandStorage().get(STORAGE);
        for (String key : List.copyOf(stored.getAllKeys())) {
            var entry = server.getCommandStorage().get(STORAGE).getCompound(key).copy();
            if (entry.isEmpty()) continue;
            var dimension = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(entry.getString("Dimension")));
            ServerLevel level = server.getLevel(dimension);
            if (level == null) continue;
            UUID id = UUID.fromString(key);
            CompoundTag group = entry.getCompound("Phantoms");
            if (!entry.contains("Boss")) {
                if (level.getEntity(id) instanceof GdynNpc boss && boss.isAlive() && !group.isEmpty()) {
                    hide(level, boss, entry);
                } else {
                    expireGroup(level, group);
                    store(server, key, null);
                }
                continue;
            }
            if (!group.isEmpty() && level.getGameTime() < entry.getLong("Expires")) continue;
            expireGroup(level, group);
            if (restore(level, id, entry)) store(server, key, null);
        }
    }

    private void hide(ServerLevel level, GdynNpc boss, CompoundTag entry) {
        CompoundTag snapshot = new CompoundTag();
        if (!boss.save(snapshot)) {
            expireGroup(level, entry.getCompound("Phantoms"));
            store(level.getServer(), boss.getStringUUID(), null);
            return;
        }
        Vec3 at = boss.position();
        entry.put("Boss", snapshot);
        entry.putDouble("X", at.x);
        entry.putDouble("Y", at.y);
        entry.putDouble("Z", at.z);
        store(level.getServer(), boss.getStringUUID(), entry);
        orders.put(boss.getUUID(), boss.stashOrders());
        Shaders.at(level, at, POOL, Shaders.ground(4.7).y(0.07).ticks(27));
        boss.playSound(SoundEvents.ENDERMAN_TELEPORT, 1.27F, 0.46F);
        // 和入住时一样，只摘掉实体。UUID 对应的数据行由核心保留。
        boss.discard();
        // 实体卸载时核心把运行中的冷却写回挂载记录。
        snapshot.put("Scripts", boss.attachments().save());
        store(level.getServer(), boss.getStringUUID(), entry);
    }

    private static void expireGroup(ServerLevel level, CompoundTag group) {
        for (String key : group.getAllKeys()) {
            if (level.getEntity(group.getUUID(key)) instanceof GdynNpc phantom) ShadowPhantom.finishPowerful(phantom);
        }
    }

    private boolean restore(ServerLevel level, UUID id, CompoundTag entry) {
        for (ServerLevel other : level.getServer().getAllLevels()) {
            if (other.getEntity(id) != null) {
                orders.remove(id);
                return true;
            }
        }
        Vec3 origin = new Vec3(entry.getDouble("X"), entry.getDouble("Y"), entry.getDouble("Z"));
        BlockPos anchor = BlockPos.containing(origin);
        if (!level.hasChunkAt(anchor)) return false;
        if (!(EntityType.create(entry.getCompound("Boss"), level).orElse(null) instanceof GdynNpc boss)) return false;
        Vec3 landing = returnPoint(level, boss, origin);
        if (landing == null) return false;
        boss.moveTo(landing.x, landing.y, landing.z, boss.getYRot(), boss.getXRot());
        boss.setDeltaMovement(Vec3.ZERO);
        boss.fallDistance = 0;
        if (!level.addFreshEntity(boss)) return false;
        List<NpcTask> savedOrders = orders.remove(id);
        if (savedOrders != null && !savedOrders.isEmpty()) boss.resumeOrders(savedOrders);
        Shaders.at(level, landing, POOL, Shaders.ground(3.7).y(0.07).ticks(26));
        boss.playSound(SoundEvents.ENDERMAN_TELEPORT, 1.18F, 0.82F);
        return true;
    }

    private static Vec3 returnPoint(ServerLevel level, GdynNpc boss, Vec3 origin) {
        for (int i = 0; i <= 24; i++) {
            double angle = i * 2.399963229728653;
            double radius = Math.sqrt(i) * 1.4;
            Vec3 guess = origin.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
            Vec3 feet = footing(level, guess);
            if (feet != null && level.noCollision(boss, boss.getBoundingBox().move(feet.subtract(boss.position())))) return feet;
        }
        int x = BlockPos.containing(origin).getX();
        int z = BlockPos.containing(origin).getZ();
        Vec3 surface = new Vec3(x + 0.5, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z + 0.5);
        Vec3 feet = footing(level, surface);
        return feet != null && level.noCollision(boss, boss.getBoundingBox().move(feet.subtract(boss.position()))) ? feet : null;
    }

    private static Vec3 footing(ServerLevel level, Vec3 point) {
        BlockPos column = BlockPos.containing(point);
        if (!level.hasChunkAt(column) || !level.getWorldBorder().isWithinBounds(column)) return null;
        Vec3 feet = Footing.snap(level, point);
        return feet != null && level.getFluidState(BlockPos.containing(feet.add(0, 0.06, 0))).isEmpty() ? feet : null;
    }

    private static void store(MinecraftServer server, String id, CompoundTag entry) {
        var storage = server.getCommandStorage();
        CompoundTag all = storage.get(STORAGE).copy();
        if (entry == null) all.remove(id);
        else all.put(id, entry);
        storage.set(STORAGE, all);
    }
}
