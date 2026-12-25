package com.gaodynasty.gdynworld.internal.client.testing;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.physics.ClientBodies;
import com.gaodynasty.gdynworld.internal.client.script.ClientScripts;
import com.gaodynasty.gdynworld.internal.testing.GuestNet;
import com.gaodynasty.gdynworld.internal.testing.TestMode;
import com.google.gson.JsonParser;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** 联机测试的那个客户端：测试服叫它就连进去，按吩咐按键、点击，每刻报告自己画面里的位置。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class GuestClient {
    private static final AtomicInteger CORRECTED = new AtomicInteger();
    private static List<String> keys = List.of();
    private static GuestNet.@Nullable Aim aim;
    private static int button = -1, left, held, clock, shots, idle, ticks;
    private static @Nullable String shot;
    private static boolean told;
    private static String clicked = "";
    private static volatile int lag, jitter;

    private GuestClient() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void before(ClientTickEvent.Pre event) {
        if (TestMode.GUEST == null) return;
        var mc = Minecraft.getInstance();
        if (++ticks % 20 == 0 && Files.exists(TestMode.GUEST.resolve("quit"))) {
            mc.stop();
            return;
        }
        if (mc.level == null) {
            if (++idle % 40 == 0) visit(mc);
            return;
        }
        idle = 0;
        if (mc.player == null) return;
        if (mc.player.isDeadOrDying()) mc.player.respawn();
        // 暂停界面这类挡着操作的关掉，服务端脚本打开的留着
        if (mc.screen != null && com.gaodynasty.gdynworld.internal.client.uikit.ClientSessions.count() == 0) mc.setScreen(null);
        var o = mc.options;
        for (var k : Map.of("FORWARD", o.keyUp, "BACK", o.keyDown, "LEFT", o.keyLeft, "RIGHT", o.keyRight, "JUMP", o.keyJump, "SNEAK", o.keyShift, "SPRINT", o.keySprint).entrySet())
            k.getValue().setDown(keys.contains(k.getKey()));
        if (aim != null) face(mc, aim);
        if (button < 0) return;
        var key = button == 1 ? o.keyAttack : button == 2 ? o.keyPickItem : o.keyUse;
        // 第一刻先让准星对准，下一刻才按下
        if (left == held) {
            KeyMapping.click(key.getKey());
            clicked = mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult b ? b.getType() + " " + b.getBlockPos().toShortString() + " " + mc.level.getBlockState(b.getBlockPos()) : String.valueOf(mc.hitResult);
        }
        key.setDown(left <= held && left > 0);
        if (left-- <= 0) {
            button = -1;
            aim = null;
        }
    }

    private static void face(Minecraft mc, GuestNet.Aim a) {
        Vec3 to = new Vec3(a.x(), a.y(), a.z());
        if (a.body() >= 0) {
            var pose = ClientBodies.shown(a.body(), 1);
            if (pose == null) return;
            to = pose.world(to);
        }
        Vec3 d = to.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
    }

    private static void visit(Minecraft mc) {
        if (mc.getOverlay() != null || mc.screen instanceof ConnectScreen || mc.screen == null) return;
        Path note = TestMode.GUEST.resolve("join.json");
        try {
            if (!told) {   // run.py 看到这个文件才算启动好了
                told = true;
                Files.writeString(TestMode.GUEST.resolve("ready.json"), "{\"pid\":" + ProcessHandle.current().pid() + "}");
            }
            var o = Files.exists(note) ? JsonParser.parseString(Files.readString(note)).getAsJsonObject() : null;
            if (o == null || ProcessHandle.of(o.get("pid").getAsLong()).isEmpty()) {
                if (idle > 20 * 60 * 20) mc.stop();   // 二十分钟没人叫
                return;
            }
            GuestNet.orders = GuestClient::order;
            String at = "127.0.0.1:" + o.get("port").getAsInt();
            ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(at), new ServerData("test", at, ServerData.Type.OTHER), false, null);
        } catch (IOException e) {
            mc.stop();
        }
    }

    private static void order(GuestNet.Order o) {
        if (o.keys() != null) keys = o.keys();
        if (o.look() != null) aim = o.look();
        if (o.button() != null) {
            button = o.button();
            held = o.ticks();
            left = held + 1;
        }
        if (o.lag() != null) {
            lag = o.lag();
            jitter = o.jitter();
        }
        if (o.shot() != null) shot = o.shot();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void after(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (TestMode.GUEST == null || mc.level == null || mc.player == null || mc.getConnection() == null) return;
        if (!mc.getConnection().hasChannel(GuestNet.Tell.TYPE)) return;
        clock++;
        var p = mc.player;
        Map<Integer, double[]> bodies = new HashMap<>();
        ClientBodies.each((id, pose) -> bodies.put(id, new double[]{pose.position().x, pose.position().y, pose.position().z, pose.x(), pose.y(), pose.z(), pose.w()}));
        Map<String, double[]> players = new HashMap<>();
        Map<String, Float> strides = new HashMap<>();
        for (var other : mc.level.players()) {
            if (other != p) players.put(other.getGameProfile().getName(), of(other.position()));
            strides.put(other.getGameProfile().getName(), other.walkAnimation.speed());
        }
        boolean ready = true;
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) ready &= mc.level.getChunkSource().hasChunk(p.chunkPosition().x + x, p.chunkPosition().z + z);
        var seen = new GuestNet.Seen(clock, of(p.position()), of(p.getDeltaMovement()), p.onGround(), ready && mc.getOverlay() == null && ClientScripts.settled(), CORRECTED.get(),
                p.getVehicle() == null ? "" : p.getVehicle().getType().toShortString(), bodies, players, strides, clicked, mc.getFps(), shots, mc.screen == null ? null : mc.screen.getClass().getSimpleName());
        PacketDistributor.sendToServer(new GuestNet.Tell(GuestNet.JSON.toJson(seen)));
    }

    private static double[] of(Vec3 v) {
        return new double[]{v.x, v.y, v.z};
    }

    @SubscribeEvent
    static void frame(RenderFrameEvent.Post event) {
        if (shot == null || Minecraft.getInstance().level == null) return;
        var file = new File(shot);
        shot = null;
        try (var image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            image.writeToFile(file);
            shots++;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @SubscribeEvent
    static void joined(ClientPlayerNetworkEvent.LoggingIn event) {
        if (TestMode.GUEST == null) return;
        keys = List.of();
        aim = null;
        button = -1;
        lag = jitter = 0;
        var channel = event.getConnection().channel();
        channel.eventLoop().execute(() -> channel.pipeline().addBefore("packet_handler", "lordera_test_lag", new Lag()));
    }

    /** 每个包晚一点再放行，先后不变，像网速慢。 */
    private static final class Lag extends ChannelDuplexHandler {
        private long in, out;
        // 到点只放队头那个：几个包同一时刻到点时，定时器不保证先后
        private final java.util.ArrayDeque<Runnable> coming = new java.util.ArrayDeque<>(), going = new java.util.ArrayDeque<>();

        private static long due(long last) {
            long now = System.nanoTime(), wait = lag + (jitter > 0 ? ThreadLocalRandom.current().nextInt(jitter + 1) : 0);
            return Math.max(last, now + wait * 1_000_000L);
        }

        @Override public void channelRead(ChannelHandlerContext c, Object m) {
            if (m instanceof ClientboundPlayerPositionPacket) CORRECTED.incrementAndGet();
            in = due(in);
            long wait = in - System.nanoTime();
            if (wait <= 0 && lag == 0 && coming.isEmpty()) c.fireChannelRead(m);
            else {
                coming.add(() -> c.fireChannelRead(m));
                c.executor().schedule(() -> coming.remove().run(), wait, TimeUnit.NANOSECONDS);
            }
        }

        @Override public void write(ChannelHandlerContext c, Object m, ChannelPromise done) {
            out = due(out);
            long wait = out - System.nanoTime();
            if (wait <= 0 && lag == 0 && going.isEmpty()) c.write(m, done);
            else {
                going.add(() -> c.writeAndFlush(m, done));
                c.executor().schedule(() -> going.remove().run(), wait, TimeUnit.NANOSECONDS);
            }
        }
    }
}
