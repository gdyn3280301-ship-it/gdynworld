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
public final class BasicMagicTable {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "builtin/magic_table");

    private BasicMagicTable() {}

    @SubscribeEvent
    static void installScripts(ServerStartingEvent event) {
        var directory = FMLPaths.GAMEDIR.get().resolve("gdynworld/server_scripts/custom");
        for (String name : List.of("MagicTableMana.java", "FrostWalkerSpell.java")) {
            var target = directory.resolve(name);
            if (Files.exists(target)) {
                continue;
            }
            try (var source = BasicMagicTable.class.getResourceAsStream("/gdynworld_scripts/custom/" + name)) {
                if (source == null) {
                    LogUtils.getLogger().warn("Missing magic script {}", name);
                    continue;
                }
                Files.createDirectories(directory);
                Files.copy(source, target);
            } catch (IOException e) {
                LogUtils.getLogger().warn("Could not install magic script {}", name, e);
            }
        }
    }

    @SubscribeEvent
    static void register(ServerStartedEvent event) {
        var server = event.getServer();
        var template = Blueprints.get(server.overworld(), ID);
        if (template == null) {
            LogUtils.getLogger().warn("Missing magic table blueprint {}", ID);
            return;
        }
        BuildingTypes.get(server).put(new BuildingType(ID, "Basic Magic Table", ID,
                BuildingCategory.CONSTRUCTIBLE, template.getSize(), 0, 0, 0));
        ScriptAssignments.get(server).setDefault(ID, "MagicTableMana");
        BuildingSync.sendTypes(server);
    }
}
