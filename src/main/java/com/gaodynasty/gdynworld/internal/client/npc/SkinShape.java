package com.gaodynasty.gdynworld.internal.client.npc;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * 皮肤是细手臂（Alex）还是粗手臂，直接看图：细手臂的右臂在 64×64 的贴图上少占两列，第 54、55 列是空的。
 * 不用另外配，也不用同步。只在渲染线程用，每张图看一次。
 */
public final class SkinShape {
    private SkinShape() {}

    private static final Map<ResourceLocation, Boolean> SLIM = new HashMap<>();

    public static boolean slim(ResourceLocation skin) {
        Boolean known = SLIM.get(skin);
        if (known == null) SLIM.put(skin, known = look(skin));
        return known;
    }

    private static boolean look(ResourceLocation skin) {
        var mc = Minecraft.getInstance();
        if (mc.getTextureManager().getTexture(skin, null) instanceof DynamicTexture t) return t.getPixels() != null && slim(t.getPixels());
        var file = mc.getResourceManager().getResource(skin);
        if (file.isEmpty()) return false;
        try (var in = file.get().open(); var image = NativeImage.read(in)) {
            return slim(image);
        } catch (java.io.IOException e) {
            return false;
        }
    }

    static boolean slim(NativeImage image) {
        int k = image.getWidth() / 64;
        if (k < 1 || image.getHeight() != image.getWidth()) return false;
        for (int y = 20 * k; y < 32 * k; y++) for (int x = 54 * k; x < 56 * k; x++) if (image.getPixelRGBA(x, y) >>> 24 != 0) return false;
        return image.getPixelRGBA(44 * k, 20 * k) >>> 24 != 0;   // 整条手臂都空的不算
    }

    /** 资源包重载以后重新看。 */
    public static void clear() {
        SLIM.clear();
    }
}
