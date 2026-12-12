package com.gaodynasty.gdynworld.content;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.Blueprints;
import com.gaodynasty.gdynworld.internal.building.BuildingCategory;
import com.gaodynasty.gdynworld.internal.building.BuildingSync;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingTypes;
import com.gaodynasty.gdynworld.internal.script.ScriptAssignments;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;

import java.io.IOException;
import java.nio.file.Files;

/** 测试内容启用时，将测试蓝图及其建筑脚本接到现有建筑系统。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class SlimeWorkshop {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("gdynworld_crystal_test", "slime_workshop");
    private static final ResourceLocation CAKE = ResourceLocation.fromNamespaceAndPath(ID.getNamespace(), "slime_cake");
    private static final ResourceLocation SCRIPT = ResourceLocation.fromNamespaceAndPath(ID.getNamespace(), "scripts/slime_cake_workshop.java");

    private SlimeWorkshop() {}

    @SubscribeEvent
    static void installScript(ServerStartingEvent event) {
        if (!BuiltInRegistries.ITEM.containsKey(CAKE)) {
            return;
        }
        var target = FMLPaths.GAMEDIR.get().resolve("gdynworld/server_scripts/custom/SlimeCakeWorkshop.java");
        if (Files.exists(target)) {
            return;
        }
        var resource = event.getServer().getResourceManager().getResource(SCRIPT);
        if (resource.isEmpty()) {
            LogUtils.getLogger().warn("Missing test workshop script {}", SCRIPT);
            return;
        }
        try (var stream = resource.get().open()) {
            Files.createDirectories(target.getParent());
            Files.copy(stream, target);
        } catch (IOException e) {
            LogUtils.getLogger().warn("Could not install test workshop script {}", SCRIPT, e);
        }
    }

    @SubscribeEvent
    static void register(ServerStartedEvent event) {
        if (!BuiltInRegistries.ITEM.containsKey(CAKE)) {
            return;
        }
        var server = event.getServer();
        var template = Blueprints.get(server.overworld(), ID);
        if (template == null) {
            LogUtils.getLogger().warn("Missing test workshop blueprint {}", ID);
            return;
        }
        BuildingTypes.get(server).put(new BuildingType(
                ID, "Slime Workshop", ID, BuildingCategory.CONSTRUCTIBLE, template.getSize(), 1, 0, 0));
        ScriptAssignments.get(server).setDefault(ID, "SlimeCakeWorkshop");
        BuildingSync.sendTypes(server);
    }
}
