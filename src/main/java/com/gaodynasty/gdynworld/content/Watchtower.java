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
import net.neoforged.neoforge.event.server.ServerStartedEvent;

@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Watchtower {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "builtin/watchtower");

    private Watchtower() {}

    @SubscribeEvent
    static void register(ServerStartedEvent event) {
        var server = event.getServer();
        var template = Blueprints.get(server.overworld(), ID);
        if (template == null) {
            LogUtils.getLogger().error("Missing watchtower blueprint {}", ID);
            return;
        }
        BuildingTypes.get(server).put(new BuildingType(
                ID, "Watchtower", ID, BuildingCategory.CONSTRUCTIBLE, template.getSize(), 1, 0, BuildingType.MAX_CLAIM));
        ScriptAssignments.get(server).setDefault(ID, "WatchtowerMorale");
        BuildingSync.sendTypes(server);
    }
}
