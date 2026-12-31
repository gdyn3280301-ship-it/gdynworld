package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.BlockPorts;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.gaodynasty.lordera.creation.block.ElectricMachines;
import com.gaodynasty.lordera.creation.block.IndustrialMachines;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Create（机械动力）风格放置虚影辅助系统（Placement Helper Ghost）：
 * 手持传动杆、齿轮、齿轮箱、马达或电器瞄准方块时，在目标放置格渲染半透明高亮轮廓线与轴向校准指示线，
 * 并在对准已有传动件时用青色高亮提示「轴向对齐 / 啮合状态」，避免放歪。
 */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
public final class PlacementGhostRenderer {
    private PlacementGhostRenderer() {}

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || mc.screen != null) return;
        if (!(mc.hitResult instanceof BlockHitResult bhr) || bhr.getType() != HitResult.Type.BLOCK) return;

        BlockPos hitPos = bhr.getBlockPos();
        BlockState hitState = level.getBlockState(hitPos);

        // 0. 瞄准任意双极电气设备时，3D 高亮突出红(+) / 蓝(-)两个接线柱接头（当前指中的那一极加粗高亮）
        if (isDualPoleElectric(hitState.getBlock())) {
            renderElectricTerminalHighlight(event, mc, hitPos, hitState, bhr.getLocation());
        }

        ItemStack held = mc.player.getMainHandItem();
        if (!(held.getItem() instanceof BlockItem bi)) return;
        Block heldBlock = bi.getBlock();
        if (!isPreviewTarget(heldBlock)) return;

        Direction face = bhr.getDirection();
        BlockPos placePos = hitState.canBeReplaced() ? hitPos : hitPos.relative(face);
        if (!level.getBlockState(placePos).canBeReplaced()) return;

        // 推算放置后的朝向 / 轴向（同步 CogwheelKineticBlock 的侧面并排啮合逻辑）
        Direction placeFacing = face;
        boolean alignedWithNeighbor = false;
        boolean heldCog = heldBlock instanceof IndustrialMachines.CogwheelKineticBlock;
        boolean hitCog = hitState.getBlock() instanceof IndustrialMachines.CogwheelKineticBlock;
        if (heldCog && hitCog && !mc.player.isShiftKeyDown() && hitState.hasProperty(BlockStateProperties.FACING)) {
            Direction nbDir = hitState.getValue(BlockStateProperties.FACING);
            if (nbDir.getAxis() != face.getAxis()) {
                placeFacing = nbDir;
                alignedWithNeighbor = true;
            }
        } else if (isKinetic(heldBlock) && isKinetic(hitState.getBlock()) && hitState.hasProperty(BlockStateProperties.FACING)) {
            Direction neighborDir = hitState.getValue(BlockStateProperties.FACING);
            if (neighborDir.getAxis() == face.getAxis()) {
                placeFacing = neighborDir;
                alignedWithNeighbor = true;
            }
        } else if (isHorizontalMachine(heldBlock)) {
            placeFacing = mc.player.getDirection().getOpposite();
        }

        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());

        // 温和呼吸脉冲透明度（Create 同款克制蓝青/暖金线框）
        float pulse = 0.55F + 0.25F * (float) Math.sin((System.currentTimeMillis() % 2000L) * (Math.PI * 2.0 / 2000.0));
        float r = alignedWithNeighbor ? 0.30F : 0.85F;
        float g = alignedWithNeighbor ? 0.90F : 0.78F;
        float b = alignedWithNeighbor ? 0.95F : 0.45F;

        pose.pushPose();
        pose.translate(placePos.getX() - cam.x, placePos.getY() - cam.y, placePos.getZ() - cam.z);

        // 1. 主体虚影外框
        AABB box = ghostBox(heldBlock, placeFacing);
        LevelRenderer.renderLineBox(pose, lines, box, r, g, b, pulse);

        // 2. 传动件 / 电机渲染贯穿轴向校准线（青色对齐，暖金自由放置）
        if (isKinetic(heldBlock) || heldBlock == ElectricMachines.DYNAMO.get() || heldBlock == ElectricMachines.ELECTRIC_MOTOR.get()) {
            AABB axisBar = axisIndicatorBox(placeFacing.getAxis());
            LevelRenderer.renderLineBox(pose, lines, axisBar, 0.35F, 0.95F, 1.0F, Math.min(1.0F, pulse + 0.15F));
        }

        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }

    private static boolean isDualPoleElectric(Block b) {
        var ports=BlockPorts.of(b.defaultBlockState());
        return ports.containsKey("+") && ports.containsKey("-");
    }

    /** 在电气设备顶面精准高亮接线接头（支持双极 红+/蓝- 及变压器 4 极 橙s+/青s-）；当前准星指中的那一极双层外扩高亮突出。 */
    private static void renderElectricTerminalHighlight(
            RenderLevelStageEvent event, Minecraft mc, BlockPos pos, BlockState st, Vec3 hitLoc) {
        var ports = BlockPorts.of(st);
        boolean hasSec = ports.containsKey("s+") && ports.containsKey("s-");
        Vec3 local = hitLoc.subtract(pos.getX(), pos.getY(), pos.getZ());
        String aimed = "+";
        double best = Double.POSITIVE_INFINITY;
        for (var e : ports.entrySet()) {
            double d = e.getValue().anchor().distanceToSqr(local);
            if (d < best) { best = d; aimed = e.getKey(); }
        }

        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());

        float pulse = 0.72F + 0.25F * (float) Math.sin((System.currentTimeMillis() % 1200L) * (Math.PI * 2.0 / 1200.0));

        pose.pushPose();
        pose.translate(pos.getX() - cam.x, pos.getY() - cam.y, pos.getZ() - cam.z);

        drawPortBox(pose, lines, ports.get("+").bounds(), 1.0F, 0.22F, 0.22F, "+".equals(aimed), pulse);
        drawPortBox(pose, lines, ports.get("-").bounds(), 0.25F, 0.62F, 1.0F, "-".equals(aimed), pulse);
        if (hasSec) {
            drawPortBox(pose, lines, ports.get("s+").bounds(), 1.0F, 0.65F, 0.15F, "s+".equals(aimed), pulse);
            drawPortBox(pose, lines, ports.get("s-").bounds(), 0.18F, 0.92F, 0.92F, "s-".equals(aimed), pulse);
        }
        if (ports.containsKey("g")) {
            drawPortBox(pose, lines, ports.get("g").bounds(), 0.22F, 0.95F, 0.35F, "g".equals(aimed), pulse);
        }

        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }

    private static void drawPortBox(PoseStack pose, VertexConsumer lines, AABB box,
                                    float r, float g, float b, boolean active, float pulse) {
        LevelRenderer.renderLineBox(pose, lines, box, r, g, b, active ? pulse : 0.42F);
        if (active) {
            LevelRenderer.renderLineBox(pose, lines, box.inflate(0.022),
                    Math.min(1.0F, r + 0.2F), Math.min(1.0F, g + 0.2F), Math.min(1.0F, b + 0.2F), pulse);
        }
    }

    private static boolean isPreviewTarget(Block b) {
        return isKinetic(b) || isHorizontalMachine(b) || b == ElectricMachines.INSULATED_CABLE.get();
    }

    private static boolean isKinetic(Block b) {
        return b == IndustrialMachines.KINETIC_SHAFT.get()
                || b == IndustrialMachines.COGWHEEL.get()
                || b == IndustrialMachines.LARGE_COGWHEEL.get()
                || b == IndustrialMachines.GEARBOX.get()
                || b == IndustrialMachines.GEARSHIFT.get()
                || b == IndustrialMachines.ENCASED_CHAIN_DRIVE.get()
                || b == IndustrialMachines.CREATIVE_MOTOR.get()
                || b == IndustrialMachines.KINETIC_CLUTCH.get()
                || b == IndustrialMachines.HAND_CRANK.get()
                || b == IndustrialMachines.MILLSTONE.get()
                || b == IndustrialMachines.WATER_WHEEL.get();
    }

    private static boolean isHorizontalMachine(Block b) {
        return b == ElectricMachines.DYNAMO.get()
                || b == ElectricMachines.ELECTRIC_MOTOR.get()
                || b == ElectricMachines.BATTERY_BOX.get()
                || b == ElectricMachines.TRANSFORMER.get()
                || b == ElectricMachines.CREATIVE_POWER_SOURCE.get()
                || b == ElectricMachines.ELECTRIC_FURNACE.get()
                || b == ElectricMachines.ELECTRIC_METER.get()
                || b == ElectricMachines.KNIFE_SWITCH.get()
                || b == ElectricMachines.FUSE_BOX.get()
                || b == ElectricMachines.INDUSTRIAL_LAMP.get()
                || b == ElectricMachines.RESISTOR_BOX.get()
                || b == ElectricMachines.HEATING_COIL.get()
                || b == ElectricMachines.ELECTRIC_BUZZER.get();
    }

    private static AABB ghostBox(Block b, Direction facing) {
        if (b == IndustrialMachines.KINETIC_SHAFT.get()) {
            return switch (facing.getAxis()) {
                case X -> new AABB(0.0, 0.375, 0.375, 1.0, 0.625, 0.625);
                case Y -> new AABB(0.375, 0.0, 0.375, 0.625, 1.0, 0.625);
                case Z -> new AABB(0.375, 0.375, 0.0, 0.625, 0.625, 1.0);
            };
        }
        if (b == IndustrialMachines.COGWHEEL.get() || b == IndustrialMachines.LARGE_COGWHEEL.get()) {
            double pad = b == IndustrialMachines.LARGE_COGWHEEL.get() ? 0.0 : 0.06;
            return switch (facing.getAxis()) {
                case X -> new AABB(0.32, pad, pad, 0.68, 1.0 - pad, 1.0 - pad);
                case Y -> new AABB(pad, 0.32, pad, 1.0 - pad, 0.68, 1.0 - pad);
                case Z -> new AABB(pad, pad, 0.32, 1.0 - pad, 1.0 - pad, 0.68);
            };
        }
        if (b == ElectricMachines.INSULATED_CABLE.get()) {
            return new AABB(0.28, 0.28, 0.28, 0.72, 0.72, 0.72);
        }
        return new AABB(0.0625, 0.0, 0.0625, 0.9375, 0.9375, 0.9375);
    }

    private static AABB axisIndicatorBox(Direction.Axis axis) {
        return switch (axis) {
            case X -> new AABB(-0.15, 0.47, 0.47, 1.15, 0.53, 0.53);
            case Y -> new AABB(0.47, -0.15, 0.47, 0.53, 1.15, 0.53);
            case Z -> new AABB(0.47, 0.47, -0.15, 0.53, 0.53, 1.15);
        };
    }
}
