package com.gaodynasty.gdynworld.internal.testing;

import com.gaodynasty.gdynworld.api.test.TestGuest;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** 测试服这边管远程测试客户端：开端口、叫它进来、收它报的位置。测试服平时跑多快算多快，它在的时候压回每秒 20 刻。 */
public final class Guests {
    private static final long TICK = 50_000_000L;
    private static int port;
    private static boolean wanted;
    private static @Nullable TestGuest guest;
    private static long next;
    private static @Nullable TestSite sent;

    private Guests() {}

    private static Path note() {
        return TestMode.DIR.resolveSibling("test-guest").resolve("join.json");
    }

    static void want(MinecraftServer server, boolean on) throws IOException {
        if (on == wanted) return;
        wanted = on;
        if (!on) {
            Files.deleteIfExists(note());
            if (guest != null) guest.raw().connection.disconnect(Component.literal("Not needed now"));
            guest = null;
            return;
        }
        if (port == 0) {
            var list = server.getPlayerList();
            list.setViewDistance(8);
            list.setSimulationDistance(8);
            var here = InetAddress.getByName("127.0.0.1");
            try (var s = new ServerSocket(0, 1, here)) {
                port = s.getLocalPort();
            }
            server.getConnection().startTcpServerListener(here, port);
        }
        invite();
    }

    private static void invite() throws IOException {
        Files.createDirectories(note().getParent());
        Path part = note().resolveSibling("join.part");
        Files.writeString(part, "{\"port\":" + port + ",\"pid\":" + ProcessHandle.current().pid() + "}");
        Files.move(part, note(), StandardCopyOption.REPLACE_EXISTING);
    }

    static void close() {
        if (!wanted) return;   // 这张条子各个测试槽共用，别的测试服退出时不能删
        try {
            Files.deleteIfExists(note());
        } catch (IOException ignored) {   // 客户端看见测试服没了也会自己退出
        }
    }

    static void told(Player player, GuestNet.Seen seen) {
        if (guest == null || guest.raw() != player) {
            if (guest == null || guest.raw().hasDisconnected()) {
                guest = guest == null ? new TestGuest() : guest;
                guest.joined((ServerPlayer) player);
            } else return;
        }
        guest.told(seen);
    }

    static boolean here() {
        return guest != null && !guest.raw().hasDisconnected() && guest.seen() != null && guest.seen().ready();
    }

    /** 站到场地上、收齐区块了没有。 */
    static boolean at(TestSite site) {
        if (!here()) return false;
        Vec3 middle = site.at(0, 0, 0);
        if (sent != site) {
            sent = site;
            guest.mode(GameType.SURVIVAL);
            guest.teleport(middle);
            return false;
        }
        return guest.seen().ready() && guest.position().distanceTo(middle) < 1;
    }

    public static TestGuest get(TestSite site) {
        if (guest == null || sent != site) throw new IllegalStateException("No remote client here, write @Test(guests = 1) and run with --guest");
        return guest;
    }

    static void reset() {
        if (guest != null && !guest.raw().hasDisconnected()) guest.reset();
    }

    /** 上一次叫它退出、再叫它进来。 */
    public static void again() {
        guest.raw().connection.disconnect(Component.literal("Test: leave and come back"));
    }

    static void pace(MinecraftServer server) {
        if (guest == null) return;
        long now = System.nanoTime();
        if (next < now - 10 * TICK) next = now;
        while (now < next) {
            // 等的时候也收包，不然位置会一阵一阵地到
            server.managedBlock(() -> System.nanoTime() >= next || server.getPendingTasksCount() == 0);
            java.util.concurrent.locks.LockSupport.parkNanos(Math.min(1_000_000, Math.max(1, next - System.nanoTime())));
            now = System.nanoTime();
        }
        next += TICK;
    }
}
