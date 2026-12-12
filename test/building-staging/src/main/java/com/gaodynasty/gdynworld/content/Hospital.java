package com.gaodynasty.gdynworld.content;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.Blueprints;
import com.gaodynasty.gdynworld.internal.building.BuildingCategory;
import com.gaodynasty.gdynworld.internal.building.BuildingSync;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingTypes;
import com.gaodynasty.gdynworld.internal.building.Interactions;
import com.gaodynasty.gdynworld.internal.script.ScriptAssignments;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Hospital {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "builtin/hospital");
    private static final int BEDS = 4;

    private Hospital() {}

    @SubscribeEvent
    static void register(ServerStartedEvent event) {
        var server = event.getServer();
        var template = Blueprints.get(server.overworld(), ID);
        if (template == null) {
            LogUtils.getLogger().error("Missing hospital blueprint {}", ID);
            return;
        }
        BuildingTypes.get(server).put(new BuildingType(
                ID, "Hospital", ID, BuildingCategory.CONSTRUCTIBLE, template.getSize(), BEDS, 0, 0));
        ScriptAssignments.get(server).setDefault(ID, "HospitalCare");
        // 病床属于方块实体，隐藏面向普通仓库的菜单。
        Interactions.useCustomStorageInteractions(ID);
        BuildingSync.sendTypes(server);
    }
}
