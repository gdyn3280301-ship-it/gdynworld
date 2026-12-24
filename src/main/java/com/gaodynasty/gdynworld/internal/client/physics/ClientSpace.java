package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.physics.space.PieceSync;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.ticks.BlackholeTickAccess;
import net.minecraft.world.ticks.LevelTickAccess;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** 客户端那份隐藏世界：坐标和服务端一样，只放看得见的方块片。声音、粒子换算后交给真世界。 */
final class ClientSpace extends Level {
    private static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "space"));

    final ClientLevel real;
    private final Chunks chunks = new Chunks();

    ClientSpace(ClientLevel real) {
        super(real.getLevelData(), KEY, real.registryAccess(), real.dimensionTypeRegistration(), real.getProfilerSupplier(), true, false, 0, 1000000);
        this.real = real;
    }

    private final class Chunks extends ChunkSource {
        final Long2ObjectOpenHashMap<LevelChunk> all = new Long2ObjectOpenHashMap<>();
        private final LevelLightEngine light = new LevelLightEngine(this, false, false);

        // 只有方块片的地里有区块，地外面也当场给一个空的：邻居查询不会碰到 null
        @Override
        public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean require) {
            long k = ChunkPos.asLong(x, z);
            LevelChunk c = all.get(k);
            if (c == null) all.put(k, c = new LevelChunk(ClientSpace.this, new ChunkPos(x, z)));
            return c;
        }

        @Override public void tick(BooleanSupplier hasTimeLeft, boolean tickChunks) {}
        @Override public String gatherStats() { return Integer.toString(all.size()); }
        @Override public int getLoadedChunksCount() { return all.size(); }
        @Override public LevelLightEngine getLightEngine() { return light; }
        @Override public BlockGetter getLevel() { return ClientSpace.this; }
    }

    /** 一片没了：它那块地的区块全扔掉。 */
    void forget(int land) {
        chunks.all.values().removeIf(c -> {
            if (PieceSync.land(c.getPos().getWorldPosition()) != land) return false;
            c.clearAllBlockEntities();
            return true;
        });
    }

    private @Nullable ClientPieces.Piece piece(BlockPos at) {
        return ClientPieces.in(PieceSync.land(at));
    }

    private Vec3 out(double x, double y, double z) {
        return com.gaodynasty.gdynworld.internal.physics.space.FarZone.real(real, x, y, z);
    }

    // ---- 画面 ----

    @Override
    public int getBrightness(LightLayer type, BlockPos pos) {
        var p = piece(pos);
        if (p == null) return type == LightLayer.SKY ? 15 : 0;
        BlockPos c = pos.subtract(p.base);
        return type == LightLayer.SKY ? p.light.sky(c) : p.light.block(c);
    }

    @Override
    public float getShade(Direction d, boolean shade) {
        return real.getShade(d, shade);
    }

    @Override
    public int getBlockTint(BlockPos pos, ColorResolver resolver) {
        Vec3 at = out(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        return at == null ? -1 : real.getBlockTint(BlockPos.containing(at), resolver);
    }

    @Override
    public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) {
        return real.getUncachedNoiseBiome(x, y, z);
    }

    @Override
    public void onBlockStateChange(BlockPos pos, BlockState from, BlockState to) {
        var p = piece(pos);
        if (p != null) p.put(pos.subtract(p.base), to);
    }

    @Override
    public @Nullable Player getPlayerByUUID(UUID id) {
        return real.getPlayerByUUID(id);
    }

    @Override
    public void sendBlockUpdated(BlockPos pos, BlockState from, BlockState to, int flags) {
        var p = piece(pos);
        if (p != null) p.changed(pos.subtract(p.base));
    }

    @Override
    public void addParticle(ParticleOptions type, double x, double y, double z, double dx, double dy, double dz) {
        addParticle(type, false, x, y, z, dx, dy, dz);
    }

    @Override
    public void addParticle(ParticleOptions type, boolean force, double x, double y, double z, double dx, double dy, double dz) {
        var p = piece(BlockPos.containing(x, y, z));
        if (p == null) return;
        Vec3 at = p.real(new Vec3(x, y, z)), v = p.pose().rotate(new Vec3(dx, dy, dz));
        real.addParticle(type, force, at.x, at.y, at.z, v.x, v.y, v.z);
    }

    @Override
    public void playLocalSound(double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch, boolean delay) {
        Vec3 at = out(x, y, z);
        if (at != null) real.playLocalSound(at.x, at.y, at.z, sound, source, volume, pitch, delay);
    }

    @Override
    public void playSeededSound(@Nullable Player except, double x, double y, double z, Holder<SoundEvent> sound, SoundSource source, float volume, float pitch, long seed) {
        Vec3 at = out(x, y, z);
        if (at != null) real.playSeededSound(except, at.x, at.y, at.z, sound, source, volume, pitch, seed);
    }

    @Override
    public void playSeededSound(@Nullable Player except, Entity entity, Holder<SoundEvent> sound, SoundSource source, float volume, float pitch, long seed) {
        real.playSeededSound(except, entity, sound, source, volume, pitch, seed);
    }

    @Override
    public void levelEvent(@Nullable Player except, int type, BlockPos pos, int data) {
        real.levelEvent(except, type, pos, data);   // 里面放的声音、粒子各自换算
    }

    // ---- 其余的 ----

    @Override public ChunkSource getChunkSource() { return chunks; }
    @Override public void gameEvent(Holder<GameEvent> event, Vec3 pos, GameEvent.Context context) {}
    @Override public LevelTickAccess<Block> getBlockTicks() { return BlackholeTickAccess.emptyLevelList(); }
    @Override public LevelTickAccess<Fluid> getFluidTicks() { return BlackholeTickAccess.emptyLevelList(); }
    @Override public String gatherChunkSourceStats() { return chunks.gatherStats(); }
    @Override public @Nullable Entity getEntity(int id) { return real.getEntity(id); }
    @Override public TickRateManager tickRateManager() { return real.tickRateManager(); }
    @Override public @Nullable MapItemSavedData getMapData(MapId id) { return real.getMapData(id); }
    @Override public void setMapData(MapId id, MapItemSavedData data) {}
    @Override public MapId getFreeMapId() { return real.getFreeMapId(); }
    @Override public void destroyBlockProgress(int id, BlockPos pos, int progress) {}
    @Override public Scoreboard getScoreboard() { return real.getScoreboard(); }
    @Override public RecipeManager getRecipeManager() { return real.getRecipeManager(); }
    @Override public PotionBrewing potionBrewing() { return real.potionBrewing(); }
    @Override public List<? extends Player> players() { return List.of(); }
    @Override public FeatureFlagSet enabledFeatures() { return real.enabledFeatures(); }
    @Override public void setDayTimeFraction(float v) {}
    @Override public float getDayTimeFraction() { return real.getDayTimeFraction(); }
    @Override public float getDayTimePerTick() { return real.getDayTimePerTick(); }
    @Override public void setDayTimePerTick(float v) {}

    private static final LevelEntityGetter<Entity> NOBODY = new LevelEntityGetter<>() {
        @Override public @Nullable Entity get(int id) { return null; }
        @Override public @Nullable Entity get(UUID id) { return null; }
        @Override public Iterable<Entity> getAll() { return List.of(); }
        @Override public <U extends Entity> void get(EntityTypeTest<Entity, U> type, AbortableIterationConsumer<U> out) {}
        @Override public void get(AABB box, Consumer<Entity> out) {}
        @Override public <U extends Entity> void get(EntityTypeTest<Entity, U> type, AABB box, AbortableIterationConsumer<U> out) {}
    };

    @Override protected LevelEntityGetter<Entity> getEntities() {
        return NOBODY;
    }

    /** 真世界里的实体按船的格子筛；自己正换算在这边时直接比。 */
    private <T extends Entity> void find(AABB box, java.util.function.Function<AABB, List<T>> ask, Consumer<T> out) {
        var p = piece(BlockPos.containing(box.getCenter()));
        if (p == null) return;
        double r = Math.sqrt(box.getXsize() * box.getXsize() + box.getYsize() * box.getYsize() + box.getZsize() * box.getZsize());
        for (T e : ask.apply(AABB.ofSize(p.real(box.getCenter()), r, r, r))) if (p.box(e).intersects(box)) out.accept(e);
    }

    @Override public List<Entity> getEntities(@Nullable Entity except, AABB box, java.util.function.Predicate<? super Entity> filter) {
        List<Entity> out = new java.util.ArrayList<>();
        find(box, b -> real.getEntities(except, b, filter), out::add);
        var me = net.minecraft.client.Minecraft.getInstance().player;
        if (me != null && me != except && !out.contains(me) && filter.test(me) && me.getBoundingBox().intersects(box)) out.add(me);
        return out;
    }

    @Override public <T extends Entity> void getEntities(EntityTypeTest<Entity, T> type, AABB box, java.util.function.Predicate<? super T> filter, List<? super T> out, int max) {
        this.<T>find(box, b -> real.getEntities(type, b, filter), e -> {
            if (out.size() < max) out.add(e);
        });
    }

    /** 附魔台的书看人。 */
    @Override public @Nullable Player getNearestPlayer(double x, double y, double z, double range, java.util.function.@Nullable Predicate<Entity> filter) {
        Vec3 at = out(x, y, z);
        return at == null ? null : real.getNearestPlayer(at.x, at.y, at.z, range, filter);
    }

    void tick() {
        tickBlockEntities();
    }

    /** 火把、熔炉的烟和火：原版在镜头周围随机挑格子，这里按同样的机会在这一片里挑。 */
    void animate(ClientPieces.Piece p) {
        if (p.still) {
            for (long c : p.cells) if (random.nextInt(4096) < 94) {
                BlockPos at = p.base.offset(BlockPos.of(c));
                BlockState state = getBlockState(at);
                state.getBlock().animateTick(state, this, at, random);
            }
            return;
        }
        for (long s : p.sections.keySet()) {
            BlockPos o = p.base.offset(BlockPos.of(s));
            if (chunks.all.get(ChunkPos.asLong(o)) == null) continue;
            for (int i = 0; i < 94; i++) {
                BlockPos at = o.offset(random.nextInt(16), random.nextInt(16), random.nextInt(16));
                BlockState state = getBlockState(at);
                if (!state.isAir()) state.getBlock().animateTick(state, this, at, random);
            }
        }
    }
}
