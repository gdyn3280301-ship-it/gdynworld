package com.gaodynasty.gdynworld.internal.client.uikit.debug;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;

import java.util.ArrayList;
import java.util.List;

/**
 * 控件陈列室（{@code /lordera_client ui gallery}）：
 * 一页展示全部第一档控件、各种交互状态、五档字号、省略号自动提示与 1 万行虚拟滚动列表。
 */
public final class UiGalleryView extends View {
    private static final List<String> TABS = List.of("controls", "inputs", "list", "typography", "markup");
    private static final List<String> QUALITY = List.of("Low", "Medium", "High");
    private static final List<String> TEN_THOUSAND = build10k();

    private final UiState<String> tab = state("controls");
    private final UiState<Boolean> toggleOn = state(true);
    private final UiState<Boolean> checked = state(true);
    private final UiState<String> radioVal = state("A");
    private final UiState<Double> sliderVal = state(42.0);
    private final UiState<Double> numberVal = state(64.0);
    private final UiState<String> search = state("");
    private final UiState<String> notes = state("Line 1\nLine 2");
    private final UiState<String> quality = state("High");
    private final UiState<Boolean> advancedOpen = state(true);
    private final UiState<Integer> clicks = state(0);

    private static List<String> build10k() {
        List<String> list = new ArrayList<>(10_000);
        for (int i = 0; i < 10_000; i++) {
            list.add("Row #" + (i + 1) + " — Virtualized Item");
        }
        return list;
    }

    @Override
    protected void build(Build ui) {
        ui.window(tr("ui.gdynworld.gallery.title")).width(460).height(340).build(() -> {
            // Header bar with tabs
            ui.row().gap(8).center().build(() -> {
                ui.tabs(tab, TABS, id -> tr("ui.gdynworld.gallery.tab." + id).getString()).grow();
            });
            ui.divider();

            // Active tab content
            ui.column().grow().gap(8).build(() -> {
                String active = tab.get();
                switch (active) {
                    case "controls" -> buildControlsTab(ui);
                    case "inputs" -> buildInputsTab(ui);
                    case "list" -> buildListTab(ui);
                    case "typography" -> buildTypographyTab(ui);
                    case "markup" -> buildMarkupTab(ui);
                    default -> buildControlsTab(ui);
                }
            });
        });
    }

    private void buildControlsTab(Build ui) {
        ui.row().gap(8).center().build(() -> {
            ui.button(tr("ui.gdynworld.gallery.primary_btn"), () -> clicks.update(c -> c + 1)).primary();
            ui.button(tr("ui.gdynworld.gallery.normal_btn"), () -> clicks.update(c -> c + 1));
            ui.button(tr("ui.gdynworld.gallery.disabled_btn"), () -> {}).enabled(false);
            ui.button(tr("ui.gdynworld.gallery.toast_btn"), () ->
                    Ui.toast(tr("ui.gdynworld.gallery.toast_msg"), Ui.ToastKind.GOOD));
            ui.badge("×" + clicks.get()).accent();
        });

        ui.row().gap(12).center().build(() -> {
            ui.toggle(toggleOn);
            ui.text(tr("ui.gdynworld.gallery.toggle_label"));
            ui.checkbox(checked, tr("ui.gdynworld.gallery.check_label"));
        });

        ui.row().gap(12).center().build(() -> {
            ui.radio(radioVal, "A", tr("ui.gdynworld.gallery.radio_a"));
            ui.radio(radioVal, "B", tr("ui.gdynworld.gallery.radio_b"));
            ui.segmented(quality, QUALITY, s -> s);
        });

        ui.row().gap(8).center().build(() -> {
            ui.badge("OK").good();
            ui.badge("WARN").warn();
            ui.badge("ERR").bad();
            ui.progress(sliderVal.get() / 100.0).grow();
            ui.progress(-1.0).width(64);
        });

        ui.collapsible(tr("ui.gdynworld.gallery.collapsible"), advancedOpen).build(() -> {
            ui.row().gap(8).center().build(() -> {
                ui.skeleton(100, 14);
                ui.skeleton(60, 14);
            });
        });
    }

    private void buildInputsTab(Build ui) {
        ui.textField(search).placeholder(tr("ui.gdynworld.gallery.search_hint")).widthPercent(100);
        ui.row().gap(8).center().build(() -> {
            ui.slider(sliderVal, 0, 100, 1).grow();
            ui.numberField(numberVal, 0, 1000, 1).width(80)
                    .tooltip(tr("ui.gdynworld.gallery.number_hint"));
            ui.dropdown(quality, QUALITY, s -> s).width(96);
        });
        ui.textField(search).error(tr("ui.gdynworld.gallery.error_msg")).widthPercent(100);
        ui.textArea(notes).placeholder(tr("ui.gdynworld.gallery.textarea_hint")).widthPercent(100).height(76);
    }

    private void buildListTab(Build ui) {
        ui.list(TEN_THOUSAND, s -> s, 22, item -> {
            ui.row().gap(6).center().padding(6, 2).build(() -> {
                ui.icon("file").muted();
                ui.text(item).grow().ellipsis();
            });
        }).widthPercent(100).grow();
    }

    private final UiState<java.util.Set<Object>> open = state(java.util.Set.of("army", "camp"));
    private final UiState<Object> picked = state("camp");

    private void buildMarkupTab(Build ui) {
        ui.row().widthPercent(100).grow().gap(8).build(() -> {
            ui.scroll().grow().heightPercent(100).gap(6).onTag(t -> {
                if (!t.value().equals("gallery")) return false;
                clicks.update(c -> c + 1);
                return true;
            }).build(() -> {
                for (int i = 1; i <= 6; i++) ui.text(tr("ui.gdynworld.gallery.markup." + i)).widthPercent(100);
                ui.row().build(() -> ui.badge("×" + clicks.get()).accent());
            });
            ui.column().width(150).heightPercent(100).build(() -> ui.tree(List.of("army", "town"), k -> k, k -> tr("ui.gdynworld.gallery.tree." + k).getString(), k -> switch (k) {
                case "army" -> List.of("camp", "archers");
                case "camp" -> List.of("guard", "scout");
                case "town" -> List.of("smith");
                default -> List.of();
            }, open, picked));
        });
    }

    private void buildTypographyTab(Build ui) {
        ui.row().gap(12).center().build(() -> {
            ui.text(tr("ui.gdynworld.gallery.s11")).fontSize(11);
            ui.text(tr("ui.gdynworld.gallery.s12")).fontSize(12);
            ui.text(tr("ui.gdynworld.gallery.s13")).fontSize(13);
            ui.text(tr("ui.gdynworld.gallery.s16")).fontSize(16);
            ui.text(tr("ui.gdynworld.gallery.s20")).fontSize(20);
        });
        ui.text(tr("ui.gdynworld.gallery.long_text")).width(260).ellipsis();
        ui.emptyState("search",
                tr("ui.gdynworld.gallery.empty_title").getString(),
                tr("ui.gdynworld.gallery.empty_hint").getString(),
                () -> search.set(""),
                tr("ui.gdynworld.gallery.empty_action").getString());
    }
}
