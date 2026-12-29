package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.physics.backend.Room;
import com.gaodynasty.gdynworld.internal.physics.space.Building;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.gaodynasty.gdynworld.internal.physics.space.Layers;
import com.gaodynasty.gdynworld.internal.physics.space.FineTransform;
import net.minecraft.client.gui.screens.Screen;
import com.gaodynasty.gdynworld.internal.physics.space.Layers.Spot;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.function.Function;

/**
 * 按住微调键放方块：紧贴点中的面，沿着面按 1/16 格跟着准星走，差一两格像素就和旁边的吸齐；同时按住潜行不吸。
 * 滚轮调离开面多远。线框画出会放在哪，放不下是红的。不按这个键就是原版，点在错开的方块上自然接着那一层放。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class FinePlace {
    public static final KeyMapping KEY = new KeyMapping("key." + GdynWorld.MOD_ID + ".fine_place", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, "key.categories." + GdynWorld.MOD_ID);
    /** 差这么多就吸齐，单位 1/16 格。 */
    private static final int SNAP = 2;
    private static int gap, selected;
    // Gap, translation, dimensions, intrinsic rotation. Sizes stay positive.
    private static final int[] values = {0,0,0,0,16,16,16,0,0,0};
    private static FineTransform pending;

    private static FineTransform adjustment(LocalPlayer player) {
        return new FineTransform(values[1],values[2],values[3],values[4],values[5],values[6],
                values[7],values[8],values[9],gap,!player.isShiftKeyDown());
    }

    public static boolean transforming(BlockHitResult hit) {
        var mc = Minecraft.getInstance();
        if (!on(mc)) return false;
        if (values[4]!=16 || values[5]!=16 || values[6]!=16 || values[7]!=0 || values[8]!=0 || values[9]!=0)
            return true;
        if (selected == 0 && values[1]==0 && values[2]==0 && values[3]==0) return false;
        var ship = FarZone.ship(mc.level,hit.getBlockPos());
        if (ship == null) return false;
        var entry = ClientBodies.BODIES.get(ship.owner());
        return ship instanceof com.gaodynasty.gdynworld.internal.physics.space.PartCell || entry != null && !entry.still;
    }

    private static void reset() {
        java.util.Arrays.fill(values,0);
        values[4] = values[5] = values[6] = 16;
        selected = gap = 0;
    }

    @SubscribeEvent static void leave(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut e) {
        reset();
    }

    @SubscribeEvent static void resetInput(InputEvent.InteractionKeyMappingTriggered e) {
        if (e.isPickBlock() && on(Minecraft.getInstance())) {
            reset();
            e.setCanceled(true);
            e.setSwingHand(false);
        }
    }

    private FinePlace() {}

    @SubscribeEvent
    static void keys(RegisterKeyMappingsEvent event) {
        event.register(KEY);
    }

    private static @Nullable BlockState held(LocalPlayer p) {
        return p.getMainHandItem().getItem() instanceof BlockItem b ? b.getBlock().defaultBlockState() : null;
    }

    private static boolean on(Minecraft mc) {
        return KEY.isDown() && mc.player != null && mc.screen == null && !mc.player.isSpectator() && held(mc.player) != null;
    }

    /** 现在按着键、瞄着的地方，会放在哪；没按着、瞄着会动的物体是 null。 */
    static @Nullable Spot spot(@Nullable HitResult aim) {
        var mc = Minecraft.getInstance();
        return on(mc) && aim instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? spot(hit, gap, !mc.player.isShiftKeyDown()) : null;
    }

    private static @Nullable Spot spot(BlockHitResult hit, int gap, boolean snap) {
        var level = Minecraft.getInstance().level;
        BlockPos at = hit.getBlockPos();
        Vec3 corner = Vec3.atLowerCornerOf(at);
        if (FarZone.far(at)) {
            var ship = FarZone.ship(level, at);
            var e = ship == null ? null : ClientBodies.BODIES.get(ship.owner());
            if (e == null || !e.still || (corner = ship.real(corner)) == null) return null;
        }
        Spot aimed = Layers.spot(corner);
        long[] own = {aimed.x(), aimed.y(), aimed.z()}, out = new long[3];
        Direction face = hit.getDirection();
        for (var axis : Direction.Axis.values()) {
            int d = axis.ordinal();
            double v = hit.getLocation().get(axis);
            if (axis == face.getAxis()) out[d] = Math.round(v * 16) + (face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? gap : -16 - gap);
            else out[d] = Math.round((v - 0.5) * 16);
        }
        if (snap) for (var axis : Direction.Axis.values()) {
            int d = axis.ordinal();
            if (axis == face.getAxis()) continue;
            // 先和点中的那块对齐，再看近处别的层
            long best = near(out[d], own[d]);
            if (Math.abs(best - out[d]) > SNAP) best = Long.MAX_VALUE;
            if (best == Long.MAX_VALUE) for (Building.Site s : FarZone.bodies(level)) {
                if (!s.still() || s.pose().position().distanceTo(hit.getLocation()) > s.radius() + 2) continue;
                long c = near(out[d], Math.round(s.pose().position().get(axis) * 16));
                if (Math.abs(c - out[d]) <= SNAP && (best == Long.MAX_VALUE || Math.abs(c - out[d]) < Math.abs(best - out[d]))) best = c;
            }
            if (best != Long.MAX_VALUE) out[d] = best;
        }
        return new Spot(out[0]+values[1], out[1]+values[2], out[2]+values[3]);
    }

    /** 和 {@code to} 错开得一样、离 {@code v} 最近的。 */
    private static long near(long v, long to) {
        return to + Math.round((v - to) / 16.0) * 16;
    }

    static boolean fits(LocalPlayer p, Spot at, BlockState s) {
        for (AABB b : s.getCollisionShape(p.level(), at.block(), CollisionContext.of(p)).toAabbs()) if (!Room.fits(p.level(), b.move(at.corner()))) return false;
        return true;
    }

    // ---- 右键 ----

    private static @Nullable Spot now;

    /** 右键前：按着微调键就先告诉服务端放在哪，再照常发原版的右键包。 */
    public static InteractionResult use(LocalPlayer p, InteractionHand hand, BlockHitResult hit, java.util.function.Supplier<InteractionResult> vanilla) {
        if (hand == InteractionHand.MAIN_HAND && transforming(hit)) {
            FineTransform edit = adjustment(p);
            var pose = edit.pose(p.level(),hit);
            if (!p.isCreative() || !p.hasPermissions(2) || pose == null || !edit.fits(p.level(),held(p),pose))
                return InteractionResult.FAIL;
            PacketDistributor.sendToServer(new Layers.Fine(edit));
            pending = edit;
            try { return vanilla.get(); }
            finally { pending = null; }
        }
        Spot at = hand == InteractionHand.MAIN_HAND ? spot(hit) : null;
        if (at == null) return vanilla.get();
        if (!fits(p, at, held(p))) return InteractionResult.FAIL;
        PacketDistributor.sendToServer(new Layers.Fine(at));
        now = at;
        try {
            return vanilla.get();
        } finally {
            now = null;
        }
    }

    /** 正在往错开的地方放。 */
    public static boolean placing() {
        return now != null || pending != null;
    }

    /** 客户端先放一遍。要新开一层的等服务端，只出声音和挥手。 */
    public static InteractionResult perform(LocalPlayer p, BlockHitResult hit, Function<BlockHitResult, InteractionResult> vanilla) {
        if (pending != null) return InteractionResult.SUCCESS; // Server owns the transformed part and its sound.
        Spot at = now;
        Vec3 click = hit.getLocation(), real = FarZone.real(p.level(), click.x, click.y, click.z);
        Vec3 on = real == null ? click : real;
        if (at.plain()) return vanilla.apply(Layers.hit(at, at.block(), on, hit.getDirection()));
        Layers.Found f = Layers.find(p.level(), at);
        if (f != null) {
            BlockPos to = f.layer().base().offset(f.cell());
            f.layer().support(f.cell());
            return ClientAboard.on(to, s -> vanilla.apply(Layers.hit(at, to, on, hit.getDirection())));
        }
        var sound = held(p).getSoundType(p.level(), at.block(), p);
        Vec3 m = at.middle();
        p.level().playLocalSound(m.x, m.y, m.z, sound.getPlaceSound(), net.minecraft.sounds.SoundSource.BLOCKS, (sound.getVolume() + 1) / 2, sound.getPitch() * 0.8F, false);
        return InteractionResult.SUCCESS;
    }

    // ---- 滚轮和线框 ----

    @SubscribeEvent
    static void scroll(InputEvent.MouseScrollingEvent event) {
        if (!on(Minecraft.getInstance()) || event.getScrollDeltaY() == 0) return;
        int step = event.getScrollDeltaY() > 0 ? 1 : -1;
        if (Screen.hasControlDown()) selected = Math.floorMod(selected + step, values.length);
        else if (selected == 0) gap = Math.clamp(gap+step,0,15);
        else if (selected <= 3) values[selected] = Math.clamp(values[selected]+step,-32,32);
        else if (selected <= 6) values[selected] = Math.clamp(values[selected]+step,1,64);
        else values[selected] = Math.floorMod(values[selected]+step+12,24)-12;
        event.setCanceled(true);
    }

    @SubscribeEvent
    static void draw(RenderLevelStageEvent event) {
        if (com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.active()) return;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (!KEY.isDown()) {
            gap = 0;
            return;
        }
        if (!on(mc)) return;
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && transforming(hit)) {
            FineTransform edit = adjustment(mc.player);
            var pose = edit.pose(mc.level,hit);
            if (pose == null) return;
            boolean allowed = mc.player.isCreative() && mc.player.hasPermissions(2);
            var ship = FarZone.ship(mc.level,hit.getBlockPos());
            var entry = ship == null ? null : ClientBodies.BODIES.get(ship.owner());
            boolean capacity = entry == null || entry.still || entry.shape().boxes().size()
                    < com.gaodynasty.gdynworld.api.physics.Colliders.Shape.MAX_PARTS;
            boolean ok = allowed && capacity && edit.fits(mc.level,held(mc.player),pose);
            var stack = event.getPoseStack();
            var buffers = mc.renderBuffers().bufferSource();
            Vec3 c = pose.position().subtract(event.getCamera().getPosition());
            var size = edit.size();
            stack.pushPose();
            try {
                stack.translate(c.x,c.y,c.z);
                stack.mulPose(new org.joml.Quaternionf(pose.rotation()));
                LevelRenderer.renderLineBox(stack,buffers.getBuffer(RenderType.lines()),
                        AABB.ofSize(Vec3.ZERO,size.x,size.y,size.z).inflate(.002),
                        ok ? .55F : 1,ok ? .9F : .25F,ok ? 1 : .2F,.9F);
            } finally { stack.popPose(); }
            buffers.endBatch(RenderType.lines());
            show(mc, allowed);
            return;
        }
        Spot at = spot(mc.hitResult);
        if (at == null) return;
        BlockState s = held(mc.player);
        boolean ok = fits(mc.player, at, s);
        var shape = s.getShape(mc.level, at.block(), CollisionContext.of(mc.player));
        Vec3 c = at.corner().subtract(event.getCamera().getPosition());
        var buffers = mc.renderBuffers().bufferSource();
        for (AABB b : shape.isEmpty() ? java.util.List.of(new AABB(0, 0, 0, 1, 1, 1)) : shape.toAabbs())
            LevelRenderer.renderLineBox(event.getPoseStack(), buffers.getBuffer(RenderType.lines()), b.move(c).inflate(0.002), ok ? 0.55F : 1, ok ? 0.9F : 0.25F, ok ? 1 : 0.2F, 0.9F);
        buffers.endBatch(RenderType.lines());
        if (selected != 0 || values[1]!=0 || values[2]!=0 || values[3]!=0) show(mc,true);
        else mc.gui.setOverlayMessage(Component.translatable("message.gdynworld.fine_place", at.x() & 15, at.y() & 15, at.z() & 15, gap), false);
    }

    private static void show(Minecraft mc, boolean allowed) {
        if (!allowed) {
            mc.gui.setOverlayMessage(Component.translatable("message.gdynworld.fine_admin"),false);
            return;
        }
        var mode = Component.translatable("message.gdynworld.fine_axis." + selected)
                .withStyle(net.minecraft.ChatFormatting.AQUA);
        mc.gui.setOverlayMessage(Component.translatable("message.gdynworld.fine_values",mode,gap,
                values[1],values[2],values[3],values[4],values[5],values[6],
                values[7]*15,values[8]*15,values[9]*15),false);
    }
}
