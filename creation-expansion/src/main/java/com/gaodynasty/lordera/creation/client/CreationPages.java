package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.client.ClientUi;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.internal.client.GdynSettingsScreen;
import com.gaodynasty.gdynworld.internal.client.uikit.debug.UiGalleryView;
import com.gaodynasty.lordera.creation.api.hub.Hub;
import com.gaodynasty.lordera.creation.sound.SoundEditor;
import com.gaodynasty.lordera.creation.vfx.VfxEditor;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** 总界面自带的几页。 */
public final class CreationPages {
    private CreationPages() {}

    public static void register() {
        Hub.page("agent", "more", title("agent"), 0, AgentView::new);
        Hub.page("files", "folder", title("files"), 10, FilesView::new);
        Hub.link("vfx", "play", title("vfx"), 20, VfxEditor::open);
        Hub.link("sound", "play", title("sound"), 30, SoundEditor::open);
        Hub.link("settings", "check", title("settings"), 90, () ->
                Minecraft.getInstance().setScreen(ClientUi.screen("settings", null, () -> new GdynSettingsScreen(null))));
        Hub.link("gallery", "eye", title("gallery"), 100, () -> Ui.open(new UiGalleryView()));
    }

    private static Component title(String page) { return Component.translatable("gui.lordera_creation.hub." + page); }
}
