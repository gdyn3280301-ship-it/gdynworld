package com.gaodynasty.gdynworld.internal.testing;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 假玩家那条不通往任何地方的连接：发给它的包收下就扔，只留聊天文字和看得见哪些刚体。 */
public final class TestLink {
    public final List<String> messages = new ArrayList<>();
    /** 这个人的客户端手上现在有哪些刚体（同步编号）。 */
    public final java.util.Set<Integer> bodies = new java.util.HashSet<>();
    private EmbeddedChannel channel;

    /** 按原版进服流程加进玩家列表。 */
    public ServerPlayer join(ServerLevel level, Vec3 at, String name) {
        var profile = new GameProfile(UUID.nameUUIDFromBytes(("lordera-test:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8)), name);
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.teleportTo(level, at.x, at.y, at.z, 0, 0);
        player.setGameMode(GameType.SURVIVAL);
        player.spawnInvulnerableTime = 0;
        drain();
        messages.clear();
        return player;
    }

    public void leave(ServerPlayer player) {
        player.stopRiding();
        player.server.getPlayerList().remove(player);
        channel.releaseOutbound();
    }

    public void drain() {
        channel.runPendingTasks();
        for (Object o; (o = channel.readOutbound()) != null; ) read(o);
    }

    private void read(Object o) {
        if (o instanceof BundlePacket<?> b) b.subPackets().forEach(this::read);
        else if (o instanceof ClientboundSystemChatPacket c) messages.add(c.content().getString());
        else if (o instanceof ClientboundSetActionBarTextPacket a) messages.add(a.text().getString());
        else if (o instanceof net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket c && c.payload() instanceof com.gaodynasty.gdynworld.internal.physics.backend.BodySync.Payload p) {
            for (int id : p.gone()) bodies.remove(id);
            for (var a : p.adds()) bodies.add(a.id());
        } else io.netty.util.ReferenceCountUtil.release(o);
    }

    public static String command(CommandSourceStack source, String line) {
        var out = new StringBuilder();
        source.getServer().getCommands().performPrefixedCommand(source.withSource(new CommandSource() {
            @Override public void sendSystemMessage(Component message) {
                out.append(message.getString()).append('\n');
            }

            @Override public boolean acceptsSuccess() {
                return true;
            }

            @Override public boolean acceptsFailure() {
                return true;
            }

            @Override public boolean shouldInformAdmins() {
                return false;
            }
        }), line);
        return out.toString().strip();
    }
}
