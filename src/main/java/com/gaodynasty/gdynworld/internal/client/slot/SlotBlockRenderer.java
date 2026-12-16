package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.asset.ClientAssets;
import com.gaodynasty.gdynworld.internal.client.asset.GeoModel;
import com.gaodynasty.gdynworld.internal.client.fx.ShaderFx;
import com.gaodynasty.gdynworld.internal.slot.content.ContentSpec;
import com.gaodynasty.gdynworld.internal.slot.content.SlotBlock;
import com.gaodynasty.gdynworld.internal.slot.content.SlotBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** 脚本方块的方块实体渲染：3D 几何体（跟着朝向转）、着色器特效（把方块模型再画一遍）。物品栏里的方块物品也用这里。 */
final class SlotBlockRenderer implements BlockEntityRenderer<SlotBlockEntity> {
    private static final RandomSource RANDOM = RandomSource.create();

    SlotBlockRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(SlotBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (!(be.getBlockState().getBlock() instanceof SlotBlock block) || block.spec(be.getBlockState()) == null) {
            return;
        }
        pose.pushPose();
        if (block.spec(be.getBlockState()).look() == ContentSpec.GEO) {
            pose.translate(0.5, 0, 0.5);
            Direction facing = be.getBlockState().getValue(SlotBlock.FACING);
            pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot() + 180));
        }
        draw(block, be.getBlockState(), pose, buffers, light, overlay, false);
        pose.popPose();
    }

    /** 画一个：几何体在原点（脚下中心），方块模型在 0～1。 */
    static void draw(SlotBlock block, BlockState state, PoseStack pose, MultiBufferSource buffers, int light, int overlay, boolean foil) {
        ContentSpec s = block.spec(state);
        boolean fx = !s.shader().isEmpty() && RenderMode.custom() && ShaderFx.modelShader(ResourceLocation.parse(s.shader())) != null;
        int fxOverlay = OverlayTexture.pack(SlotItemRenderer.progress(), 1000);
        int lit = s.emissive() ? 0xF000F0 : light;
        if (s.look() == ContentSpec.GEO) {
            GeoModel model = ClientAssets.model(s.model());
            ResourceLocation tex = s.textures().isEmpty() ? null : ClientAssets.texture(s.textures().get(0));
            if (model == null || tex == null) {
                return;   // 还在下载
            }
            model.renderItem(pose, ItemRenderer.getFoilBufferDirect(buffers, RenderType.entityCutoutNoCull(tex), false, foil), lit, overlay, 0xFFFFFFFF);
            if (fx) {
                model.renderItem(pose, buffers.getBuffer(SlotItemRenderer.type(s.shader(), tex)), lit, fxOverlay, s.shaderColor());
            }
            return;
        }
        BakedModel base = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        if (foil) {   // 物品栏里：方块模型自己画（世界里由区块画）
            VertexConsumer vc = ItemRenderer.getFoilBufferDirect(buffers, RenderType.cutout(), true, true);
            quads(base, pose, vc, 1, 1, 1, 1, lit, overlay);
        }
        if (fx) {
            int c = s.shaderColor();
            quads(base, pose, buffers.getBuffer(SlotItemRenderer.type(s.shader(), InventoryMenu.BLOCK_ATLAS)),
                    (c >> 16 & 255) / 255F, (c >> 8 & 255) / 255F, (c & 255) / 255F, (c >>> 24) / 255F, 0xF000F0, fxOverlay);
        }
    }

    private static void quads(BakedModel model, PoseStack pose, VertexConsumer vc, float r, float g, float b, float a, int light, int overlay) {
        for (Direction d : Direction.values()) {
            RANDOM.setSeed(42L);
            for (BakedQuad q : model.getQuads(null, d, RANDOM)) {
                vc.putBulkData(pose.last(), q, r, g, b, a, light, overlay, false);
            }
        }
        RANDOM.setSeed(42L);
        for (BakedQuad q : model.getQuads(null, null, RANDOM)) {
            vc.putBulkData(pose.last(), q, r, g, b, a, light, overlay, false);
        }
    }

    @Override
    public AABB getRenderBoundingBox(SlotBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(1);   // 几何体可以比一格大一点
    }
}
