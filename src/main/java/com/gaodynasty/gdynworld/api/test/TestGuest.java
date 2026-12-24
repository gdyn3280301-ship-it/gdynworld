package com.gaodynasty.gdynworld.api.test;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.internal.testing.GuestNet;
import com.gaodynasty.gdynworld.internal.testing.Guests;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 通过网络连进测试服的真客户端：走路、点击、画面都是它自己算的，服务端只收到包。联机才有的毛病（延迟、错位、被拉回去）用它测。
 * 吩咐它的事要过一会才做到，之后写 {@code sleep}。
 */
public final class TestGuest {
    private ServerPlayer player;
    private GuestNet.@Nullable Seen seen;
    private final Set<TestPlayer.Key> keys = EnumSet.noneOf(TestPlayer.Key.class);

    /** 框架用。 */
    public void joined(ServerPlayer player) {
        this.player = player;
        seen = null;
    }

    public void told(GuestNet.Seen s) {
        seen = s;
    }

    public void reset() {
        release(TestPlayer.Key.values());
        lag(0, 0);
        player.stopRiding();
        player.getInventory().clearContent();
        player.setHealth(player.getMaxHealth());
        mode(GameType.SPECTATOR);
    }

    /** 服务端这边的它。 */
    public ServerPlayer raw() {
        return player;
    }

    /** 服务端以为它在哪。 */
    public Vec3 position() {
        return player.position();
    }

    /** 它最近一次报的，没报过是 null。 */
    public GuestNet.@Nullable Seen seen() {
        return seen;
    }

    /** 它自己的画面里自己在哪。 */
    public Vec3 self() {
        return vec(seen.self());
    }

    /** 它的画面里这个刚体在哪，看不见是 null。 */
    public Colliders.@Nullable Pose pose(RigidBody body) {
        return pose(seen.bodies().get(body.syncId()));
    }

    private static Colliders.@Nullable Pose pose(double @Nullable [] p) {
        return p == null ? null : new Colliders.Pose(new Vec3(p[0], p[1], p[2]), p[3], p[4], p[5], p[6]);
    }

    /** 它的画面里另一个玩家在哪，看不见是 null。 */
    public @Nullable Vec3 player(String name) {
        double[] p = seen.players().get(name);
        return p == null ? null : vec(p);
    }

    private static Vec3 vec(double[] p) {
        return new Vec3(p[0], p[1], p[2]);
    }

    private void send(GuestNet.Order order) {
        PacketDistributor.sendToPlayer(player, new GuestNet.Ask(GuestNet.JSON.toJson(order)));
    }

    // ---- 吩咐它 ----

    public void press(TestPlayer.Key... which) {
        keys.addAll(Arrays.asList(which));
        keys();
    }

    public void release(TestPlayer.Key... which) {
        Arrays.asList(which).forEach(keys::remove);
        keys();
    }

    private void keys() {
        List<String> names = new ArrayList<>();
        for (var k : keys) names.add(k.name());
        send(new GuestNet.Order(names, null, null, 0, null, 0, null));
    }

    public void look(Vec3 at) {
        send(new GuestNet.Order(null, new GuestNet.Aim(-1, at.x, at.y, at.z), null, 0, null, 0, null));
    }

    /** 盯着刚体上的一点（刚体自己的坐标），按住鼠标这么多刻：{@code button} 0 右键，1 左键，2 中键。 */
    public void click(RigidBody body, Vec3 local, int button, int ticks) {
        send(new GuestNet.Order(null, new GuestNet.Aim(body.syncId(), local.x, local.y, local.z), button, ticks, null, 0, null));
    }

    public void click(Vec3 at, int button, int ticks) {
        send(new GuestNet.Order(null, new GuestNet.Aim(-1, at.x, at.y, at.z), button, ticks, null, 0, null));
    }

    /** 网络延迟：去和回各慢这么多毫秒，再随机多慢 0～jitter。 */
    public void lag(int ms, int jitter) {
        send(new GuestNet.Order(null, null, null, 0, ms, jitter, null));
    }

    /** 它第一人称的画面存成图。 */
    public void shot(Path file) {
        send(new GuestNet.Order(null, null, null, 0, null, 0, file.toAbsolutePath().toString()));
    }

    public void teleport(Vec3 to) {
        player.setDeltaMovement(Vec3.ZERO);
        player.teleportTo(player.serverLevel(), to.x, to.y, to.z, player.getYRot(), player.getXRot());
    }

    public void mode(GameType type) {
        player.setGameMode(type);
        if (type != GameType.SPECTATOR && player.getAbilities().flying) {
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        }
    }

    public void give(ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
    }

    /** 断开，它会自己马上重新连。{@link #here} 又成立时才算回来。 */
    public void rejoin() {
        Guests.again();
    }

    public boolean here() {
        return !player.hasDisconnected() && seen != null && seen.ready();
    }
}
