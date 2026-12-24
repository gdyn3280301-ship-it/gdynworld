package com.gaodynasty.gdynworld.internal.client.uikit.debug;

import com.gaodynasty.gdynworld.api.ui.AssetGrid;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Curve;
import com.gaodynasty.gdynworld.api.ui.Gradient;
import com.gaodynasty.gdynworld.api.ui.KeyChord;
import com.gaodynasty.gdynworld.api.ui.Paint;
import com.gaodynasty.gdynworld.api.ui.Range;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.api.ui.Widgets;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** 组合控件陈列室（{@code /lordera_client ui widgets}），也是 {@link Widgets} 每个控件怎么用的例子。 */
public final class WidgetGalleryView extends View {
    private static final List<String> TABS = List.of("values", "color", "data", "entry", "assets");

    private static final List<Item> ALL = BuiltInRegistries.ITEM.stream().filter(i -> i != net.minecraft.world.item.Items.AIR).toList();

    private final UiState<String> tab = state("values");
    private final UiState<Range> level = state(new Range(12, 48));
    private final UiState<Double> count = state(8.0), degrees = state(45.0), padX = state(0.3), padY = state(-0.4);
    private final UiState<Double> x = state(1.0), y = state(2.0), z = state(0.5);
    private final UiState<Boolean> locked = state(false), drawer = state(false), listening = state(false);
    private final UiState<Float> yaw = state(35f), pitch = state(25f), split = state(0.5f);
    private final UiState<Integer> color = state(0xFF4FA3E0), step = state(1);
    private final UiState<List<Integer>> saved = state(List.of(0xFFE5686A, 0xFF5FBF8A, 0x806C9EF8));
    private final UiState<Gradient> gradient = state(Gradient.fire());
    private final UiState<Curve> curve = state(Curve.easeOut());
    private final UiState<List<String>> tags = state(List.of("fire", "melee"));
    private final UiState<String> draft = state(""), biome = state("plains");
    private final UiState<KeyChord> key = state(new KeyChord(71, 0));
    private final UiState<Widgets.Frame> zoom = state(null);
    private final AssetGrid<Item> items = new AssetGrid<>(i -> i, i -> i.getDescription().getString(), WidgetGalleryView::item);
    private final Widgets.Frame tick = new Widgets.Frame("server tick", 38.2, List.of(
            new Widgets.Frame("entities", 21, List.of(new Widgets.Frame("pathfinding", 9.4, List.of()), new Widgets.Frame("behavior", 6.1, List.of()), new Widgets.Frame("push", 3, List.of()))),
            new Widgets.Frame("physics", 9.5, List.of(new Widgets.Frame("solve", 6.2, List.of()), new Widgets.Frame("broad", 1.8, List.of()))),
            new Widgets.Frame("chunks", 5, List.of())));

    private static void item(Item i, Paint p) {
        var g = p.gui();
        float s = p.w / 16;
        g.pose().pushPose();
        g.pose().scale(s, s, 1);
        g.renderItem(new ItemStack(i), 0, 0);
        g.pose().popPose();
    }

    private String label(String k, Object... args) { return tr("ui.gdynworld.widgets." + k, args).getString(); }

    @Override
    protected void build(Build ui) {
        ui.window(label("title")).width(520).height(340).build(() -> {
            ui.row().gap(8).center().build(() -> {
                ui.tabs(tab, TABS, k -> label("tab." + k)).grow();
            });
            ui.divider();
            if (tab.get().equals("assets")) ui.column().key("assets").grow().widthPercent(100).gap(8).build(() -> items.build(ui, ALL));
            else ui.scroll().key(tab.get()).grow().widthPercent(100).gap(10).build(() -> {
                switch (tab.get()) {
                    case "color" -> colors(ui);
                    case "data" -> data(ui);
                    case "entry" -> entry(ui);
                    default -> values(ui);
                }
            });
            Widgets.drawer(ui, drawer, label("drawer"), 200, () -> {
                ui.text(label("drawer_text")).widthPercent(100);
                Widgets.stepper(ui, count, 0, 64, 1);
            });
        });
    }

    private void values(Build ui) {
        ui.row().gap(12).center().widthPercent(100).build(() -> {
            ui.text(label("level", Widgets.number(level.get().low()), Widgets.number(level.get().high()))).width(110);
            Widgets.rangeSlider(ui, level, 0, 100, 1).grow();
            Widgets.stepper(ui, count, 0, 64, 1);
        });
        Widgets.vec3(ui, x, y, z, -100, 100, 0.1, locked).widthPercent(100);
        ui.row().gap(12).center().build(() -> {
            Widgets.xyPad(ui, padX, padY, -1, 1, -1, 1);
            Widgets.dial(ui, degrees);
            Widgets.gizmo(ui, yaw, pitch);
            Widgets.gauge(ui, "TPS", "ms/t", 38.2, 0, 60, 40, 50);
            Widgets.gauge(ui, label("load"), "%", 91, 0, 100, 60, 85);
        });
    }

    private void colors(Build ui) {
        ui.row().gap(16).widthPercent(100).build(() -> {
            Widgets.colorWheel(ui, color, saved);
            ui.column().grow().gap(8).build(() -> {
                ui.gradientEditor(gradient).widthPercent(100).height(70);
                Widgets.gradientPresets(ui, gradient).widthPercent(100);
                ui.curveEditor(curve).widthPercent(100).height(90);
                Widgets.curvePresets(ui, curve).widthPercent(100);
            });
        });
    }

    private void data(Build ui) {
        float[] a = new float[60], b = new float[60];
        for (int i = 0; i < 60; i++) {
            a[i] = 24 + (float) Math.sin(i * 0.3) * 8 + (i % 13 == 0 ? 14 : 0);
            b[i] = 14 + (float) Math.cos(i * 0.21) * 5;
        }
        ui.row().gap(12).widthPercent(100).build(() -> {
            Widgets.plot(ui, label("plot"), 0, 60, new Widgets.Series("server", a, Widgets.tint(0)), new Widgets.Series("physics", b, Widgets.tint(2))).grow().height(120);
            Widgets.radar(ui, List.of(label("axis.str"), label("axis.agi"), label("axis.int"), label("axis.vit"), label("axis.lck")),
                    new Widgets.Series("a", new float[]{0.9f, 0.5f, 0.4f, 0.8f, 0.3f}, Widgets.tint(0)), new Widgets.Series("b", new float[]{0.4f, 0.8f, 0.9f, 0.4f, 0.6f}, Widgets.tint(3)));
        });
        Widgets.flame(ui, tick, zoom, "ms");
        Widgets.stackedBar(ui, new Widgets.Part("GLB", 212, Widgets.tint(0)), new Widgets.Part("PNG", 96, Widgets.tint(1)), new Widgets.Part("Shader", 24, Widgets.tint(2)), new Widgets.Part("Buffer", 61, Widgets.tint(4))).widthPercent(100);
        float[] heat = new float[24 * 6];
        for (int i = 0; i < heat.length; i++) heat[i] = (float) Math.max(0, 1 - Math.hypot(i % 24 - 9, i / 24 - 2) / 7);
        Widgets.heatmap(ui, 24, heat, 0xFF22304A, 0xFFF0803C, i -> i % 24 + ", " + i / 24 + "  " + Widgets.number(heat[i])).widthPercent(100).height(66);
    }

    private void entry(Build ui) {
        Widgets.breadcrumb(ui, List.of("packs", "local", "server_scripts", "Fireball.java"), i -> Ui.toast(label("went", i), Ui.ToastKind.INFO));
        Widgets.steps(ui, List.of(label("step.model"), label("step.skill"), label("step.stats"), label("step.done")), step.get(), step::set);
        Widgets.tags(ui, tags, draft, List.of("fire", "ice", "melee", "ranged", "summon", "projectile", "heal")).widthPercent(100);
        ui.row().gap(12).center().build(() -> {
            Widgets.keybind(ui, key, listening);
            ui.dropdown(biome, List.of("plains", "desert", "jungle", "taiga", "savanna", "badlands", "ocean", "snowy_plains", "swamp", "cherry_grove", "meadow", "beach"), s -> tr("biome.minecraft." + s).getString()).width(110);
            ui.button(label("open_drawer"), () -> drawer.set(true));
            ui.button(label("delete"), () -> {
                var before = tags.peek();
                tags.set(List.of());
                Ui.toast(label("deleted"), Ui.ToastKind.WARN, label("undo"), () -> tags.set(before));
            });
        });
        ui.row().gap(12).widthPercent(100).build(() -> {
            Widgets.compare(ui, split, p -> scene(p, 0xFF55606E, 0xFF2C333C), p -> scene(p, 0xFFF0A860, 0xFF5A3A78)).grow().height(80);
            Widgets.flipbook(ui, ResourceLocation.withDefaultNamespace("textures/block/fire_0.png"), 1, 32, 32, 16);
        });
    }

    private static void scene(Paint p, int top, int bottom) {
        p.shade(0, 0, p.w, p.h, top, top, bottom, bottom).dot(p.w * 0.7f, p.h * 0.35f, 12, Paint.fade(0xFFFFFFFF, 0.8f));
        p.triangle(0, p.h, 0xFF1A1E26, p.w * 0.3f, p.h * 0.4f, 0xFF1A1E26, p.w * 0.6f, p.h, 0xFF1A1E26).triangle(p.w * 0.4f, p.h, 0xFF12151B, p.w * 0.75f, p.h * 0.55f, 0xFF12151B, p.w, p.h, 0xFF12151B);
    }
}
