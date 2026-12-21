package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.script.ScriptText;
import com.gaodynasty.gdynworld.internal.registry.GdynCreativeTabs;
import com.gaodynasty.gdynworld.internal.slot.content.ContentSlots;
import com.gaodynasty.gdynworld.internal.slot.content.SlotItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.event.AddPackFindersEvent;

/** 客户端登记：内存资源包、脚本物品的自定义渲染、额外模型、名字、绑定变了以后的刷新。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class SlotClient {
    private static BlockEntityWithoutLevelRenderer renderer;

    private SlotClient() {}

    static {
        SlotItem.namer = ScriptText::get;
        com.gaodynasty.gdynworld.internal.slot.data.DataSlots.clientNames = SlotClient::dataNames;
        ContentSlots.clientRefresh = () -> {
            SlotAssets.markDirty();
            Minecraft.getInstance().execute(SlotClient::rebuildTab);
        };
    }

    @SubscribeEvent
    static void onPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() == PackType.CLIENT_RESOURCES) {
            event.addRepositorySource(add -> add.accept(com.gaodynasty.gdynworld.internal.slot.MemoryPack.pack("gdynworld_script_content",
                    "Lord Era script content", PackType.CLIENT_RESOURCES, SlotAssets::content)));
        }
    }

    @SubscribeEvent
    static void onExtensions(RegisterClientExtensionsEvent event) {
        IClientItemExtensions ext = new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) {
                    renderer = new SlotItemRenderer();
                }
                return renderer;
            }
        };
        event.registerItem(ext, ContentSlots.items().toArray(Item[]::new));
        event.registerItem(ext, ContentSlots.blocks().stream().map(b -> b.asItem()).toArray(Item[]::new));
    }

    @SubscribeEvent
    static void onKeys(net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent event) {
        ScriptKeys.register(event);
    }

    @SubscribeEvent
    static void onSpecialSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            var bow = com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind.BOW;
            var crossbow = com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind.CROSSBOW;
            var shield = com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind.SHIELD;
            for (var kind : java.util.List.of(bow, crossbow, shield)) {
                for (int i = 0; i < kind.pool.size(); i++) {
                    Item item = kind.pool.get(i);
                    var active = net.minecraft.resources.ResourceLocation.withDefaultNamespace(kind == shield ? "blocking" : "pulling");
                    net.minecraft.client.renderer.item.ItemProperties.register(item, active, (stack, level, entity, seed) ->
                            entity != null && entity.isUsingItem() && entity.getUseItem() == stack ? 1 : 0);
                    if (kind == shield) continue;
                    net.minecraft.client.renderer.item.ItemProperties.register(item, net.minecraft.resources.ResourceLocation.withDefaultNamespace("pull"),
                            (stack, level, entity, seed) -> {
                                if (entity == null || entity.getUseItem() != stack) return 0;
                                int ticks = kind == bow ? com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.charge(item, 20)
                                        : Math.max(1, item.getUseDuration(stack, entity) - 3);
                                return (float) (item.getUseDuration(stack, entity) - entity.getUseItemRemainingTicks()) / ticks;
                            });
                    if (kind == crossbow) {
                        net.minecraft.client.renderer.item.ItemProperties.register(item, net.minecraft.resources.ResourceLocation.withDefaultNamespace("charged"),
                                (stack, level, entity, seed) -> net.minecraft.world.item.CrossbowItem.isCharged(stack) ? 1 : 0);
                        net.minecraft.client.renderer.item.ItemProperties.register(item, net.minecraft.resources.ResourceLocation.withDefaultNamespace("firework"),
                                (stack, level, entity, seed) -> stack.getOrDefault(net.minecraft.core.component.DataComponents.CHARGED_PROJECTILES,
                                        net.minecraft.world.item.component.ChargedProjectiles.EMPTY).contains(net.minecraft.world.item.Items.FIREWORK_ROCKET) ? 1 : 0);
                    }
                }
            }
        });
    }

    @SubscribeEvent
    static void onSpecialColors(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Item event) {
        var pool = com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind.SPAWN_EGG.pool;
        for (int i = 0; i < pool.size(); i++) {
            event.register((stack, layer) -> {
                var binding = com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.binding(stack.getItem());
                return binding == null || layer < 0 || layer > 1 ? -1
                        : 0xFF000000 | binding.data().getInt(layer == 0 ? "shell" : "spots");
            }, pool.get(i));
        }
    }

    @SubscribeEvent
    static void onRenderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ContentSlots.BLOCK_ENTITY.get(), SlotBlockRenderer::new);
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        SlotAssets.tick();
        ScriptLanguage.ensure();
        com.gaodynasty.gdynworld.api.script.client.ClientKeys.tick();
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        CreativeSlotFilter.boundEnchantments = java.util.Set.of();
        if (!Minecraft.getInstance().isLocalServer()) {
            ContentSlots.clientLoggedOut();   // 下一个服务器会重发；资源包等收到新绑定再算
            SlotAssets.markDirty();
        }
        rebuildTab();
    }

    /** 附魔、伤害类型空位的显示名指到脚本语言表。 */
    private static void dataNames(com.gaodynasty.gdynworld.internal.slot.data.DataSlots.Names n) {
        CreativeSlotFilter.boundEnchantments = n.enchantIds().keySet().stream()
                .map(i -> "enchant_slot_" + i).collect(java.util.stream.Collectors.toUnmodifiableSet());
        String ns = GdynWorld.MOD_ID;
        for (int i = 0; i < n.enchants(); i++) {
            String id = n.enchantIds().get(i);
            String key = "enchantment." + ns + ".enchant_slot_" + i;
            ScriptLanguage.alias(key, id != null ? "enchantment." + path(id) : "enchantment." + ns + ".slot_empty", id != null ? id : "?");
        }
        for (int i = 0; i < n.damages(); i++) {
            String id = n.damageIds().get(i);
            String base = "death.attack." + ns + ".damage_slot_" + i;
            String to = id != null ? "death.attack." + path(id) : "death.attack.generic";
            ScriptLanguage.alias(base, to, "%1$s died");
            ScriptLanguage.alias(base + ".player", id != null ? to + ".player" : "death.attack.generic.player", "%1$s died because of %2$s");
            ScriptLanguage.alias(base + ".item", id != null ? to + ".player" : "death.attack.generic.player", "%1$s died because of %2$s");
        }
        CreativeSlotFilter.refresh(false);
    }

    private static String path(String id) {
        return id.replace(':', '.').replace('/', '.');
    }

    /** 创造栏「脚本内容」页、自定义脚本页与搜索总览栏按新绑定重建。 */
    static void rebuildTab() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null || mc.level == null) {
            return;
        }
        var params = new CreativeModeTab.ItemDisplayParameters(
                mc.player.connection.enabledFeatures(), mc.player.canUseGameMasterBlocks(), mc.level.registryAccess());
        GdynCreativeTabs.SCRIPT_CONTENT.get().buildContents(params);
        for (int i = 0; i < com.gaodynasty.gdynworld.internal.slot.tab.TabSlots.POOL.size(); i++) {
            com.gaodynasty.gdynworld.internal.slot.tab.TabSlots.POOL.get(i).buildContents(params);
        }
        CreativeSlotFilter.refreshSearch(mc.player, params);
    }
}
