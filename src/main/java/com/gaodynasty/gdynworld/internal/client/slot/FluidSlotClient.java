package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ScriptFluid;
import com.gaodynasty.gdynworld.internal.slot.fluid.FluidSlots;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Vector3f;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
final class FluidSlotClient {
    private static final ResourceLocation STILL = ResourceLocation.parse(ScriptFluid.WATER_STILL);
    private static final ResourceLocation FLOWING = ResourceLocation.parse(ScriptFluid.WATER_FLOW);
    private record Visual(int tint, ResourceLocation still, ResourceLocation flowing) {}
    private static List<Visual> rendered = List.of();

    private FluidSlotClient() {}

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            for (int slot = 0; slot < FluidSlots.POOL.size(); slot++) {
                ItemBlockRenderTypes.setRenderLayer(FluidSlots.POOL.get(slot), RenderType.translucent());
                ItemBlockRenderTypes.setRenderLayer(FluidSlots.flowing(slot), RenderType.translucent());
            }
        });
    }

    @SubscribeEvent
    static void extensions(RegisterClientExtensionsEvent event) {
        for (int slot = 0; slot < FluidSlots.POOL.size(); slot++) {
            event.registerFluidType(new Appearance(slot), FluidSlots.type(slot));
        }
    }

    @SubscribeEvent
    static void itemColors(RegisterColorHandlersEvent.Item event) {
        for (int i = 0; i < FluidSlots.POOL.size(); i++) {
            int slot = i;
            event.register((stack, tint) -> tint == 1 ? FluidSlots.settings(slot).color() : -1, FluidSlots.bucket(i));
        }
    }

    static ResourceLocation serverSprite(int slot, boolean flowing) {
        return ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID,
                "block/slot/" + FluidSlots.name(slot) + (flowing ? "/flowing" : "/still"));
    }

    static void changed() {
        var next = new ArrayList<Visual>();
        for (int slot = 0; slot < FluidSlots.POOL.size(); slot++) {
            var data = FluidSlots.settings(slot);
            next.add(new Visual(data.color(), data.still(), data.flowing()));
            alias(slot, data.id());
        }
        // 液面的颜色和 UV 存在区块网格里，外观变动时重建；纯流速或雾色调整不重建网格。
        if (!next.equals(rendered)) {
            rendered = List.copyOf(next);
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null) mc.levelRenderer.allChanged();
        }
    }

    private static void alias(int slot, @Nullable String id) {
        String base = "gdynworld." + FluidSlots.name(slot);
        if (id == null) {
            ScriptLanguage.unalias("block." + base);
            ScriptLanguage.unalias("fluid_type." + base);
            ScriptLanguage.unalias("item." + base + "_bucket");
            return;
        }
        String key = FluidSlots.fluidKey(id);
        ScriptLanguage.alias("block." + base, key, id);
        ScriptLanguage.alias("fluid_type." + base, key, id);
        ScriptLanguage.alias("item." + base + "_bucket", FluidSlots.bucketKey(id), "%s");
    }

    private record Appearance(int slot) implements IClientFluidTypeExtensions {
        @Override public ResourceLocation getStillTexture() { return texture(FluidSlots.settings(slot).still(), false); }
        @Override public ResourceLocation getFlowingTexture() { return texture(FluidSlots.settings(slot).flowing(), true); }
        @Override public int getTintColor() { return FluidSlots.settings(slot).color(); }

        @Override
        public Vector3f modifyFogColor(Camera camera, float partialTick, ClientLevel level, int renderDistance,
                                      float darkenWorldAmount, Vector3f fluidFogColor) {
            int rgb = FluidSlots.settings(slot).fog();
            return fluidFogColor.set((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f);
        }

        private ResourceLocation texture(ResourceLocation requested, boolean flowing) {
            ResourceLocation fallback = flowing ? FLOWING : STILL;
            ResourceLocation sprite = requested.getNamespace().equals("server") ? serverSprite(slot, flowing) : requested;
            if (sprite.equals(fallback)) return fallback;
            // 首次下载或图集重载前，先用原版水帧；未找到的贴图也走相同回退。
            var manager = Minecraft.getInstance().getModelManager();
            if (manager == null) return fallback;
            try {
                var stitched = manager.getAtlas(InventoryMenu.BLOCK_ATLAS).getSprite(sprite);
                return stitched.contents().name().equals(MissingTextureAtlasSprite.getLocation()) ? fallback : sprite;
            } catch (IllegalStateException e) {
                return fallback; // 图集第一次加载或刚被清空，继续使用原版流体引用。
            }
        }
    }
}
