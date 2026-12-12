package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Change;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Field;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Page;
import com.gaodynasty.gdynworld.internal.client.script.ScriptText;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
final class ClientServerSettings {
    private ClientServerSettings() {}

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> ServerSettingsBridge.installBackend(new ServerSettingsBridge.Backend() {
            @Override
            public void requestSnapshot() {
                PacketDistributor.sendToServer(new ServerSettingsNetwork.ServerSettingsReq());
            }

            @Override
            public void submitChanges(List<Change> changes, boolean force) {
                if (changes.size() > com.gaodynasty.gdynworld.internal.config.ServerSettingsManager.MAX_CHANGES) {
                    ServerSettingsBridge.onApplyResult(new ServerSettingsBridge.ApplyResult(false, List.of(),
                            Component.translatable("config.gdynworld.server.backend.invalid_batch")));
                    return;
                }
                PacketDistributor.sendToServer(new ServerSettingsNetwork.ServerSettingsApplyReq(changes, force));
            }
        }));
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        ServerSettingsBridge.clear();
    }

    private static boolean sameConnection(IPayloadContext context) {
        var listener = Minecraft.getInstance().getConnection();
        return listener != null && listener.getConnection() == context.connection();
    }

    static void receive(ServerSettingsNetwork.ServerSettingsSnapshot packet, IPayloadContext context) {
        if (!sameConnection(context)) return;
        ServerSettingsBridge.onSnapshot(packet.pages().stream().map(page -> new Page(
                page.id(), localize(page.title()), page.order(), page.fields().stream().map(field -> new Field(
                field.key(), localize(field.section()), localize(field.label()), localize(field.hint()),
                field.kind(), field.value(), field.rev(), field.min(), field.max(), field.step(), field.options(),
                field.maxLength(), field.requiresRestart())).toList())).toList());
    }

    static void receive(ServerSettingsNetwork.ServerSettingsApplyResp packet, IPayloadContext context) {
        if (sameConnection(context)) ServerSettingsBridge.onApplyResult(packet.result());
    }

    @Nullable
    private static Component localize(@Nullable Component input) {
        if (input == null) return null;
        MutableComponent output;
        if (input.getContents() instanceof TranslatableContents text) {
            String translated = ScriptText.lookup(text.getKey());
            Object[] args = Arrays.stream(text.getArgs()).map(arg -> arg instanceof Component part ? localize(part) : arg).toArray();
            output = translated != null && args.length == 0 ? Component.literal(translated)
                    : Component.translatableWithFallback(text.getKey(), translated == null ? text.getFallback() : translated, args);
        } else {
            output = input.plainCopy();
        }
        output.setStyle(input.getStyle());
        input.getSiblings().forEach(sibling -> output.append(localize(sibling)));
        return output;
    }
}
