package com.gaodynasty.gdynworld.internal.npc.library;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.network.FailPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * NPC 复制库（OP 做战斗测试用）：把 NPC 的关键数据记成一份记录，随时按记录放出一个新的 NPC。
 * <ul>
 *   <li>记的东西：背包、装备、挂载的脚本和参数、属性（基础值和永久修饰）。不记阵营、主人、当前生命值、冷却、限时挂载。</li>
 *   <li>放出来的 NPC 主人是放它的 OP（跟着 OP 的阵营），生命值满。</li>
 *   <li>存在存档目录 {@code lordera/npc_library/<分类>/<名字>.nbt}：一个分类一个文件夹，名字就是文件名（同一分类里不重名）。
 *       直接改文件夹也行，下次打开列表就是新的。</li>
 *   <li>所有操作都要 OP（权限等级 2）。</li>
 * </ul>
 */
public final class NpcLibrary {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 没分类的放这里（界面上显示成「未分类」）。 */
    public static final String UNSORTED = "unsorted";
    private static final int MAX_NAME = 48;
    private static final int MAX_SPAWN = 64;

    private NpcLibrary() {}

    // ---- 存储 ----

    private static Path root(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("lordera").resolve("npc_library");
    }

    /** 文件名能用的名字：去掉路径和保留字符，空的不行。 */
    static String clean(String name) {
        String s = name.strip().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        while (s.startsWith(".")) {
            s = s.substring(1);
        }
        return s.length() > MAX_NAME ? s.substring(0, MAX_NAME) : s;
    }

    private static Path category(MinecraftServer server, String category) {
        String c = clean(category);
        return root(server).resolve(c.isEmpty() ? UNSORTED : c);
    }

    private static Path file(MinecraftServer server, String category, String name) {
        return category(server, category).resolve(clean(name) + ".nbt");
    }

    /** 复制库里一条记录的文件（不一定存在）。 */
    public static Path recordFile(MinecraftServer server, String category, String name) {
        return file(server, category, name);
    }

    /** 同一分类里不重名：重了加 (2)、(3)…… */
    private static String unique(MinecraftServer server, String category, String name) {
        String base = clean(name).isEmpty() ? "NPC" : clean(name);
        String n = base;
        for (int i = 2; Files.exists(file(server, category, n)); i++) {
            n = base + " (" + i + ")";
        }
        return n;
    }

    /** 列表：每个分类（文件夹）和它的记录名、主手物品（当图标）。 */
    static List<Category> list(MinecraftServer server) {
        List<Category> out = new ArrayList<>();
        Path root = root(server);
        try {
            Files.createDirectories(root.resolve(UNSORTED));
            try (var dirs = Files.list(root)) {
                for (Path d : dirs.filter(Files::isDirectory).sorted().toList()) {
                    List<Entry> entries = new ArrayList<>();
                    try (var files = Files.list(d)) {
                        for (Path f : files.filter(p -> p.toString().endsWith(".nbt")).sorted().toList()) {
                            String name = f.getFileName().toString();
                            entries.add(new Entry(name.substring(0, name.length() - 4), icon(server, f)));
                        }
                    }
                    out.add(new Category(d.getFileName().toString(), entries));
                }
            }
        } catch (IOException e) {
            LOGGER.error("Could not list the NPC library", e);
        }
        out.sort((a, b) -> a.name().equals(UNSORTED) ? -1 : b.name().equals(UNSORTED) ? 1 : a.name().compareTo(b.name()));
        return out;
    }

    private static ItemStack icon(MinecraftServer server, Path f) {
        try {
            CompoundTag t = NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
            ListTag hands = t.getList("HandItems", Tag.TAG_COMPOUND);
            if (!hands.isEmpty()) {
                return ItemStack.parseOptional(server.registryAccess(), hands.getCompound(0));
            }
        } catch (IOException ignored) {
            // 坏文件：没有图标
        }
        return ItemStack.EMPTY;
    }

    // ---- 记录 / 放出 ----

    /** 只留关键数据：背包、装备、挂载的脚本（和参数）、属性。 */
    static CompoundTag record(GdynNpc npc) {
        CompoundTag all = new CompoundTag();
        npc.saveWithoutId(all);
        CompoundTag out = new CompoundTag();
        for (String key : new String[] {"Backpack", "ArmorItems", "HandItems", "body_armor_item", "attributes", "CustomName"}) {
            if (all.contains(key)) {
                out.put(key, all.get(key).copy());
            }
        }
        // 脚本：去掉限时挂载，运行状态（冷却、限时）清掉，参数留着
        CompoundTag scripts = all.getCompound("Scripts").copy();
        ListTag list = scripts.getList("List", Tag.TAG_COMPOUND);
        ListTag kept = new ListTag();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag r = list.getCompound(i);
            if (r.getCompound("State").getBoolean("lordera:temporary")) {
                continue;
            }
            r.put("State", new CompoundTag());
            kept.add(r);
        }
        scripts.put("List", kept);
        out.put("Scripts", scripts);
        CompoundTag data = all.getCompound(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.SAVE_KEY);
        if (data.contains(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.TAGS_KEY)) {   // 标签跟着复制
            CompoundTag d = new CompoundTag();
            d.put(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.TAGS_KEY, data.get(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.TAGS_KEY).copy());
            out.put(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.SAVE_KEY, d);
        }
        out.putInt("LibraryVersion", 1);
        return out;
    }

    /** 按记录放一个新 NPC：主人是这个 OP，生命值满。 */
    static GdynNpc spawn(ServerPlayer player, CompoundTag data, Vec3 at) {
        return com.gaodynasty.gdynworld.api.script.NpcSpawn.at(player.serverLevel(), at)
                .reason(com.gaodynasty.gdynworld.api.script.SpawnReason.LIBRARY)
                .record(data).owner(player.getUUID()).yaw(player.getYRot() + 180.0F).spawn();
    }

    /** 供脚本刷怪蛋按复制库记录生成，沿用复制库的名称处理和 NPC 生成入口。 */
    @org.jetbrains.annotations.Nullable
    public static GdynNpc spawnFromRecord(ServerPlayer player, String category, String name, Vec3 at) {
        try {
            CompoundTag data = NbtIo.readCompressed(file(player.server, category, name), NbtAccounter.create(2 * 1024 * 1024));
            return spawn(player, data, at);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not spawn NPC library record {}/{}", category, name, e);
            return null;
        }
    }

    // ---- 网络 ----

    public enum Action { LIST, RECORD, RENAME, MOVE, DELETE, NEW_CATEGORY, RENAME_CATEGORY, DELETE_CATEGORY, SPAWN }

    /** 客户端 → 服务端。{@code pos} 为 null 时（法杖界面）放在玩家看着的地方。 */
    public record Request(Action action, String category, String name, String arg, List<Integer> npcIds, Vec3 pos, int count)
            implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_library"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeEnum(p.action);
                    buf.writeUtf(p.category, 128);
                    buf.writeUtf(p.name, 128);
                    buf.writeUtf(p.arg, 128);
                    buf.writeVarInt(p.npcIds.size());
                    p.npcIds.forEach(buf::writeVarInt);
                    buf.writeBoolean(p.pos != null);
                    if (p.pos != null) {
                        buf.writeDouble(p.pos.x);
                        buf.writeDouble(p.pos.y);
                        buf.writeDouble(p.pos.z);
                    }
                    buf.writeVarInt(p.count);
                },
                buf -> {
                    Action a = buf.readEnum(Action.class);
                    String c = buf.readUtf(128), n = buf.readUtf(128), arg = buf.readUtf(128);
                    List<Integer> ids = new ArrayList<>();
                    for (int i = Math.min(buf.readVarInt(), 512); i > 0; i--) {
                        ids.add(buf.readVarInt());
                    }
                    Vec3 pos = buf.readBoolean() ? new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()) : null;
                    return new Request(a, c, n, arg, ids, pos, buf.readVarInt());
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Entry(String name, ItemStack icon) {}

    public record Category(String name, List<Entry> entries) {}

    /** 服务端 → 客户端：整个列表。 */
    public record ListPayload(List<Category> categories) implements CustomPacketPayload {
        public static final Type<ListPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_library_list"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ListPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.categories.size());
                    for (Category c : p.categories) {
                        buf.writeUtf(c.name(), 128);
                        buf.writeVarInt(c.entries().size());
                        for (Entry e : c.entries()) {
                            buf.writeUtf(e.name(), 128);
                            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, e.icon());
                        }
                    }
                },
                buf -> {
                    List<Category> cs = new ArrayList<>();
                    for (int i = buf.readVarInt(); i > 0; i--) {
                        String name = buf.readUtf(128);
                        List<Entry> es = new ArrayList<>();
                        for (int j = buf.readVarInt(); j > 0; j--) {
                            es.add(new Entry(buf.readUtf(128), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)));
                        }
                        cs.add(new Category(name, es));
                    }
                    return new ListPayload(cs);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(ListPayload p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.npc.NpcLibraryScreen.receive(p.categories()));
        }
    }

    private static void sendList(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new ListPayload(list(player.server)));
    }

    private static void done(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args).withColor(0xFFD60A), true);
    }

    /** 记录这个 NPC（复制法杖右键用）。 */
    public static void recordOne(ServerPlayer player, GdynNpc npc) {
        if (!player.hasPermissions(2)) {
            FailPayload.toPlayer(player, "message.gdynworld.ops_only");
            return;
        }
        String name = unique(player.server, UNSORTED, npc.getName().getString());
        if (write(player.server, UNSORTED, name, record(npc))) {
            done(player, "npc_library.gdynworld.done.recorded", 1);
            sendList(player);
        }
    }

    private static boolean write(MinecraftServer server, String category, String name, CompoundTag data) {
        try {
            Path f = file(server, category, name);
            Files.createDirectories(f.getParent());
            NbtIo.writeCompressed(data, f);
            return true;
        } catch (IOException e) {
            LOGGER.error("Could not write NPC record {}/{}", category, name, e);
            return false;
        }
    }

    public static void handle(Request p, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (!player.hasPermissions(2)) {
            FailPayload.toPlayer(player, "message.gdynworld.ops_only");
            return;
        }
        MinecraftServer server = player.server;
        try {
            switch (p.action()) {
                case LIST -> {
                }
                case RECORD -> {
                    int n = 0;
                    String cat = p.category().isEmpty() ? UNSORTED : p.category();
                    for (int id : p.npcIds()) {
                        if (player.serverLevel().getEntity(id) instanceof GdynNpc npc && npc.isAlive()) {
                            if (write(server, cat, unique(server, cat, npc.getName().getString()), record(npc))) {
                                n++;
                            }
                        }
                    }
                    if (n == 0) {
                        FailPayload.toPlayer(player, "op.gdynworld.fail.need_units");
                    } else {
                        done(player, "npc_library.gdynworld.done.recorded", n);
                    }
                }
                case RENAME -> {
                    String to = clean(p.arg());
                    Path from = file(server, p.category(), p.name());
                    if (to.isEmpty() || !Files.exists(from)) {
                        return;
                    }
                    if (!to.equals(clean(p.name()))) {
                        Files.move(from, file(server, p.category(), unique(server, p.category(), to)));
                    }
                }
                case MOVE -> {
                    Path from = file(server, p.category(), p.name());
                    if (!Files.exists(from) || category(server, p.arg()).equals(category(server, p.category()))) {
                        return;
                    }
                    Path to = file(server, p.arg(), unique(server, p.arg(), p.name()));
                    Files.createDirectories(to.getParent());
                    Files.move(from, to);
                }
                case DELETE -> Files.deleteIfExists(file(server, p.category(), p.name()));
                case NEW_CATEGORY -> {
                    String c = clean(p.arg());
                    if (!c.isEmpty()) {
                        Files.createDirectories(category(server, c));
                    }
                }
                case RENAME_CATEGORY -> {
                    String c = clean(p.arg());
                    Path from = category(server, p.category());
                    if (c.isEmpty() || p.category().equals(UNSORTED) || !Files.isDirectory(from) || Files.exists(category(server, c))) {
                        return;
                    }
                    Files.move(from, category(server, c));
                }
                case DELETE_CATEGORY -> {
                    Path dir = category(server, p.category());
                    if (p.category().equals(UNSORTED) || !Files.isDirectory(dir)) {
                        return;
                    }
                    try (var files = Files.list(dir)) {
                        if (files.findAny().isPresent()) {
                            FailPayload.toPlayer(player, "npc_library.gdynworld.fail.category_not_empty");
                            return;
                        }
                    }
                    Files.delete(dir);
                }
                case SPAWN -> spawnRecord(player, p);
            }
        } catch (IOException e) {
            LOGGER.error("NPC library action {} failed", p.action(), e);
            FailPayload.toPlayer(player, "npc_library.gdynworld.fail.io");
        } finally {
            sendList(player);
        }
    }

    private static void spawnRecord(ServerPlayer player, Request p) throws IOException {
        Path f = file(player.server, p.category(), p.name());
        if (!Files.exists(f)) {
            FailPayload.toPlayer(player, "npc_library.gdynworld.fail.missing");
            return;
        }
        CompoundTag data = NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
        Vec3 at = p.pos();
        if (at == null) {   // 法杖界面：放在玩家看着的地方
            Vec3 eye = player.getEyePosition();
            Vec3 end = eye.add(player.getLookAngle().scale(32));
            var hit = player.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            at = hit.getType() == HitResult.Type.BLOCK ? Vec3.atBottomCenterOf(hit.getBlockPos().relative(hit.getDirection()))
                    : player.position();
        } else if (at.distanceToSqr(player.position()) > NpcCommands.COMMAND_RANGE * NpcCommands.COMMAND_RANGE) {
            return;
        }
        int count = Math.max(1, Math.min(MAX_SPAWN, p.count()));
        int side = (int) Math.ceil(Math.sqrt(count));
        int n = 0;
        for (int i = 0; i < count; i++) {
            Vec3 pos = at.add((i % side - (side - 1) / 2.0) * 1.4, 0, (i / side - (side - 1) / 2.0) * 1.4);
            if (spawn(player, data, pos) != null) {
                n++;
            }
        }
        done(player, "npc_library.gdynworld.done.spawned", n);
    }
}
