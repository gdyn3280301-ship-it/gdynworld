package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.function.Predicate;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 一个真维度配的隐藏世界，上面只有正在跑机器的船。推进照用原版 {@link ServerLevel#tick}，只换掉区块来源（{@link SpaceChunks}）。
 * 不进服务器的世界表：真维度推进完，紧接着推进它，时间、规则、天气都是真维度那份。没有船在跑就完全不推进。
 */
public final class SpaceLevel extends ServerLevel {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<ServerLevel, SpaceLevel> ALL = new IdentityHashMap<>();
    private static final ChunkProgressListener QUIET = new ChunkProgressListener() {
        @Override
        public void updateSpawnPos(ChunkPos center) {}

        @Override
        public void onStatusChange(ChunkPos pos, @Nullable ChunkStatus status) {}

        @Override
        public void start() {}

        @Override
        public void stop() {}
    };

    private final SpaceChunks chunks;
    private final ServerLevel owner;
    /** 没有物体认领的船（测试用）往外丢的实体，只记数。 */
    private int spilled;

    public static SpaceLevel of(ServerLevel owner) {
        if (owner instanceof SpaceLevel) throw new IllegalArgumentException("Already a hidden level");
        SpaceLevel level = ALL.get(owner);
        if (level == null) ALL.put(owner, level = new SpaceLevel(owner));
        return level;
    }

    /** 已经有的，没有不建。 */
    public static @Nullable SpaceLevel existing(ServerLevel owner) {
        return ALL.isEmpty() ? null : ALL.get(owner);
    }

    /** 有船的那块地里的区块，没有是 null。 */
    @Nullable net.minecraft.world.level.chunk.LevelChunk chunkAt(int x, int z) {
        return chunks.getChunkNow(x, z);
    }

    @Override
    public @Nullable Player getPlayerByUUID(java.util.UUID id) {
        return owner.getPlayerByUUID(id);
    }

    /** 模组发给「看得见这个区块」的包。 */
    public void sendNear(net.minecraft.world.level.ChunkPos chunk, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload, net.minecraft.network.protocol.common.custom.CustomPacketPayload... more) {
        Piece p = piece(chunk.x, chunk.z);
        if (p != null) Aboard.out(() -> {
            for (ServerPlayer who : owner.players())
                if (who.position().distanceTo(p.body().position()) < 160 + p.body().radius) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(who, payload, more);
            return null;
        });
    }

    /** 玩家真正待的那个世界。 */
    public ServerLevel owner() {
        return owner;
    }

    /** Rebuild the local collision when only block entity geometry changed. */
    public void geometryChanged(BlockPos at) {
        Piece p = piece(at);
        if (p != null) p.changed(at);
    }

    public @Nullable Piece piece(BlockPos at) {
        return chunks == null ? null : piece(at.getX() >> 4, at.getZ() >> 4);
    }

    private @Nullable Piece piece(int x, int z) {
        SpaceChunks.Slot s = chunks.slot(x, z);
        return s == null ? null : s.blocks.piece;
    }

    private @Nullable PartCells parts;

    /** 模型零件占的格子。 */
    public PartCells parts() {
        return parts == null ? parts = new PartCells(this) : parts;
    }

    /** 这个位置归哪一片或哪个零件，没有是 null。 */
    public @Nullable Ship ship(BlockPos at) {
        Piece p = piece(at);
        return p != null || parts == null ? p : parts.get(at);
    }

    /** 换算到真实世界；不属于任何物体的原样返回。 */
    public Vec3 real(Vec3 at) {
        Ship p = ship(BlockPos.containing(at));
        return p == null ? at : p.shown(at);
    }

    private SpaceLevel(ServerLevel owner) {
        super(owner.getServer(), owner.getServer().executor, owner.getServer().storageSource,
                new DerivedLevelData(owner.getServer().getWorldData(), owner.getServer().getWorldData().overworldData()),
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID,
                        "space/" + owner.dimension().location().getNamespace() + "/" + owner.dimension().location().getPath())),
                stem(owner), QUIET, false, 0, List.of(), false, owner.getRandomSequences());
        this.owner = owner;
        noSave = true;
        var vanilla = chunkSource;
        chunks = new SpaceChunks(this, owner.getServer(), vanilla.getGenerator(), QUIET);
        chunkSource = chunks;
        try {
            vanilla.close();
        } catch (Exception e) {
            LOGGER.error("Could not close the unused chunk source of {}", dimension().location(), e);
        }
    }

    private static LevelStem stem(ServerLevel owner) {
        var plains = owner.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        return new LevelStem(owner.dimensionTypeRegistration(), new FlatLevelSource(new FlatLevelGeneratorSettings(Optional.empty(), plains, List.of())));
    }

    // ---- 船 ----

    private long attachmentSerial;
    private final List<Piece> pieces = new ArrayList<>();

    /** 正在跑的船。 */
    List<Piece> pieces() {
        return pieces;
    }

    public void attach(SpaceBlocks blocks) {
        boolean known = blocks.dozing;
        chunks.attach(blocks);
        if (blocks.piece != null && !known) {
            blocks.piece.attachmentOrder = ++attachmentSerial;
            pieces.add(blocks.piece);
        }
    }

    public void detach(SpaceBlocks blocks) {
        chunks.detach(blocks);
        if (pieces.remove(blocks.piece)) blocks.piece.attachmentOrder = 0;
    }

    /** 船内第 (0, 0, 0) 格在这个世界的位置。 */
    public BlockPos base(SpaceBlocks blocks) {
        return SpaceChunks.base(this, blocks.land);
    }

    /** 正挂着多少块地，闲着收起来的不算。 */
    public int awake() {
        return chunks.count();
    }

    public int spilled() {
        return spilled;
    }

    /** 这艘船的方块实体，要推进的按推进顺序排在前面。 */
    Collection<BlockPos> tickOrder(SpaceChunks.Slot slot) {
        var out = new LinkedHashSet<BlockPos>();
        for (TickingBlockEntity t : blockEntityTickers) {
            if (!t.isRemoved() && chunks.slot(t.getPos().getX() >> 4, t.getPos().getZ() >> 4) == slot) out.add(t.getPos());
        }
        for (LevelChunk c : slot.chunks.values()) out.addAll(c.getBlockEntitiesPos());
        return out;
    }

    // ---- 原版来问 ----

    private boolean has(long chunk) {
        return chunks != null && chunks.isPositionTicking(chunk);
    }

    @Override
    public boolean shouldTickBlocksAt(long chunk) {
        return has(chunk);
    }

    @Override
    public boolean areEntitiesLoaded(long chunk) {
        return has(chunk);
    }

    @Override
    public boolean isPositionEntityTicking(BlockPos pos) {
        return has(ChunkPos.asLong(pos));
    }

    @Override
    public boolean isNaturalSpawningAllowed(BlockPos pos) {
        return false;
    }

    @Override
    public boolean isNaturalSpawningAllowed(ChunkPos pos) {
        return false;
    }

    /** 真世界那一点的光，挡在船舱里的扣掉；船上自己的灯也算。 */
    @Override
    public int getBrightness(LightLayer type, BlockPos pos) {
        Piece p = piece(pos);
        if (p == null) return type == LightLayer.SKY ? 15 : 0;
        int there = owner.getBrightness(type, BlockPos.containing(p.shown(Vec3.atCenterOf(pos))));
        return type == LightLayer.SKY ? Math.max(0, there - 15 + p.light().sky(p.cell(pos))) : Math.max(there, p.light().block(p.cell(pos)));
    }

    @Override
    public int getRawBrightness(BlockPos pos, int darken) {
        return Math.max(getBrightness(LightLayer.BLOCK, pos), getBrightness(LightLayer.SKY, pos) - darken);
    }

    /** 原版在这里登记兴趣点（工作方块、床），会去读写存档。这里改成告诉那一片。 */
    @Override
    public void onBlockStateChange(BlockPos pos, BlockState from, BlockState to) {
        Piece p = piece(pos);
        if (p == null) return;
        p.changed(pos);
        p.body().edited(p, p.cell(pos), from, to);
    }

    /** 机器往外丢的东西、玩家在船上扔的东西：换算位置、方向、速度，生成在真世界。 */
    @Override
    public boolean addFreshEntity(Entity e) {
        if (!FarZone.far(e.blockPosition())) return Aboard.out(() -> owner.addFreshEntity(e));   // 已经是真世界的坐标
        Ship p = ship(e.blockPosition());
        if (p == null) {
            spilled++;
            return false;
        }
        // 按中间换算：船歪着时脚下那一点会偏到隔壁格子里
        double mid = e.getBbHeight() / 2;
        Vec3 in = e.position().add(0, mid, 0), at = p.shown(in).subtract(0, mid, 0), way = p.turned(in, Vec3.directionFromRotation(e.getXRot(), e.getYRot()));
        Vec3 with = p.velocityAt(p.real(in)).scale(0.05);
        if (p.fold() != null) with = p.fold().turned(p.real(in), with);
        e.setDeltaMovement(p.turned(in, e.getDeltaMovement()).add(with));
        e.setLevel(owner);
        e.setPos(at);
        e.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        e.setXRot((float) -Math.toDegrees(Math.asin(Math.clamp(way.y, -1, 1))));
        e.setOldPosAndRot();
        return Aboard.out(() -> owner.addFreshEntity(e));
    }

    @Override
    public boolean addWithUUID(Entity e) {
        return addFreshEntity(e);
    }

    /** 压力板、漏斗、箱子数人都来这里问：到真世界里找，按船的格子筛。返回的实体还在真世界。 */
    private <T extends Entity> void find(AABB box, Consumer<AABB> ask, List<T> found, List<? super T> out) {
        Piece p = piece(BlockPos.containing(box.getCenter()));
        if (p == null) return;
        Pose pose = p.pose();
        Vec3 c = p.shown(box.getCenter()), h = new Vec3(box.getXsize() / 2, box.getYsize() / 2, box.getZsize() / 2);
        Vec3 m = box.getCenter(), u = p.turned(m, new Vec3(h.x, 0, 0)), v = p.turned(m, new Vec3(0, h.y, 0)), w = p.turned(m, new Vec3(0, 0, h.z));
        AABB there = AABB.ofSize(c, 2 * (Math.abs(u.x) + Math.abs(v.x) + Math.abs(w.x)), 2 * (Math.abs(u.y) + Math.abs(v.y) + Math.abs(w.y)), 2 * (Math.abs(u.z) + Math.abs(v.z) + Math.abs(w.z)));
        Aboard.out(() -> {   // 正在动手的那个人也要找得到
            ask.accept(there);
            return null;
        });
        for (T e : found) if (p.box(e).intersects(box)) out.add(e);
    }

    @Override
    public List<Entity> getEntities(@Nullable Entity except, AABB box, Predicate<? super Entity> filter) {
        List<Entity> found = new ArrayList<>(), out = new ArrayList<>();
        find(box, b -> found.addAll(owner.getEntities(except, b, filter)), found, out);
        return out;
    }

    @Override
    public <T extends Entity> List<T> getEntities(EntityTypeTest<Entity, T> type, AABB box, Predicate<? super T> filter) {
        List<T> found = new ArrayList<>(), out = new ArrayList<>();
        find(box, b -> found.addAll(owner.getEntities(type, b, filter)), found, out);
        return out;
    }

    @Override
    public <T extends Entity> void getEntities(EntityTypeTest<Entity, T> type, AABB box, Predicate<? super T> filter, List<? super T> out, int max) {
        for (T e : getEntities(type, box, filter)) {
            if (out.size() >= max) return;
            out.add(e);
        }
    }

    /** 附魔台、刷怪笼找人。 */
    @Override
    public @Nullable Player getNearestPlayer(double x, double y, double z, double range, @Nullable Predicate<Entity> filter) {
        Vec3 at = real(new Vec3(x, y, z));
        return owner.getNearestPlayer(at.x, at.y, at.z, range, filter);
    }

    @Override
    public boolean hasNearbyAlivePlayer(double x, double y, double z, double range) {
        Vec3 at = real(new Vec3(x, y, z));
        return owner.hasNearbyAlivePlayer(at.x, at.y, at.z, range);
    }

    /** 真世界的幽匿感测体也听得见船上的动静。 */
    @Override
    public void gameEvent(Holder<net.minecraft.world.level.gameevent.GameEvent> event, Vec3 at, net.minecraft.world.level.gameevent.GameEvent.Context context) {
        super.gameEvent(event, at, context);
        Vec3 to = real(at);
        if (to != at || !FarZone.far(BlockPos.containing(at))) owner.gameEvent(event, to, context);
    }

    @Override
    public <T extends ParticleOptions> int sendParticles(T type, double x, double y, double z, int count, double dx, double dy, double dz, double speed) {
        Vec3 at = real(new Vec3(x, y, z));
        return Aboard.out(() -> owner.sendParticles(type, at.x, at.y, at.z, count, dx, dy, dz, speed));
    }

    @Override
    public Explosion explode(@Nullable Entity source, @Nullable DamageSource damage, @Nullable ExplosionDamageCalculator calculator, double x, double y, double z,
                             float radius, boolean fire, ExplosionInteraction interaction, ParticleOptions small, ParticleOptions large, Holder<SoundEvent> sound) {
        Vec3 at = real(new Vec3(x, y, z));
        return Aboard.out(() -> owner.explode(source, damage, calculator, at.x, at.y, at.z, radius, fire, interaction, small, large, sound));
    }

    // ---- 声音和特效 ----

    /** 原版按维度广播的包（{@code PlayerListMixin}）。隐藏世界里没有玩家，换算以后发到真世界。返回 false = 不归这里管。 */
    public static boolean route(@Nullable Player except, double x, double y, double z, double radius, ResourceKey<Level> dimension, Packet<?> packet) {
        if (ALL.isEmpty()) return false;
        boolean far = FarZone.far((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        for (SpaceLevel s : ALL.values()) {
            boolean own = s.dimension() == dimension;
            if (!own && !(far && s.owner.dimension() == dimension)) continue;   // 拿着船上的坐标在真世界放声音的
            Ship p = s.ship(BlockPos.containing(x, y, z));
            if (p != null) s.route(p, except, new Vec3(x, y, z), radius, packet);
            else if (own && !far) {   // 实体生成时已经挪到真世界，原版接着拿它的位置放声音（点 TNT）
                Vec3 at = new Vec3(x, y, z);
                Aboard.out(() -> {
                    s.getServer().getPlayerList().broadcast(except, at.x, at.y, at.z, radius, s.owner.dimension(), packet);
                    return null;
                });
            }
            return own || p != null;
        }
        return false;
    }

    private void route(Ship p, @Nullable Player except, Vec3 at, double radius, Packet<?> packet) {
        Packet<?> out;
        if (packet instanceof ClientboundBlockEventPacket e) {
            if (p instanceof Piece own) own.event(e.getPos(), e.getBlock(), e.getB0(), e.getB1());
            return;
        } else if (packet instanceof ClientboundSoundPacket s) {
            Vec3 to = p.shown(at);
            at = to;
            out = new ClientboundSoundPacket(s.getSound(), s.getSource(), to.x, to.y, to.z, s.getVolume(), s.getPitch(), s.getSeed());
        } else if (packet instanceof ClientboundLevelEventPacket e) {
            at = p.shown(Vec3.atCenterOf(e.getPos()));
            out = e;   // 位置留着船上的：客户端要拿它读方块、认出是哪台唱片机
        } else {   // 别的（跟着实体的声音、模组自己的包）不认识，原样给附近的人
            at = p.shown(at);
            out = packet;
        }
        getServer().getPlayerList().broadcast(except, at.x, at.y, at.z, radius, owner.dimension(), out);
    }

    /** 裂纹发给真世界里离得近的人。 */
    @Override
    public void destroyBlockProgress(int breaker, BlockPos pos, int progress) {
        Vec3 at = real(Vec3.atCenterOf(pos));
        Aboard.out(() -> {
            for (ServerPlayer p : owner.players())
                if (p.getId() != breaker && p.distanceToSqr(at) < 1024) p.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket(breaker, pos, progress));
            return null;
        });
    }

    // ---- 推进 ----

    // Explicit opt-in: one tick per interval, no catch-up. Never mark clocks, redstone,
    // inventories, propulsion or any machine that needs fixed-time simulation.
    private static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> SLOW_TICK =
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK,
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID,"idle_space_tick"));
    private int slowInterval;
    private final java.util.IdentityHashMap<com.gaodynasty.gdynworld.internal.physics.backend.BodyBase,Boolean>
            distances=new java.util.IdentityHashMap<>();

    @Override public void addBlockEntityTicker(TickingBlockEntity ticker) {
        super.addBlockEntityTicker(new TickingBlockEntity() {
            @Override public BlockPos getPos() { return ticker.getPos(); }
            @Override public boolean isRemoved() { return ticker.isRemoved(); }
            @Override public String getType() { return ticker.getType(); }
            @Override public void tick() {
                if (slowInterval>1) {
                    var pos=getPos();
                    int phase=pos.getX()*31+pos.getY()*17+pos.getZ();
                    if (((owner.getServer().getTickCount()+phase)&(slowInterval-1))!=0 && getBlockState(pos).is(SLOW_TICK)) {
                        var part=piece(pos);
                        if (part!=null && !part.air.busy && distances.computeIfAbsent(part.body(),
                                b -> SpaceLod.remote(owner,b))) return;
                    }
                }
                ticker.tick();
            }
        });
    }

    private void run() {
        if (chunks.count() <= (parts == null ? 0 : 1)) return;   // 只有模型零件，或者全都闲着收起来了
        resetEmptyTime();   // 没有玩家的世界原版 300 刻后就不推进方块实体了
        if (com.gaodynasty.gdynworld.internal.config.GdynServerConfig.idleSpaceLod()
                && net.minecraft.core.registries.BuiltInRegistries.BLOCK.getTag(SLOW_TICK).isPresent())
            slowInterval=SpaceLod.period();
        try {
            tick(() -> true);
        } finally {
            slowInterval=0;
            distances.clear();
        }
    }

    @EventBusSubscriber(modid = GdynWorld.MOD_ID)
    static final class Events {
        /** 临时世界关掉，它的隐藏世界也不留。 */
        @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
        static void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
            if (event.getLevel() instanceof ServerLevel level) ALL.remove(level);
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        static void onLevelTick(LevelTickEvent.Post event) {
            if (ALL.isEmpty() || !(event.getLevel() instanceof ServerLevel level)) return;
            SpaceLevel space = ALL.get(level);
            if (space != null) space.run();
        }

        @SubscribeEvent
        static void onStopping(ServerStoppingEvent event) {
            for (SpaceLevel space : ALL.values()) {
                try {
                    space.close();
                } catch (Exception e) {
                    LOGGER.error("Could not close {}", space.dimension().location(), e);
                }
            }
            ALL.clear();
        }
    }
}
