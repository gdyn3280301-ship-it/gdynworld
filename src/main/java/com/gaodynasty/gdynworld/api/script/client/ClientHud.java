package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 客户端脚本隐藏原版画面元素（开镜藏准星和手、过场藏整个 HUD）。按来源登记，几个来源取并集：
 * <pre>{@code
 * ClientHud.hide("mypack:scope", ClientHud.Element.CROSSHAIR, ClientHud.Element.HAND);
 * ClientHud.show("mypack:scope");   // 撤掉这个来源
 * }</pre>
 * 脚本被热重载换掉、整套重载时它登记的自动撤掉。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientHud {
    /** 能藏的元素。{@code HAND} 是第一人称的手和手持物品（两只手一起）。 */
    public enum Element {
        CROSSHAIR(VanillaGuiLayers.CROSSHAIR), HOTBAR(VanillaGuiLayers.HOTBAR), HEALTH(VanillaGuiLayers.PLAYER_HEALTH),
        ARMOR(VanillaGuiLayers.ARMOR_LEVEL), FOOD(VanillaGuiLayers.FOOD_LEVEL), AIR(VanillaGuiLayers.AIR_LEVEL),
        EXPERIENCE(VanillaGuiLayers.EXPERIENCE_BAR), EFFECTS(VanillaGuiLayers.EFFECTS), CHAT(VanillaGuiLayers.CHAT),
        TAB_LIST(VanillaGuiLayers.TAB_LIST),
        HAND(null);

        final ResourceLocation layer;

        Element(ResourceLocation layer) {
            this.layer = layer;
        }
    }

    private static final Map<String, Set<Element>> SOURCES = new LinkedHashMap<>();
    private static final ScriptOwner.Tags<String> OWNERS = ScriptOwner.Tags.byKey();
    private static final Set<ResourceLocation> hiddenLayers = new java.util.HashSet<>();
    private static boolean hideHand;

    private ClientHud() {}

    /** 来源 {@code id} 藏这些元素（替换这个来源之前藏的）。 */
    public static void hide(String id, Element... elements) {
        Set<Element> set = EnumSet.noneOf(Element.class);
        set.addAll(java.util.List.of(elements));
        SOURCES.put(OWNERS.tag(id), set);
        rebuild();
    }

    /** 撤掉来源 {@code id}。 */
    public static void show(String id) {
        if (SOURCES.remove(id) != null) {
            OWNERS.forget(id);
            rebuild();
        }
    }

    /** 现在有没有藏着 {@code e}。 */
    public static boolean hidden(Element e) {
        return e == Element.HAND ? hideHand : hiddenLayers.contains(e.layer);
    }

    private static void rebuild() {
        hiddenLayers.clear();
        hideHand = false;
        for (Set<Element> set : SOURCES.values()) {
            for (Element e : set) {
                if (e == Element.HAND) hideHand = true;
                else hiddenLayers.add(e.layer);
            }
        }
    }

    @SubscribeEvent
    static void onLayer(RenderGuiLayerEvent.Pre event) {
        if (!hiddenLayers.isEmpty() && hiddenLayers.contains(event.getName())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void onHand(RenderHandEvent event) {
        if (hideHand) {
            event.setCanceled(true);
        }
    }

    /** 引擎用：客户端脚本整套重载前清空。 */
    public static void clear() {
        SOURCES.clear();
        OWNERS.clear();
        rebuild();
    }

    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(Predicate<Class<?>> stale) {
        OWNERS.purge(stale, SOURCES::remove);
        rebuild();
    }
}
