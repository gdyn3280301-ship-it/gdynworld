package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.internal.physics.movement.PlatformPayload;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingSync;
import com.gaodynasty.gdynworld.internal.building.BuildingWand;
import com.gaodynasty.gdynworld.internal.building.WandActionPayload;
import com.gaodynasty.gdynworld.internal.control.ControlListeners;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import com.gaodynasty.gdynworld.internal.npc.menu.NpcViews;
import com.gaodynasty.gdynworld.internal.network.ServerSettingsNetwork.ServerSettingsReq;
import com.gaodynasty.gdynworld.internal.network.ServerSettingsNetwork.ServerSettingsSnapshot;
import com.gaodynasty.gdynworld.internal.network.ServerSettingsNetwork.ServerSettingsApplyReq;
import com.gaodynasty.gdynworld.internal.network.ServerSettingsNetwork.ServerSettingsApplyResp;
import com.gaodynasty.gdynworld.internal.script.ClientScriptSync;
import com.gaodynasty.gdynworld.internal.script.ScriptImportPayload;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** 记录所有网络有效载荷。处理器运行在主线程上 (默认NeoForge). */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class GdynNetwork {
    private GdynNetwork() {}

    @SubscribeEvent
    static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("35");
        com.gaodynasty.gdynworld.internal.portal.DoorNet.register(registrar);
        com.gaodynasty.gdynworld.internal.uikit.net.SessionPackets.register(registrar);
        com.gaodynasty.gdynworld.internal.fx.EmitterNet.register(registrar);
        registrar
                .playToClient(com.gaodynasty.gdynworld.api.script.Notices.Payload.TYPE, com.gaodynasty.gdynworld.api.script.Notices.Payload.CODEC, com.gaodynasty.gdynworld.api.script.Notices.Payload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.backend.WalkPayload.TYPE, com.gaodynasty.gdynworld.internal.physics.backend.WalkPayload.CODEC, com.gaodynasty.gdynworld.internal.physics.backend.WalkPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.RulesPayload.TYPE, com.gaodynasty.gdynworld.internal.physics.RulesPayload.CODEC, com.gaodynasty.gdynworld.internal.physics.RulesPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.heat.HeatPayload.TYPE, com.gaodynasty.gdynworld.internal.physics.heat.HeatPayload.CODEC, com.gaodynasty.gdynworld.internal.physics.heat.HeatPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.damage.WearPayload.TYPE, com.gaodynasty.gdynworld.internal.physics.damage.WearPayload.CODEC, com.gaodynasty.gdynworld.internal.physics.damage.WearPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.air.WindPayload.TYPE, com.gaodynasty.gdynworld.internal.physics.air.WindPayload.CODEC, com.gaodynasty.gdynworld.internal.physics.air.WindPayload::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.physics.seat.DriveSync.Marker.TYPE,
                        com.gaodynasty.gdynworld.internal.physics.seat.DriveSync.Marker.CODEC,
                        com.gaodynasty.gdynworld.internal.physics.seat.DriveSync.Marker::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.seat.DriveSync.Ack.TYPE,
                        com.gaodynasty.gdynworld.internal.physics.seat.DriveSync.Ack.CODEC,
                        com.gaodynasty.gdynworld.internal.physics.seat.DriveSync.Ack::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.backend.DebugLines.TYPE,
                        com.gaodynasty.gdynworld.internal.physics.backend.DebugLines.CODEC,
                        com.gaodynasty.gdynworld.internal.physics.backend.DebugLines::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.backend.BodySync.Payload.TYPE,
                        com.gaodynasty.gdynworld.internal.physics.backend.BodySync.Payload.CODEC,
                        com.gaodynasty.gdynworld.internal.physics.backend.BodySync.Payload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Full.TYPE, com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Full.CODEC, com.gaodynasty.gdynworld.internal.physics.space.PieceSync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Page.TYPE, com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Page.CODEC, com.gaodynasty.gdynworld.internal.physics.space.PieceSync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Delta.TYPE, com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Delta.CODEC, com.gaodynasty.gdynworld.internal.physics.space.PieceSync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Bend.TYPE, com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Bend.CODEC, com.gaodynasty.gdynworld.internal.physics.space.PieceSync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Air.TYPE, com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Air.CODEC, com.gaodynasty.gdynworld.internal.physics.space.PieceSync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.soft.SoftSync.Add.TYPE, com.gaodynasty.gdynworld.internal.physics.soft.SoftSync.Add.CODEC, com.gaodynasty.gdynworld.internal.physics.soft.SoftSync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.soft.SoftSync.Move.TYPE, com.gaodynasty.gdynworld.internal.physics.soft.SoftSync.Move.CODEC, com.gaodynasty.gdynworld.internal.physics.soft.SoftSync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.soft.SoftSync.Gone.TYPE, com.gaodynasty.gdynworld.internal.physics.soft.SoftSync.Gone.CODEC, com.gaodynasty.gdynworld.internal.physics.soft.SoftSync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Gone.TYPE, com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Gone.CODEC, com.gaodynasty.gdynworld.internal.physics.space.PieceSync::handle)
                .playToClient(PlatformPayload.TYPE, PlatformPayload.CODEC, PlatformPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.DecorSync.Payload.TYPE, com.gaodynasty.gdynworld.internal.physics.DecorSync.Payload.CODEC, com.gaodynasty.gdynworld.internal.physics.DecorSync.Payload::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.physics.space.Layers.Fine.TYPE, com.gaodynasty.gdynworld.internal.physics.space.Layers.Fine.CODEC, com.gaodynasty.gdynworld.internal.physics.space.Layers.Fine::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.physics.ShovePayload.TYPE, com.gaodynasty.gdynworld.internal.physics.ShovePayload.CODEC, com.gaodynasty.gdynworld.internal.physics.ShovePayload::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.physics.movement.Riding.Mine.TYPE, com.gaodynasty.gdynworld.internal.physics.movement.Riding.Mine.CODEC, com.gaodynasty.gdynworld.internal.physics.movement.Riding.Mine::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.movement.Riding.Theirs.TYPE, com.gaodynasty.gdynworld.internal.physics.movement.Riding.Theirs.CODEC, com.gaodynasty.gdynworld.internal.physics.movement.Riding.Theirs::handle)
                .playToServer(PlatformPayload.Receipt.TYPE, PlatformPayload.Receipt.CODEC, PlatformPayload.Receipt::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.pack.PackDiff.Snapshot.TYPE,
                        com.gaodynasty.gdynworld.internal.pack.PackDiff.Snapshot.STREAM_CODEC,
                        com.gaodynasty.gdynworld.internal.pack.PackDiff.Snapshot::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.far.FarNet.Ask.TYPE, com.gaodynasty.gdynworld.internal.far.FarNet.Ask.CODEC, com.gaodynasty.gdynworld.internal.far.FarNet.Ask::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.far.FarNet.Reply.TYPE, com.gaodynasty.gdynworld.internal.far.FarNet.Reply.CODEC, com.gaodynasty.gdynworld.internal.far.FarNet.Reply::handle)
                .playToServer(ServerSettingsReq.TYPE, ServerSettingsReq.CODEC, ServerSettingsReq::handle)
                .playToClient(ServerSettingsSnapshot.TYPE, ServerSettingsSnapshot.CODEC, ServerSettingsSnapshot::handle)
                .playToServer(ServerSettingsApplyReq.TYPE, ServerSettingsApplyReq.CODEC, ServerSettingsApplyReq::handle)
                .playToClient(ServerSettingsApplyResp.TYPE, ServerSettingsApplyResp.CODEC, ServerSettingsApplyResp::handle)
                .playToServer(ScriptImportPayload.TYPE, ScriptImportPayload.STREAM_CODEC, ScriptImportPayload::handle)
                .playToClient(ScriptImportPayload.Reply.TYPE, ScriptImportPayload.Reply.STREAM_CODEC, ScriptImportPayload.Reply::handle)
                .playToClient(ClientScriptSync.Offer.TYPE, ClientScriptSync.Offer.CODEC, ClientScriptSync.Offer::handle)
                .playToClient(ClientScriptSync.Snapshot.TYPE, ClientScriptSync.Snapshot.STREAM_CODEC, ClientScriptSync.Snapshot::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.script.ModelSync.Payload.TYPE, com.gaodynasty.gdynworld.internal.script.ModelSync.Payload.CODEC, com.gaodynasty.gdynworld.internal.script.ModelSync.Payload::handle)
                .playToServer(ClientScriptSync.Receipt.TYPE, ClientScriptSync.Receipt.CODEC, ClientScriptSync.Receipt::handle)
                .playToServer(NpcCommandPayload.TYPE, NpcCommandPayload.STREAM_CODEC, NpcCommands::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.mob.MobOrderPayload.TYPE, com.gaodynasty.gdynworld.internal.mob.MobOrderPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.mob.MobOrderPayload::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.building.BuildingWorkPayload.TYPE, com.gaodynasty.gdynworld.internal.building.BuildingWorkPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.building.BuildingPlacement::work)
                .playToServer(com.gaodynasty.gdynworld.internal.building.DeclareBuildingPayload.TYPE, com.gaodynasty.gdynworld.internal.building.DeclareBuildingPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.building.BuildingPlacement::declare)
                .playToServer(DigSitePayload.TYPE, DigSitePayload.STREAM_CODEC, NpcCommands::digSite)
                .playToClient(com.gaodynasty.gdynworld.internal.npc.NpcRename.Open.TYPE, com.gaodynasty.gdynworld.internal.npc.NpcRename.Open.STREAM_CODEC, com.gaodynasty.gdynworld.internal.npc.NpcRename.Open::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.npc.NpcRename.Submit.TYPE, com.gaodynasty.gdynworld.internal.npc.NpcRename.Submit.STREAM_CODEC, com.gaodynasty.gdynworld.internal.npc.NpcRename.Submit::handle)
                .playToClient(com.gaodynasty.gdynworld.api.script.ModelFx.Payload.TYPE, com.gaodynasty.gdynworld.api.script.ModelFx.Payload.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.ModelFx.Payload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.script.PlayerSkills.SkillsPayload.TYPE, com.gaodynasty.gdynworld.internal.script.PlayerSkills.SkillsPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.PlayerSkills.SkillsPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.player.PlayerControl.Payload.TYPE, com.gaodynasty.gdynworld.internal.player.PlayerControl.Payload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.player.PlayerControl.Payload::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.player.PlayerControl.CancelPayload.TYPE, com.gaodynasty.gdynworld.internal.player.PlayerControl.CancelPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.player.PlayerControl.CancelPayload::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.script.PlayerSkills.CastPayload.TYPE, com.gaodynasty.gdynworld.internal.script.PlayerSkills.CastPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.PlayerSkills.CastPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.api.script.Shaders.Play.TYPE, com.gaodynasty.gdynworld.api.script.Shaders.Play.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.Shaders.Play::handle)
                .playToClient(com.gaodynasty.gdynworld.api.script.Shaders.Stop.TYPE, com.gaodynasty.gdynworld.api.script.Shaders.Stop.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.Shaders.Stop::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.script.IntentNet.Spec.TYPE, com.gaodynasty.gdynworld.internal.script.IntentNet.Spec.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.IntentNet.Spec::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.script.IntentNet.Show.TYPE, com.gaodynasty.gdynworld.internal.script.IntentNet.Show.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.IntentNet.Show::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.script.IntentNet.Hide.TYPE, com.gaodynasty.gdynworld.internal.script.IntentNet.Hide.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.IntentNet.Hide::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.script.IntentNet.Tags.TYPE, com.gaodynasty.gdynworld.internal.script.IntentNet.Tags.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.IntentNet.Tags::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.fx.ShaderSync.Payload.TYPE, com.gaodynasty.gdynworld.internal.fx.ShaderSync.Payload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.fx.ShaderSync.Payload::handle)
                .playToClient(TickTimePayload.TYPE, TickTimePayload.STREAM_CODEC, TickTimePayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.Sync.TYPE, com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.Sync.STREAM_CODEC, com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.Sync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.slot.data.DataSlots.Names.TYPE, com.gaodynasty.gdynworld.internal.slot.data.DataSlots.Names.STREAM_CODEC, com.gaodynasty.gdynworld.internal.slot.data.DataSlots.Names::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.slot.effect.EffectSlots.Sync.TYPE, com.gaodynasty.gdynworld.internal.slot.effect.EffectSlots.Sync.STREAM_CODEC, com.gaodynasty.gdynworld.internal.slot.effect.EffectSlots.Sync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.Sync.TYPE, com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.Sync.CODEC, com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.Sync::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.asset.AssetSync.Index.TYPE, com.gaodynasty.gdynworld.internal.asset.AssetSync.Index.STREAM_CODEC, com.gaodynasty.gdynworld.internal.asset.AssetSync.Index::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.asset.AssetSync.Request.TYPE, com.gaodynasty.gdynworld.internal.asset.AssetSync.Request.STREAM_CODEC, com.gaodynasty.gdynworld.internal.asset.AssetSync.Request::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.asset.AssetSync.Data.TYPE, com.gaodynasty.gdynworld.internal.asset.AssetSync.Data.STREAM_CODEC, com.gaodynasty.gdynworld.internal.asset.AssetSync.Data::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.sound.SoundNet.Play.TYPE, com.gaodynasty.gdynworld.internal.sound.SoundNet.Play.STREAM_CODEC, com.gaodynasty.gdynworld.internal.sound.SoundNet.Play::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.sound.SoundNet.Bus.TYPE, com.gaodynasty.gdynworld.internal.sound.SoundNet.Bus.STREAM_CODEC, com.gaodynasty.gdynworld.internal.sound.SoundNet.Bus::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.sound.SoundNet.Tune.TYPE, com.gaodynasty.gdynworld.internal.sound.SoundNet.Tune.STREAM_CODEC, com.gaodynasty.gdynworld.internal.sound.SoundNet.Tune::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.sound.SoundNet.Stop.TYPE, com.gaodynasty.gdynworld.internal.sound.SoundNet.Stop.STREAM_CODEC, com.gaodynasty.gdynworld.internal.sound.SoundNet.Stop::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ScriptNet.InteractionsRequest.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.InteractionsRequest.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet.InteractionsRequest::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.script.ScriptNet.InteractionsReply.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.InteractionsReply.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet.InteractionsReply::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.npc.library.NpcLibrary.Request.TYPE, com.gaodynasty.gdynworld.internal.npc.library.NpcLibrary.Request.STREAM_CODEC, com.gaodynasty.gdynworld.internal.npc.library.NpcLibrary::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.npc.library.NpcLibrary.ListPayload.TYPE, com.gaodynasty.gdynworld.internal.npc.library.NpcLibrary.ListPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.npc.library.NpcLibrary.ListPayload::handle)
                .playToServer(com.gaodynasty.gdynworld.api.script.ScriptEvents.ToServer.TYPE, com.gaodynasty.gdynworld.api.script.ScriptEvents.ToServer.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.ScriptEvents.ToServer::handle)
                .playToClient(com.gaodynasty.gdynworld.api.script.ScriptEvents.Payload.TYPE,
                        com.gaodynasty.gdynworld.api.script.ScriptEvents.Payload.STREAM_CODEC,
                        com.gaodynasty.gdynworld.api.script.ScriptEvents.Payload::handle)
                .playToClient(AnimPayload.TYPE, AnimPayload.STREAM_CODEC, AnimPayload::handle)
                .playToClient(PosePayload.TYPE, PosePayload.STREAM_CODEC, PosePayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.physics.PhysicsPayload.TYPE, com.gaodynasty.gdynworld.internal.physics.PhysicsPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.physics.PhysicsPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.api.script.Alerts.Payload.TYPE, com.gaodynasty.gdynworld.api.script.Alerts.Payload.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.Alerts.Payload::handle)
                .playToClient(com.gaodynasty.gdynworld.api.script.Badges.Payload.TYPE, com.gaodynasty.gdynworld.api.script.Badges.Payload.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.Badges.Payload::handle)
                .playToClient(com.gaodynasty.gdynworld.api.script.AnimationDefs.Reply.TYPE, com.gaodynasty.gdynworld.api.script.AnimationDefs.Reply.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.AnimationDefs.Reply::handle)
                .playToServer(com.gaodynasty.gdynworld.api.script.AnimationDefs.Request.TYPE, com.gaodynasty.gdynworld.api.script.AnimationDefs.Request.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.AnimationDefs.Request::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.script.ViewNet.Reply.TYPE, com.gaodynasty.gdynworld.internal.script.ViewNet.Reply.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ViewNet::onReply)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ViewNet.Request.TYPE, com.gaodynasty.gdynworld.internal.script.ViewNet.Request.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ViewNet::onRequest)
                .playToClient(com.gaodynasty.gdynworld.api.script.Choices.Request.TYPE, com.gaodynasty.gdynworld.api.script.Choices.Request.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.Choices.Request::handle)
                .playToClient(com.gaodynasty.gdynworld.api.script.Choices.Withdraw.TYPE, com.gaodynasty.gdynworld.api.script.Choices.Withdraw.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.Choices.Withdraw::handle)
                .playToServer(com.gaodynasty.gdynworld.api.script.Choices.Answer.TYPE, com.gaodynasty.gdynworld.api.script.Choices.Answer.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.Choices.Answer::handle)
                .playToServer(com.gaodynasty.gdynworld.api.script.Choices.PickPayload.TYPE, com.gaodynasty.gdynworld.api.script.Choices.PickPayload.STREAM_CODEC, com.gaodynasty.gdynworld.api.script.Choices.PickPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.npc.data.NpcDataSync.DefsPayload.TYPE, com.gaodynasty.gdynworld.internal.npc.data.NpcDataSync.DefsPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.npc.data.NpcDataSync::onDefs)
                .playToClient(com.gaodynasty.gdynworld.internal.npc.data.NpcDataSync.ValuesPayload.TYPE, com.gaodynasty.gdynworld.internal.npc.data.NpcDataSync.ValuesPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.npc.data.NpcDataSync::onValues)
                .playToServer(com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads.Request.TYPE, com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads.Request.STREAM_CODEC, com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads::onRequest)
                .playToClient(com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads.Reply.TYPE, com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads.Reply.STREAM_CODEC, com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads::onReply)
                .playToClient(com.gaodynasty.gdynworld.internal.script.ScriptNet.LangPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.LangPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onLang)
                .playToClient(com.gaodynasty.gdynworld.internal.script.ScriptNet.StatesPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.StatesPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onStates)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ScriptNet.WatchPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.WatchPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onWatch)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ScriptNet.CastPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.CastPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onCast)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ScriptNet.ParamPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.ParamPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onParam)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ScriptNet.SubmitPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.SubmitPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onSubmit)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ScriptNet.PickPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.PickPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onPick)
                .playToClient(com.gaodynasty.gdynworld.internal.script.ScriptNet.VerdictPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.VerdictPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onVerdict)
                .playToClient(com.gaodynasty.gdynworld.internal.script.ScriptNet.OpenEditorPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.OpenEditorPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onOpenEditor)
                .playToServer(com.gaodynasty.gdynworld.internal.script.ScriptNet.SetScriptsPayload.TYPE, com.gaodynasty.gdynworld.internal.script.ScriptNet.SetScriptsPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.script.ScriptNet::onSetScripts)
                .playToServer(com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.TYPE, com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.building.BuildingActionPayload::handle)
                .playToServer(com.gaodynasty.gdynworld.internal.network.OrderModePayload.TYPE, com.gaodynasty.gdynworld.internal.network.OrderModePayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.network.OrderModePayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.fx.FxLibrary.DefsPayload.TYPE, com.gaodynasty.gdynworld.internal.fx.FxLibrary.DefsPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.fx.FxLibrary::onDefs)
                .playToClient(com.gaodynasty.gdynworld.internal.fx.FxLibrary.PlayPayload.TYPE, com.gaodynasty.gdynworld.internal.fx.FxLibrary.PlayPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.fx.FxLibrary::onPlay)
                .playToServer(com.gaodynasty.gdynworld.internal.control.OpPayload.TYPE, com.gaodynasty.gdynworld.internal.control.OpPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.control.OpPayload::handle)
                .playToClient(WorkSites.SyncPayload.TYPE, WorkSites.SyncPayload.STREAM_CODEC, WorkSites::onSync)
                .playToClient(com.gaodynasty.gdynworld.internal.network.FailPayload.TYPE, com.gaodynasty.gdynworld.internal.network.FailPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.network.FailPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.network.SelectUnitsPayload.TYPE, com.gaodynasty.gdynworld.internal.network.SelectUnitsPayload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.network.SelectUnitsPayload::handle)
                .playToClient(com.gaodynasty.gdynworld.internal.building.ResidentDisplay.Payload.TYPE, com.gaodynasty.gdynworld.internal.building.ResidentDisplay.Payload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.building.ResidentDisplay::onClient)
                .playToClient(com.gaodynasty.gdynworld.internal.faction.PlayerInfoSync.Payload.TYPE, com.gaodynasty.gdynworld.internal.faction.PlayerInfoSync.Payload.STREAM_CODEC, com.gaodynasty.gdynworld.internal.faction.PlayerInfoSync::onClient)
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
