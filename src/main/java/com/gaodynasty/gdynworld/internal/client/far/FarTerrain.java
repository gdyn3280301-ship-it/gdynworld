package com.gaodynasty.gdynworld.internal.client.far;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.mixin.client.BiomeSeedAccessor;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import com.gaodynasty.gdynworld.internal.far.FarNet;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/**
 * 远景（docs/RENDER-PLAN.md「视野远景」）：走过的地方记在本机，没走过的向服务端要（后台生成），超出原版视距的部分用简化的网格画出来。默认关。
 * 这里管开关、收区块、雾和远平面；数据在 {@link FarWorld}，画在 {@link FarRenderer}。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class FarTerrain {
    /** 区块刚到时光照还没算完，等一会儿再拍；改过的方块攒一攒。 */
    private static final int AFTER_LOAD = 40, AFTER_CHANGE = 200;

    private static @Nullable FarWorld world;
    private static final FarRenderer renderer = new FarRenderer();
    private static final Long2LongOpenHashMap due = new Long2LongOpenHashMap();
    private static long ticks;
    /** 这一帧的地形雾是普通的雾（没失明、没在水里、不是下界）。 */
    private static boolean clear;

    private FarTerrain() {}

    private static boolean suits(ClientLevel level) {
        return !level.dimensionType().hasCeiling() && !level.dimension().location().getPath().startsWith("arena/");
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        ticks++;
        var mc = Minecraft.getInstance();
        boolean on = mc.level != null && GdynClientConfig.farTerrain() && suits(mc.level);
        if (world != null && (!on || world.level != mc.level)) close(false);
        if (!on) return;
        if (world == null) open(mc.level);
        world.blocks.tick();
        if (mc.player != null) {
            var eye = mc.gameRenderer.getMainCamera().getPosition();
            world.eyeX = eye.x;
            world.eyeZ = eye.z;
            world.view = mc.options.getEffectiveRenderDistance();
            world.reach = GdynClientConfig.farGenerate() ? (int) reach() : 0;
            for (FarNet.Ask a; (a = world.asks.poll()) != null; ) PacketDistributor.sendToServer(a);
        }
        long until = System.nanoTime() + 1_500_000;
        for (var it = due.long2LongEntrySet().fastIterator(); it.hasNext() && world.backlog() < 64 && System.nanoTime() < until; ) {
            var e = it.next();
            if (e.getLongValue() > ticks) continue;
            long key = e.getLongKey();   // 删掉以后这个条目就不能再读了
            it.remove();
            LevelChunk c = mc.level.getChunkSource().getChunk(ChunkPos.getX(key), ChunkPos.getZ(key), ChunkStatus.FULL, false);
            if (c != null) world.capture(new FarCapture(mc.level, c));
        }
    }

    private static void open(ClientLevel level) {
        var mc = Minecraft.getInstance();
        var single = mc.getSingleplayerServer();
        var server = mc.getCurrentServer();
        Path root = single != null ? single.getWorldPath(LevelResource.ROOT).normalize().resolve("gdynworld/far")
                : mc.gameDirectory.toPath().resolve("gdynworld/far").resolve(server == null ? "unknown" : clean(server.ip));
        // 种子的哈希也进目录名：同一个地址后面换了世界，不会把旧世界画出来
        String name = clean(level.dimension().location().toString()) + "-" + Long.toHexString(((BiomeSeedAccessor) level.getBiomeManager()).gdynworld$seed());
        world = new FarWorld(level, root, name, GdynClientConfig.farDisk() * 1048576L);
        due.clear();
        var p = mc.player == null ? ChunkPos.ZERO : mc.player.chunkPosition();
        int r = mc.options.getEffectiveRenderDistance() + 2;
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++)
            if (level.getChunkSource().hasChunk(p.x + x, p.z + z)) due.put(ChunkPos.asLong(p.x + x, p.z + z), ticks + AFTER_LOAD);
    }

    private static String clean(String s) {
        return s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
    }

    private static void close(boolean wait) {
        if (world != null) world.close(wait);
        world = null;
        due.clear();
        renderer.close();
    }

    @SubscribeEvent
    static void quit(GameShuttingDownEvent event) {
        if (world != null) world.close(true);
        world = null;
    }

    @SubscribeEvent
    static void loaded(ChunkEvent.Load event) {
        if (world != null && event.getLevel() == world.level && !FarZone.far(event.getChunk().getPos().x, event.getChunk().getPos().z))
            due.put(event.getChunk().getPos().toLong(), ticks + AFTER_LOAD);
    }

    @SubscribeEvent
    static void unloaded(ChunkEvent.Unload event) {
        if (world == null || event.getLevel() != world.level || !(event.getChunk() instanceof LevelChunk c)) return;
        if (due.containsKey(c.getPos().toLong())) {
            due.remove(c.getPos().toLong());
            world.capture(new FarCapture(world.level, c));
        }
    }

    public static void blockChanged(Level level, BlockPos pos) {
        if (world != null && level == world.level) due.putIfAbsent(ChunkPos.asLong(pos), ticks + AFTER_CHANGE);
    }

    /** 服务端送来的一块。 */
    public static void reply(FarNet.Reply r) {
        if (world != null && world.level.dimension().location().equals(r.dimension())) world.receive(r);
    }

    // ---- 雾和远平面 ----

    public static float reach() {
        return GdynClientConfig.farDistance() * 16;
    }

    /** 原版的远平面不够远时推出去。 */
    public static float depthFar(float vanilla) {
        return world == null ? vanilla : Math.max(vanilla, reach() * 1.5F);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void fog(ViewportEvent.RenderFog event) {
        if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) return;
        float vanilla = Minecraft.getInstance().gameRenderer.getRenderDistance();
        clear = world != null && event.getType() == FogType.NONE && event.getFarPlaneDistance() >= Math.max(vanilla, 32) * 0.99F && reach() > vanilla;
        if (!clear) return;
        event.setFarPlaneDistance(reach());
        event.setNearPlaneDistance(reach() * 0.55F);
        event.setCanceled(true);
    }

    /** 原版的云只有三百多格宽，雾推远以后边会露出来：画云时换近一点的雾。 */
    public static void clouds(Runnable draw) {
        if (!clear) {
            draw.run();
            return;
        }
        float start = RenderSystem.getShaderFogStart(), end = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(Math.min(start, 200));
        RenderSystem.setShaderFogEnd(Math.min(end, 380));
        try {
            draw.run();
        } finally {
            RenderSystem.setShaderFogStart(start);
            RenderSystem.setShaderFogEnd(end);
        }
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS || com.gaodynasty.gdynworld.internal.client.fx.WorldView.drawing() || world == null || world.level != Minecraft.getInstance().level) return;
        renderer.draw(world, event, clear);
    }

    /** 资源包重载：方块颜色重算（已经存下的地方等再去一次才更新），着色器变了（或者上次没编成）才重编。 */
    public static void reload(boolean shaders) {
        if (shaders || renderer.failed) renderer.forgetShader();
        if (world != null) world.blocks.forget();
    }

    /** 测试和性能面板用。 */
    public static String stats() {
        return world == null ? "off" : renderer.stats(world) + "; received " + world.received.get() + "; server: " + com.gaodynasty.gdynworld.internal.far.FarServer.stats();
    }
}
