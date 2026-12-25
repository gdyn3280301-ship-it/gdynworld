package com.gaodynasty.gdynworld.internal.client.notice;

import com.gaodynasty.gdynworld.api.script.Notices.Level;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.List;
import java.util.Optional;

/** 全部消息：最新的在上面，长的换行，点一条就复制。 */
final class NoticesView extends View {
    private static final List<String> TABS = List.of("all", "problems");

    private final UiState<String> tab = state("all");
    private final UiState<Integer> version = state(NoticeBoard.counter());

    @Override protected void onTick() {
        if (version.peek() != NoticeBoard.counter()) version.set(NoticeBoard.counter());
    }

    @Override protected void build(Build ui) {
        ui.window(tr("notice.gdynworld.title")).width(420).height(280).build(() -> {
            ui.row().gap(8).center().build(() -> {
                ui.tabs(tab, TABS, id -> tr("notice.gdynworld.tab." + id).getString()).grow();
                ui.button(tr("notice.gdynworld.clear"), NoticeBoard::clear);
            });
            ui.scroll().grow().widthPercent(100).gap(4).build(() -> {
                version.get();
                boolean problems = tab.get().equals("problems");
                var lines = NoticeBoard.lines().stream().filter(l -> !problems || l.level() == Level.BAD || l.level() == Level.WARN).toList();
                if (lines.isEmpty()) ui.text(tr("notice.gdynworld.none")).muted();
                for (var l : lines) {
                    String text = ChatFormatting.stripFormatting(l.text().getString());
                    // 消息里有一段写了「点击复制」的（比如路径），就只复制那段
                    String copy = l.text().visit((style, part) -> style.getClickEvent() != null && style.getClickEvent().getAction() == ClickEvent.Action.COPY_TO_CLIPBOARD
                            ? Optional.of(style.getClickEvent().getValue()) : Optional.<String>empty(), Style.EMPTY).orElse(text);
                    ui.column().key(l.id()).widthPercent(100).gap(1).tooltip(tr("notice.gdynworld.copy")).onClick(() -> {
                        Minecraft.getInstance().keyboardHandler.setClipboard(copy);
                        Ui.toast(tr("notice.gdynworld.copied"), Ui.ToastKind.GOOD);
                    }).build(() -> {
                        ui.text(l.time() + "  " + Component.translatable(l.source()).getString()).plain().muted();
                        var line = ui.text(text).plain().wrap().widthPercent(100);
                        if (l.level() != Level.INFO) line.color(0xFF000000 | NoticeBoard.color(l.level()));
                    });
                }
            });
        });
    }
}
