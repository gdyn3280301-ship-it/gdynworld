package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.api.script.ServerSettings;
import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/** 将 OP 资源同步上限暴露为服务端可视化可调参数。 */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID)
public final class OpSyncSettingsPage {
    private static final String ID = "lordera_creation:sync";
    private static final String KEY = ID + ".";

    private OpSyncSettingsPage() {}

    @SubscribeEvent
    static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(OpSyncSettingsPage::register);
    }

    private static Component text(String name) {
        return Component.translatable("settings.lordera_creation.sync." + name);
    }

    static void register() {
        ServerSettings.registerPage(ID, Component.translatable("settings.lordera_creation.sync.title"), 25, page -> {
            var limits = text("section.limits");
            var transfer = text("section.transfer");
            page.saveWith(OpSyncConfig::save);

            page.intField(KEY + "maxTreeMb", limits, text("max_tree_mb"), text("max_tree_mb.hint"),
                    64, 8192, 64, false, s -> OpSyncConfig.get().maxTreeMb, (s, v) -> OpSyncConfig.get().maxTreeMb = v);
            page.intField(KEY + "maxFileMb", limits, text("max_file_mb"), text("max_file_mb.hint"),
                    1, 256, 1, false, s -> OpSyncConfig.get().maxFileMb, (s, v) -> OpSyncConfig.get().maxFileMb = v);
            page.intField(KEY + "maxFiles", limits, text("max_files"), text("max_files.hint"),
                    256, 65536, 256, false, s -> OpSyncConfig.get().maxFiles, (s, v) -> OpSyncConfig.get().maxFiles = v);

            page.intField(KEY + "maxUploadMb", transfer, text("max_upload_mb"), text("max_upload_mb.hint"),
                    4, 1024, 4, false, s -> OpSyncConfig.get().maxUploadMb, (s, v) -> OpSyncConfig.get().maxUploadMb = v);
            page.intField(KEY + "maxUploadFiles", transfer, text("max_upload_files"), text("max_upload_files.hint"),
                    16, 4096, 16, false, s -> OpSyncConfig.get().maxUploadFiles, (s, v) -> OpSyncConfig.get().maxUploadFiles = v);
            page.intField(KEY + "transferTimeoutSeconds", transfer, text("timeout_seconds"), text("timeout_seconds.hint"),
                    15, 600, 15, false, s -> OpSyncConfig.get().transferTimeoutSeconds, (s, v) -> OpSyncConfig.get().transferTimeoutSeconds = v);
            page.intField(KEY + "historyKeep", transfer, text("history_keep"), text("history_keep.hint"),
                    2, 64, 1, false, s -> OpSyncConfig.get().historyKeep, (s, v) -> OpSyncConfig.get().historyKeep = v);
        });
    }
}
