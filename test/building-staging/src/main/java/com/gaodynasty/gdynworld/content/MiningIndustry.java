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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class MiningIndustry {
    private record Entry(String id, String name, String script, int workers) {}

    private static final List<Entry> BUILDINGS = List.of(
            new Entry("builtin/quarry", "Quarry", "QuarryExtraction", 0),
            new Entry("builtin/stone_refinery", "Stone Refinery", "StoneRefinery", 1));

    private MiningIndustry() {}

    @SubscribeEvent
    static void installScripts(ServerStartingEvent event) {
        var directory = FMLPaths.GAMEDIR.get().resolve("gdynworld/server_scripts/custom");
        for (String script : List.of("MiningPower.java", "QuarryExtraction.java", "StoneRefinery.java",
                "MiningShuttle.java", "MiningWarehouse.java")) {
            var target = directory.resolve(script);
            if (Files.exists(target)) {
                continue;
            }
            try (var input = MiningIndustry.class.getResourceAsStream("/gdynworld_scripts/custom/" + script)) {
                if (input == null) {
                    LogUtils.getLogger().warn("Missing mining industry script {}", script);
                    continue;
                }
                Files.createDirectories(directory);
                Files.copy(input, target);
            } catch (IOException e) {
                LogUtils.getLogger().warn("Could not install mining industry script {}", script, e);
            }
        }
    }

    @SubscribeEvent
    static void register(ServerStartedEvent event) {
        var server = event.getServer();
        for (Entry entry : BUILDINGS) {
            var id = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, entry.id());
            var template = Blueprints.get(server.overworld(), id);
            if (template == null) {
                LogUtils.getLogger().warn("Missing mining industry blueprint {}", id);
                continue;
            }
            BuildingTypes.get(server).put(new BuildingType(id, entry.name(), id,
                    BuildingCategory.CONSTRUCTIBLE, template.getSize(), entry.workers(), 0, 0));
            ScriptAssignments.get(server).setDefault(id, entry.script());
        }
        BuildingSync.sendTypes(server);
    }
}
