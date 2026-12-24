package com.gaodynasty.gdynworld.api.ui;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * 缩略图网格：上面搜索和大小滑块，下面一格一格的卡片，只建看得见的行，几万个也不卡。
 * 存成界面的字段，大小、搜索、选中都记在里面。
 */
public final class AssetGrid<T> {
    public final UiState<Object> selected = new UiState<>(null);
    public final UiState<String> search = new UiState<>("");
    /** 一格至少多宽。 */
    public final UiState<Double> size = new UiState<>(72.0);
    private final UiState<Integer> columns = new UiState<>(4);
    private final Function<T, Object> key;
    private final Function<T, String> name;
    private final BiConsumer<T, Paint> thumb;
    private @Nullable Runnable onOpen;

    /** {@code thumb} 画一张缩略图，画笔的大小就是那张图的大小。 */
    public AssetGrid(Function<T, Object> key, Function<T, String> name, BiConsumer<T, Paint> thumb) {
        this.key = key;
        this.name = name;
        this.thumb = thumb;
    }

    /** 双击一格时做什么，先会选中它。 */
    public AssetGrid<T> onOpen(Runnable r) {
        onOpen = r;
        return this;
    }

    public void build(Build ui, List<T> items) {
        ui.row().gap(8).center().widthPercent(100).build(() -> {
            ui.textField(search).grow().placeholder(net.minecraft.network.chat.Component.translatable("ui.gdynworld.widget.search"));
            ui.slider(size, 40, 160, 4).width(80);
        });
        String find = search.get();
        var shown = find.isBlank() ? items : items.stream().filter(i -> UiCommand.fuzzyScore(find, name.apply(i)) > 0).toList();
        int n = Math.max(1, columns.get());
        var rows = new ArrayList<List<T>>();
        for (int i = 0; i < shown.size(); i += n) rows.add(shown.subList(i, Math.min(shown.size(), i + n)));
        if (rows.isEmpty()) {
            ui.emptyState("search", net.minecraft.network.chat.Component.translatable("ui.gdynworld.widget.nothing").getString(), "", null, "").grow().widthPercent(100);
            return;
        }
        double min = size.get();
        ui.list(rows, r -> key.apply(r.getFirst()), (int) (min * 0.85) + 26, r -> {
            Object now = selected.get();
            ui.row().gap(6).widthPercent(100).heightPercent(100).padding(0, 3).build(() -> {
                for (int i = 0; i < n; i++) {
                    if (i >= r.size()) {   // 最后一行补空位，不然会被拉宽
                        ui.box().grow().style(s -> s.basis(Style.Length.px(0)));
                        continue;
                    }
                    T item = r.get(i);
                    Object k = key.apply(item);
                    ui.canvas(p -> card(p, item, Objects.equals(k, now))).key(k).grow().heightPercent(100).style(s -> s.basis(Style.Length.px(0))).cursor(Cursor.HAND)
                            .onClick(() -> selected.set(k)).onDoubleClick(() -> { if (onOpen != null) onOpen.run(); });
                }
            });
        }).widthPercent(100).grow().onSize((w, h) -> columns.set(Math.max(1, (int) ((w - 6) / (size.peek() + 6)))));
    }

    private void card(Paint p, T item, boolean on) {
        boolean over = !Float.isNaN(p.mx);
        p.box(0, 0, p.w, p.h, 7, p.color(over ? "--surface-hover" : "--surface-raised"));
        float side = Math.min(p.w - 10, p.h - 26), x = (p.w - side) / 2;
        p.gui().pose().pushPose();
        p.gui().pose().translate(x, 5, 0);
        var inner = new Paint(p.gui(), p.theme, side, side, p.mx - x, p.my - 5, p.seconds, 1f, p.pressed, p.focused);
        thumb.accept(item, inner);
        inner.flush();
        p.gui().pose().popPose();
        String s = name.apply(item);
        p.centered(Paint.plain(s), p.w / 2, p.h - 18, p.w - 8, 11, on ? p.text() : p.muted());
        p.frame(0, 0, p.w, p.h, 7, on ? 1.6f : 1, p.color(on ? "--accent" : "--line"));
        if (Paint.width(s, 11) > p.w - 8) p.tip(Paint.plain(s));
    }
}
