package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.asset.ClientAssets;
import com.gaodynasty.gdynworld.internal.client.asset.GeoModel;
import com.gaodynasty.gdynworld.internal.client.fx.ShaderFx;
import com.gaodynasty.gdynworld.internal.slot.content.ContentSpec;
import com.gaodynasty.gdynworld.internal.slot.content.SlotItem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * 脚本物品的自定义渲染：3D 几何体（贴图是独立贴图，改了直接换）、平面 / 模型外观再叠一层着色器特效。
 * 着色器写法同 {@code ModelFx}：进度（每 2 秒一圈）在 UV1 的 u，颜色是顶点颜色。开着光影包时不画特效。
 */
final class SlotItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static final Map<String, RenderType> TYPES = new HashMap<>();
    private final RandomSource random = RandomSource.create();

    SlotItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    static ModelResourceLocation baseModel(int index) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "item/slot_base/" + index));
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (stack.getItem() instanceof com.gaodynasty.gdynworld.internal.slot.content.SlotBlockItem bi
                && bi.getBlock() instanceof com.gaodynasty.gdynworld.internal.slot.content.SlotBlock block && block.spec != null) {
            pose.pushPose();
            if (block.spec.look() == ContentSpec.GEO) {
                pose.translate(0.5, 0, 0.5);
            }
            SlotBlockRenderer.draw(block, block.defaultBlockState(), pose, buffers, light, overlay, stack.hasFoil());
            pose.popPose();
            return;
        }
        if (!(stack.getItem() instanceof SlotItem item) || item.spec == null) {
            return;
        }
        ContentSpec s = item.spec;
        boolean fx = !s.shader().isEmpty() && RenderMode.custom() && ShaderFx.modelShader(ResourceLocation.parse(s.shader())) != null;
        int fxOverlay = OverlayTexture.pack(progress(), 1000);
        if (s.look() == ContentSpec.GEO) {
            GeoModel model = ClientAssets.model(s.model());
            ResourceLocation tex = s.textures().isEmpty() ? null : ClientAssets.texture(s.textures().get(0));
            if (model == null || tex == null) {
                return;   // 还在下载
            }
            int geoLight = s.emissive() ? 0xF000F0 : light;
            model.renderItem(pose, ItemRenderer.getFoilBufferDirect(buffers, RenderType.entityCutoutNoCull(tex), false, stack.hasFoil()),
                    geoLight, overlay, 0xFFFFFFFF);
            if (fx) {
                model.renderItem(pose, buffers.getBuffer(type(s.shader(), tex)), geoLight, fxOverlay, s.shaderColor());
            }
            return;
        }
        BakedModel base = Minecraft.getInstance().getModelManager().getModel(baseModel(item.index));
        Minecraft.getInstance().getItemRenderer().renderModelLists(base, stack, light, overlay, pose,
                ItemRenderer.getFoilBufferDirect(buffers, Sheets.translucentItemSheet(), true, stack.hasFoil()));
        if (fx) {
            VertexConsumer vc = buffers.getBuffer(type(s.shader(), InventoryMenu.BLOCK_ATLAS));
            int c = s.shaderColor();
            float a = (c >>> 24) / 255F, r = (c >> 16 & 255) / 255F, g = (c >> 8 & 255) / 255F, b = (c & 255) / 255F;
            for (Direction d : Direction.values()) {
                random.setSeed(42L);
                for (BakedQuad q : base.getQuads(null, d, random)) {
                    vc.putBulkData(pose.last(), q, r, g, b, a, 0xF000F0, fxOverlay, false);
                }
            }
            random.setSeed(42L);
            for (BakedQuad q : base.getQuads(null, null, random)) {
                vc.putBulkData(pose.last(), q, r, g, b, a, 0xF000F0, fxOverlay, false);
            }
        }
    }

    static int progress() {
        long ms = System.currentTimeMillis() % 2000;
        return (int) (ms / 2);   // 0～999
    }

    static RenderType type(String shader, ResourceLocation texture) {
        return TYPES.computeIfAbsent(shader + "|" + texture, k -> {
            ResourceLocation id = ResourceLocation.parse(shader);
            RenderType.CompositeState state = RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(() -> ShaderFx.modelShader(id)))
                    .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .setOverlayState(RenderStateShard.OVERLAY)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false);
            return RenderType.create("lordera_item_fx", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, true, true, state);
        });
    }
}
