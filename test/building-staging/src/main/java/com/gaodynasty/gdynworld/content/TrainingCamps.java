package com.gaodynasty.gdynworld.content;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.Blueprints;
import com.gaodynasty.gdynworld.internal.building.BuildingCategory;
import com.gaodynasty.gdynworld.internal.building.BuildingSync;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingTypes;
import com.gaodynasty.gdynworld.internal.script.ScriptAssignments;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class TrainingCamps {
    private TrainingCamps() {}

    @SubscribeEvent
    static void installScripts(ServerStartingEvent event) {
        var directory = FMLPaths.GAMEDIR.get().resolve("gdynworld/server_scripts/custom");
        for (String name : List.of("BasicTrainingCamp.java", "TerrorTrainingCamp.java", "DemolitionTrooper.java")) {
            var target = directory.resolve(name);
            if (Files.exists(target)) continue;
            try (var source = TrainingCamps.class.getResourceAsStream("/gdynworld_scripts/custom/" + name)) {
                if (source == null) {
                    LogUtils.getLogger().warn("Missing training camp script {}", name);
                    continue;
                }
                Files.createDirectories(directory);
                Files.copy(source, target);
            } catch (IOException e) {
                LogUtils.getLogger().warn("Could not install training camp script {}", name, e);
            }
        }
    }

    @SubscribeEvent
    static void register(ServerStartedEvent event) {
        var server = event.getServer();
        registerCamp(server, "basic_training_camp", "Basic Training Camp", "BasicTrainingCamp", 4);
        registerCamp(server, "terror_training_camp", "Terror Training Camp", "TerrorTrainingCamp", 2);
        BuildingSync.sendTypes(server);
    }

    private static void registerCamp(MinecraftServer server, String path, String name, String script, int capacity) {
        var id = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "builtin/" + path);
        var template = Blueprints.get(server.overworld(), id);
        if (template == null) {
            LogUtils.getLogger().warn("Missing training camp blueprint {}", id);
            return;
        }
        BuildingTypes.get(server).put(new BuildingType(id, name, id, BuildingCategory.CONSTRUCTIBLE,
                template.getSize(), capacity, 0, 0));
        ScriptAssignments.get(server).setDefault(id, script);
    }
}
