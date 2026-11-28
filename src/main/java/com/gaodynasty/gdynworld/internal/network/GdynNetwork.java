package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingSync;
import com.gaodynasty.gdynworld.internal.building.BuildingWand;
import com.gaodynasty.gdynworld.internal.building.WandActionPayload;
import com.gaodynasty.gdynworld.internal.control.ControlListeners;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import com.gaodynasty.gdynworld.internal.npc.menu.NpcViews;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Registers all network payloads. Handlers run on the main thread (NeoForge default). */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class GdynNetwork {
    private GdynNetwork() {}

    @SubscribeEvent
    static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToServer(NpcCommandPayload.TYPE, NpcCommandPayload.STREAM_CODEC, NpcCommands::handle)
                .playToServer(DigOrderPayload.TYPE, DigOrderPayload.STREAM_CODEC, NpcCommands::dig)
                .playToServer(BuildOrderPayload.TYPE, BuildOrderPayload.STREAM_CODEC, NpcCommands::build)
                .playToServer(com.gaodynasty.gdynworld.internal.building.BuildingWorkPayload.TYPE, com.gaodynasty.gdynworld.internal.building.BuildingWorkPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.building.BuildingPlacement::work)
                .playToServer(com.gaodynasty.gdynworld.internal.building.DeclareBuildingPayload.TYPE, com.gaodynasty.gdynworld.internal.building.DeclareBuildingPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.building.BuildingPlacement::declare)
                .playToServer(DigSitePayload.TYPE, DigSitePayload.STREAM_CODEC, NpcCommands::digSite)
                .playToClient(BarkPayload.TYPE, BarkPayload.STREAM_CODEC, BarkPayload::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads.Request.TYPE, com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads.Request.STREAM_CODEC, com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads::onRequest)
                .playToClient(com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads.Reply.TYPE, com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads.Reply.STREAM_CODEC, com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads::onReply)
                .playToClient(com.gaodynasty.gdynworld.internal.script.ScriptNet.LangPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.LangPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onLang)
                .playToClient(com.gaodynasty.gdynworld.internal.script.ScriptNet.StatesPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.StatesPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onStates)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ScriptNet.WatchPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.WatchPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onWatch)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ScriptNet.CastPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.CastPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onCast)
                .playToClient(com.gaodynasty.gdynworld.internal.script.ScriptNet.OpenEditorPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.OpenEditorPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onOpenEditor)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ScriptNet.SetScriptsPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.SetScriptsPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onSetScripts)
                .playToServer(com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.TYPE, com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.building.BuildingActionPayload::handle)
                .playToClient(WorkSites.SyncPayload.TYPE, WorkSites.SyncPayload.STREAM_CODEC, WorkSites::onSync)
                .playToServer(ControlListenerPayload.TYPE, ControlListenerPayload.STREAM_CODEC, ControlListeners::handle)
                .playToServer(SetNpcViewsPayload.TYPE, SetNpcViewsPayload.STREAM_CODEC, NpcViews::handle)
                .playToServer(WandActionPayload.TYPE, WandActionPayload.STREAM_CODEC, BuildingWand::handleAction)
                .playToClient(BuildingSync.TypesPayload.TYPE, BuildingSync.TypesPayload.STREAM_CODEC, BuildingSync::onTypes)
                .playToClient(BuildingSync.BuildingsPayload.TYPE, BuildingSync.BuildingsPayload.STREAM_CODEC, BuildingSync::onBuildings)
                .playToClient(BuildingSync.BlueprintsPayload.TYPE, BuildingSync.BlueprintsPayload.STREAM_CODEC, BuildingSync::onBlueprints)
                .playToServer(com.gaodynasty.gdynworld.internal.building.Materials.QueryPayload.TYPE, com.gaodynasty.gdynworld.internal.building.Materials.QueryPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.building.Materials::onQuery)
                .playToClient(com.gaodynasty.gdynworld.internal.building.Materials.ReportPayload.TYPE, com.gaodynasty.gdynworld.internal.building.Materials.ReportPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.building.Materials::onReport);
    }
}
