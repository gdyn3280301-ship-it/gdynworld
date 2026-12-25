package com.gaodynasty.gdynworld.api.test;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyRay;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.testing.TestLink;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 没有客户端的假玩家：真的在玩家列表里，会走、会跳、会掉下去、能骑乘、能用物品，走的都是原版服务端那一套。
 * 站在刚体上、被刚体推，按生物那一套在服务端算；真玩家是在客户端算的，走路手感测不到。
 */
public final class TestPlayer {
    public enum Key { FORWARD, BACK, LEFT, RIGHT, JUMP, SNEAK, SPRINT }

    private final ServerPlayer player;
    private final TestLink link;
    /** 键 → 还按多少刻，-1 是一直按着。 */
    private final Map<Key, Integer> keys = new EnumMap<>(Key.class);

    TestPlayer(ServerPlayer player, TestLink link) {
        this.player = player;
        this.link = link;
    }

    /** 原版玩家对象，这里没包装的直接用它。 */
    public ServerPlayer raw() {
        return player;
    }

    public Vec3 position() {
        return player.position();
    }

    // ---- 按键 ----

    /** 按住不放，直到 {@link #release}。 */
    public void press(Key... which) {
        for (Key k : which) keys.put(k, -1);
    }

    /** 按住这么多刻，自己松开。不会停下来等，要等再写 {@code sleep}。 */
    public void hold(Key key, int ticks) {
        keys.put(key, Math.max(1, ticks));
    }

    public void release(Key... which) {
        for (Key k : which) keys.remove(k);
        apply();
    }

    public void releaseAll() {
        keys.clear();
        apply();
    }

    private float axis(Key plus, Key minus) {
        return (keys.containsKey(plus) ? 1 : 0) - (keys.containsKey(minus) ? 1 : 0);
    }

    private void apply() {
        player.zza = axis(Key.FORWARD, Key.BACK);
        player.xxa = axis(Key.LEFT, Key.RIGHT);
        player.setJumping(keys.containsKey(Key.JUMP));
        player.setShiftKeyDown(keys.containsKey(Key.SNEAK));
        player.setSprinting(keys.containsKey(Key.SPRINT) && player.zza > 0);
    }

    /** 测试框架每刻调。 */
    void tick() {
        apply();
        if (player.isAlive() && !player.isRemoved()) player.doTick();
        keys.replaceAll((k, n) -> n > 0 ? n - 1 : n);
        keys.values().removeIf(n -> n == 0);
        apply();
        link.drain();
    }

    // ---- 动作 ----

    public void look(Vec3 at) {
        player.lookAt(EntityAnchorArgument.Anchor.EYES, at);
    }

    public void teleport(Vec3 to) {
        player.setDeltaMovement(Vec3.ZERO);
        player.moveTo(to.x, to.y, to.z, player.getYRot(), player.getXRot());
    }

    public void mode(GameType type) {
        player.setGameMode(type);
        if (type != GameType.SPECTATOR) player.getAbilities().flying = false;
    }

    /**
     * 对着刚体中间右键，和真的点一样：点到哪个零件算哪个，拿着方块、又没登记 {@code onTouch}（或者在潜行）就是往上放。
     * 太远、点了不会有反应都报错，不会静静地没反应。
     */
    public void click(RigidBody body) {
        touch(body, middle(body, null), false);
    }

    /** 左键刚体。 */
    public void punch(RigidBody body) {
        touch(body, middle(body, null), true);
    }

    /** 点一个零件的中间。 */
    public void click(RigidBody body, String part) {
        touch(body, middle(body, part), false);
    }

    public void punch(RigidBody body, String part) {
        touch(body, middle(body, part), true);
    }

    /** 对着世界里这一点右键刚体的零件。 */
    public void click(RigidBody body, Vec3 at) {
        touch(body, at, false);
    }

    private static Vec3 middle(RigidBody body, String part) {
        BodyBase b = (BodyBase) body;
        if (part == null) return body.position();
        for (int i = 0; i < b.shape().boxes().size(); i++) if (b.partName(i).equals(part)) return b.pose().world(b.shape().boxes().get(i).local().position());
        throw new IllegalStateException("No part " + part + " on this body, only " + b.parts());
    }

    private void touch(RigidBody body, Vec3 at, boolean attack) {
        BodyBase b = (BodyBase) body;
        if (!b.active()) throw new IllegalStateException("Clicked a body that is gone");
        look(at);
        Vec3 eye = player.getEyePosition();
        var hit = BodyRay.hit(b.shape().boxes(), b.pose(), eye, player.getLookAngle(), 64);
        if (hit == null && !b.shape().boxes().isEmpty()) {   // 中间是空的（齿圈），改看第一个盒子
            look(b.pose().world(b.shape().boxes().getFirst().local().position()));
            hit = BodyRay.hit(b.shape().boxes(), b.pose(), eye, player.getLookAngle(), 64);
        }
        if (hit == null) throw new IllegalStateException("Looking at " + at + " does not hit the body");
        if (hit.distance() > player.blockInteractionRange()) throw new IllegalStateException("Too far to click: " + Expect.number(hit.distance()) + " blocks");
        var cell = b.cell(hit.box());
        if (!attack) {
            if (!b.rules().feels() && player.getMainHandItem().isEmpty()) throw new IllegalStateException("Nothing registered onTouch on this body");
            player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(cell.inside(hit.point()), cell.face(hit.normal()), cell.base(), false));
            return;
        }
        if (!b.touchable()) throw new IllegalStateException("Nothing registered onTouch on this body");
        int top = player.level().getMaxBuildHeight();
        player.gameMode.handleBlockBreakAction(cell.base(), ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, Direction.UP, top, 0);
        player.gameMode.handleBlockBreakAction(cell.base(), ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, Direction.UP, top, 0);
    }

    /** 右键物体身上的一格方块：开箱子、拉拉杆、拿着方块往上放。 */
    public InteractionResult use(BlockPiece piece, BlockPos cell, Direction face) {
        Vec3 point = Vec3.atCenterOf(cell).add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.5));
        look(piece.pose().world(point));
        BlockPos at = piece.at(cell);
        return player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(point.add(Vec3.atLowerCornerOf(at.subtract(cell))), face, at, false));
    }

    /** 左键按住物体身上的一格，生存模式要等挖完。 */
    public void dig(BlockPiece piece, BlockPos cell) {
        look(piece.world(cell));
        dig(piece.at(cell));
    }

    private void dig(BlockPos at) {
        int top = player.level().getMaxBuildHeight();
        player.gameMode.handleBlockBreakAction(at, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, Direction.UP, top, 0);
        // 紧接着松手：原版会把剩下的进度接着走完再拆
        if (!player.isCreative()) player.gameMode.handleBlockBreakAction(at, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, Direction.UP, top, 0);
    }

    /** 左键按住挖得动的模型零件（空串是主体），生存模式要等挖完。 */
    public void dig(RigidBody body, String part) {
        BodyBase b = (BodyBase) body;
        look(middle(body, part));
        int box = 0;
        while (!b.partName(box).equals(part)) box++;
        dig(b.cell(box).base());
    }

    /** 主手拿着这个。 */
    public void give(ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
    }

    /** 对着空气右键主手物品。 */
    public InteractionResult use() {
        return player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
    }

    /** 右键方块的一面（手里有东西就是拿着它点）。 */
    public InteractionResult use(BlockPos pos, Direction face) {
        Vec3 at = Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.5));
        look(at);
        return player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(at, face, pos, false));
    }

    public InteractionResult use(Entity target) {
        look(target.getEyePosition());
        return player.interactOn(target, InteractionHand.MAIN_HAND);
    }

    public void attack(Entity target) {
        look(target.getEyePosition());
        player.attack(target);
        player.swing(InteractionHand.MAIN_HAND);
    }

    public void stopRiding() {
        player.stopRiding();
    }

    /** 以这个玩家的身份、最高权限执行命令，返回它的输出。 */
    public String command(String line) {
        int had = messages().size();
        String out = TestLink.command(player.createCommandSourceStack().withPermission(4), line);
        var said = messages();   // sendSystemMessage 原版直接发给玩家本人，不经过命令来源
        return (out + "\n" + String.join("\n", said.subList(had, said.size()))).strip();
    }

    /** 服务端有没有把这个物体发给他：太远的不发。 */
    public boolean sees(RigidBody body) {
        link.drain();
        return link.bodies.contains(body.syncId());
    }

    /** 到现在为止收到的聊天和快捷栏上方的文字（语言键已换成服务端能翻的文字）。 */
    public List<String> messages() {
        link.drain();
        return List.copyOf(link.messages);
    }
}
