package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.control.GhostBlocks;
import com.gaodynasty.gdynworld.internal.client.control.XrayRenderTypes;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 客户端脚本在世界里画东西的入口（世界坐标，引擎负责减去镜头位置、合批）。颜色都是 ARGB。
 * 虚影方块有每帧上限，超过的不画。
 */
public final class WorldDraw {
    /** 每帧最多画多少个虚影方块。 */
    public static final int MAX_GHOSTS = 6000;

    private final PoseStack pose;
    private final MultiBufferSource.BufferSource buffers;
    private final Vec3 cam;
    private final float partialTick;
    private int ghostBudget = MAX_GHOSTS;

    public WorldDraw(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cam, float partialTick) {
        this.pose = pose;
        this.buffers = buffers;
        this.cam = cam;
        this.partialTick = partialTick;
    }

    public Vec3 camera() {
        return cam;
    }

    public float partialTick() {
        return partialTick;
    }

    /** 线框（会被方块挡住）。 */
    public void lineBox(AABB box, int argb) {
        LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), box.move(-cam.x, -cam.y, -cam.z),
                r(argb), g(argb), b(argb), a(argb));
    }

    /** 透视线框（隔着地形也看得到，挖到地下的框用）。 */
    public void xrayLineBox(AABB box, int argb) {
        LevelRenderer.renderLineBox(pose, buffers.getBuffer(XrayRenderTypes.LINES), box.move(-cam.x, -cam.y, -cam.z),
                r(argb), g(argb), b(argb), a(argb));
    }

    /** 半透明的实心框。 */
    public void fillBox(AABB box, int argb) {
        AABB m = box.move(-cam.x, -cam.y, -cam.z);
        LevelRenderer.addChainedFilledBoxVertices(pose, buffers.getBuffer(RenderType.debugFilledBox()),
                m.minX, m.minY, m.minZ, m.maxX, m.maxY, m.maxZ, r(argb), g(argb), b(argb), a(argb));
    }

    /** 虚影方块：{@code tint} 的 RGB 乘到方块模型上，alpha 是透明度。返回还能不能画（到了每帧上限就是 false）。 */
    public boolean ghostBlock(BlockPos pos, BlockState state, int tint) {
        if (ghostBudget <= 0) {
            return false;
        }
        ghostBudget--;
        var mc = Minecraft.getInstance();
        GhostBlocks.draw(pose, buffers, Sheets.translucentCullBlockSheet(), mc.getBlockRenderer(), cam, pos, state,
                r(tint), g(tint), b(tint), (tint >>> 24) & 0xFF);
        return true;
    }

    /** 引擎用：这一帧画完，提交各批。 */
    public void flush() {
        buffers.endBatch(Sheets.translucentCullBlockSheet());
        buffers.endBatch(RenderType.debugFilledBox());
        buffers.endBatch(RenderType.lines());
        buffers.endBatch(XrayRenderTypes.LINES);
    }

    private static float a(int c) {
        return ((c >>> 24) & 0xFF) / 255.0F;
    }

    private static float r(int c) {
        return ((c >> 16) & 0xFF) / 255.0F;
    }

    private static float g(int c) {
        return ((c >> 8) & 0xFF) / 255.0F;
    }

    private static float b(int c) {
        return (c & 0xFF) / 255.0F;
    }
}
