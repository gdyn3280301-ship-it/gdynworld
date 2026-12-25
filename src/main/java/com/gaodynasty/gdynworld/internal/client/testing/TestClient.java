package com.gaodynasty.gdynworld.internal.client.testing;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.testing.Overlay;
import com.gaodynasty.gdynworld.internal.testing.Shots;
import com.gaodynasty.gdynworld.internal.testing.TestHost;
import com.gaodynasty.gdynworld.internal.testing.TestMode;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** 测试客户端：自己开一个平坦世界，旁观者当镜头，按测试给的机位拍照。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class TestClient {
    /** 等画面稳定：插值追上最新位置、区块网格建好。 */
    private static final int SETTLE = 10, SAME_VIEW = 4, LIMIT = 200;

    private record Job(Path file, Vec3 from, Vec3 to, List<Overlay.Line> lines, CompletableFuture<Void> done) {}

    private static boolean opened;
    private static volatile @Nullable Job job;
    private static int waited, settle;
    private static Vec3 lastFrom, lastTo;

    private TestClient() {}

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (!TestMode.ON) return;
        var mc = Minecraft.getInstance();
        if (!opened) {
            if (!(mc.screen instanceof TitleScreen) || mc.getOverlay() != null) return;
            opened = true;
            Shots.camera = CAMERA;
            TestHost.quit = () -> mc.execute(mc::stop);
            mc.options.hideGui = true;
            String name = "test";
            mc.createWorldOpenFlows().createFreshLevel(name,
                    new LevelSettings(name, GameType.SPECTATOR, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(0, false, false),
                    r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow("normal".equals(System.getenv("LORDERA_TEST_WORLD")) ? WorldPresets.NORMAL : WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            return;
        }
        if (mc.level != null && mc.screen != null && !Shots.keepScreens) {
            Shots.screens.add(mc.screen.getClass().getSimpleName());
            mc.setScreen(null);
        }
        if (mc.player == null) return;
        Job j = job;
        if (j != null) {
            aim(mc, j.from, j.to);
            waited++;
        }
        if (bench != null) {
            aim(mc, bench.from, bench.to);
            waited++;
        }
        Press p = press;
        if (pressing != null) pressing.setDown(false);   // 上一次还没松手就换了下一次
        pressing = null;
        if (p == null) return;
        aim(mc, p.from, p.to);
        mc.options.hideGui = p.left <= 0;
        var key = p.button == 1 ? mc.options.keyAttack : p.button == 2 ? mc.options.keyPickItem : mc.options.keyUse;
        // 第一刻先让准星对准，下一刻才按下
        if (p.left == p.ticks) {
            p.frame = frames;
            p.left--;
            return;
        }
        // 卡的时候一帧里会连走几刻，准星是按帧算的，等它真的画过
        if (p.left == p.ticks - 1 && frames < p.frame + 2) return;
        p.left--;
        if (p.left == p.ticks - 2) net.minecraft.client.KeyMapping.click(key.getKey());
        key.setDown(p.left >= 0);
        if (p.left >= 0) pressing = key;
        if (p.left < 0) press = null;
    }

    private static final class Press {
        final Vec3 from, to;
        final int button;
        final int ticks;
        long frame = -1;
        int left;

        Press(Vec3 from, Vec3 to, int button, int ticks) {
            this.from = from;
            this.to = to;
            this.button = button;
            this.ticks = left = ticks + 2;
        }
    }

    private static long frames;

    private static volatile @Nullable Press press;
    private static net.minecraft.client.@Nullable KeyMapping pressing;

    private static final Shots.Camera CAMERA = new Shots.Camera() {
        @Override public void press(Vec3 from, Vec3 to, int button, int ticks) {
            press = new Press(from, to, button, ticks);
        }

        @Override public boolean loaded(ChunkPos c) {
            var level = Minecraft.getInstance().level;
            return com.gaodynasty.gdynworld.internal.client.script.ClientScripts.ready() && level != null && level.getChunkSource().hasChunk(c.x, c.z);   // ClientLevel.hasChunk 永远是 true
        }

        @Override public CompletableFuture<Void> screen(Path file) {
            var done = new CompletableFuture<Void>();
            Minecraft.getInstance().execute(() -> {
                screenAfter = 3;   // 先让它重排、重画
                screenFile = file;
                screenDone = done;
            });
            return done;
        }

        @Override public CompletableFuture<com.google.gson.JsonObject> bench(Vec3 from, Vec3 to, double seconds, java.util.function.@Nullable Consumer<Boolean> toggle) {
            var b = new ClientBench(from, to, seconds, toggle);
            Minecraft.getInstance().execute(() -> {
                if (bench != null) bench.close();
                waited = 0;
                bench = b;
            });
            return b.done;
        }

        @Override public CompletableFuture<Void> take(Path file, ServerLevel level, Vec3 from, Vec3 to, boolean overlay) {
            return TestClient.take(file, level, from, to, overlay);
        }
    };

    private static CompletableFuture<Void> take(Path file, ServerLevel level, Vec3 from, Vec3 to, boolean overlay) {
        var j = new Job(file, from, to, overlay ? Overlay.of(level, to, 48) : List.of(), new CompletableFuture<>());
        Minecraft.getInstance().execute(() -> {
            waited = 0;
            settle = from.equals(lastFrom) && to.equals(lastTo) ? SAME_VIEW : SETTLE;   // 连拍机位不动，只等插值
            lastFrom = from;
            lastTo = to;
            Minecraft.getInstance().getEntityRenderDispatcher().setRenderHitBoxes(overlay);
            job = j;
        });
        return j.done;
    }

    private static void aim(Minecraft mc, Vec3 from, Vec3 to) {
        var p = mc.player;
        Vec3 d = to.subtract(from);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z)), pitch = (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance()));
        p.setDeltaMovement(Vec3.ZERO);
        p.moveTo(from.x, from.y - p.getEyeHeight(), from.z, yaw, pitch);
        p.setYHeadRot(yaw);
        p.yHeadRotO = yaw;
    }

    @SubscribeEvent
    static void sound(net.neoforged.neoforge.client.event.sound.PlaySoundEvent event) {
        if (TestMode.ON && event.getSound() != null) Shots.sounds.add(event.getSound().getLocation().toString());
    }

    private static @Nullable Path screenFile;
    private static CompletableFuture<Void> screenDone;
    private static int screenAfter;

    @SubscribeEvent
    static void screenFrame(RenderFrameEvent.Post event) {
        if (screenFile == null || --screenAfter > 0) return;
        Path file = screenFile;
        screenFile = null;
        try (var image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            image.writeToFile(file);
            screenDone.complete(null);
        } catch (Throwable t) {
            screenDone.completeExceptionally(t);
        }
    }

    private static @Nullable ClientBench bench;
    private static int drawn, steady;

    /** 看得见的区段都建好了，而且连着几帧没再多出来。刚换机位时排队是空的，只看排队会拍到一片天。 */
    private static boolean built(Minecraft mc) {
        int now = mc.levelRenderer.countRenderedSections();
        boolean same = now == drawn && mc.levelRenderer.hasRenderedAllSections() && mc.levelRenderer.isSectionCompiled(mc.gameRenderer.getMainCamera().getBlockPosition());
        drawn = now;
        steady = same ? steady + 1 : 0;
        return steady >= (now > 0 ? 4 : 40);   // 真的只有天的，多等一会儿也就认了
    }

    @SubscribeEvent
    static void benchBefore(RenderFrameEvent.Pre event) {
        if (bench != null) bench.before(waited >= SETTLE && (waited >= LIMIT || Minecraft.getInstance().levelRenderer.hasRenderedAllSections()));
    }

    @SubscribeEvent
    static void frame(RenderFrameEvent.Post event) {
        frames++;
        if (bench != null) {
            bench.after();
            if (bench.done.isDone()) bench = null;
        }
        Job j = job;
        if (j == null) return;
        var mc = Minecraft.getInstance();
        if (!built(mc) && waited < LIMIT || waited < settle) return;
        job = null;
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(j.file);
            j.done.complete(null);
        } catch (Throwable t) {
            j.done.completeExceptionally(t);
        } finally {
            mc.getEntityRenderDispatcher().setRenderHitBoxes(false);
        }
    }

    @SubscribeEvent
    static void lines(RenderLevelStageEvent event) {
        if (com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.active()) return;
        Job j = job;
        if (j == null || j.lines.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        Vec3 eye = event.getCamera().getPosition();
        var buffers = mc.renderBuffers().bufferSource();
        VertexConsumer out = buffers.getBuffer(RenderType.lines());
        PoseStack.Pose pose = event.getPoseStack().last();
        for (Overlay.Line l : j.lines) {
            Vec3 a = l.from().subtract(eye), b = l.to().subtract(eye), n = b.subtract(a).normalize();
            for (Vec3 v : new Vec3[]{a, b}) out.addVertex(pose, (float) v.x, (float) v.y, (float) v.z).setColor(l.color()).setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
        }
        buffers.endBatch(RenderType.lines());
    }
}
