package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.pack.PackDiff;
import com.gaodynasty.lordera.creation.sync.OpSyncDesk;
import com.gaodynasty.lordera.creation.sync.OpSyncDesk.Change;
import com.gaodynasty.lordera.creation.sync.OpSyncDesk.Item;
import com.gaodynasty.lordera.creation.sync.OpSyncDesk.Place;
import com.gaodynasty.lordera.creation.sync.OpSyncDesk.Snapshot;
import com.gaodynasty.lordera.creation.sync.OpSyncDesk.Version;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/** 总界面里的「文件与同步」：两边的文件树、哪里不同、勾选推送和拉取、历史和回滚。会改东西的都先问一句。 */
final class FilesView extends View {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private static final List<String> TABS = List.of("changes", "here", "there");
    private static final int NAMED = 8;

    private record Ask(String text, List<String> names, String yes, Runnable run) {}

    /** 目录树的一格。{@code item} 是 null 就是文件夹。 */
    private record Node(String path, String name, @Nullable Item item, List<Node> children) {}

    /** 右边在看什么。{@code lines} 是 null 表示不是文字。 */
    private record Shown(Item item, @Nullable List<TextDiff.Line> lines, String note) {}

    private final UiState<Place> place = state(Place.WORK);
    private final UiState<String> tab = state("changes");
    private final UiState<String> search = state("");
    private final UiState<Integer> rev = state(0);
    private final UiState<Integer> status = state(0);
    private final UiState<Object> picked = state(null);
    private final UiState<Set<Object>> hereOpen = state(Set.of()), thereOpen = state(Set.of());
    private final UiState<Ask> asking = state(null);
    private final UiState<Shown> shown = state(null);
    private final Map<String, UiState<Boolean>> ticks = new HashMap<>();

    private @Nullable Snapshot snapshot;
    private List<Node> here = List.of(), there = List.of();
    private @Nullable List<Version> versions;
    /** 两边各有哪些包、版本和依赖差在哪。 */
    private List<Component> packs = List.of();
    private boolean loading, stale = true, gone;
    private @Nullable Item waiting;
    private String waitingTab = "";
    private Object lastPick;
    private Place lastPlace = Place.WORK;
    private String lastTab = "changes";
    private int logged;
    private float progress;
    private int request;

    private static Component t(String key, Object... args) { return Component.translatable("gui.lordera_creation.files." + key, args); }

    @Override
    protected void onMount() {
        logged = OpSyncDesk.logged();
        PackDiff.viewer(lines -> {
            packs = lines;
            rev.update(v -> v + 1);
        });
    }

    @Override
    protected void onUnmount() {
        gone = true;
        PackDiff.viewer(null);
    }

    @Override
    protected void onTick() {
        if (place.peek() != lastPlace) {
            lastPlace = place.peek();
            snapshot = null;
            ticks.clear();
            picked.set(null);
            shown.set(null);
            stale = true;
        }
        if (!tab.peek().equals(lastTab)) {
            lastTab = tab.peek();
            if (lastTab.equals("history")) versions = null;
            if (lastTab.equals("packs")) comparePacks();
            if (picked.peek() instanceof String id) look(id);
        }
        boolean free = !OpSyncDesk.busy();
        if (stale && free && !loading && OpSyncDesk.online()) refresh();
        else if (waiting != null && free) load(waiting);
        else if (lastTab.equals("history") && versions == null && free && !loading && OpSyncDesk.operator()) pastVersions();
        if (picked.peek() != lastPick) {
            lastPick = picked.peek();
            if (lastPick instanceof String id) look(id);
        }
        float now = OpSyncDesk.progress();
        if (logged != OpSyncDesk.logged() || now != progress) {
            logged = OpSyncDesk.logged();
            progress = now;
            status.update(v -> v + 1);
        }
    }

    // ---- 取数据 ----

    private void refresh() {
        stale = false;
        loading = true;
        Place at = place.peek();
        rev.update(v -> v + 1);
        OpSyncDesk.refresh(at).thenAccept(s -> {
            loading = false;
            if (gone || at != place.peek()) return;
            if (s != null) {
                snapshot = s;
                here = tree(s.items(), i -> i.here() != null);
                there = tree(s.items(), i -> i.there() != null);
                ticks.keySet().retainAll(s.items().stream().filter(i -> i.change() != Change.SAME).map(Item::id).toList());
                if (picked.peek() instanceof String id) look(id);
            }
            rev.update(v -> v + 1);
        });
    }

    private void comparePacks() {
        packs = List.of();
        var player = Minecraft.getInstance().player;
        if (player != null) player.connection.sendCommand("lordera packs diff");
    }

    private void pastVersions() {
        loading = true;
        OpSyncDesk.history().thenAccept(list -> {
            loading = false;
            versions = list == null ? List.of() : list;
            if (!gone) rev.update(v -> v + 1);
        });
    }

    private @Nullable Item item(Object id) {
        if (snapshot == null) return null;
        for (Item i : snapshot.items()) if (i.id().equals(id)) return i;
        return null;
    }

    private void look(String id) {
        Item i = item(id);
        if (i == null) {
            shown.set(null);
            return;
        }
        waiting = i;
        waitingTab = lastTab;
    }

    private void load(Item i) {
        waiting = null;
        Snapshot at = snapshot;
        if (at == null) return;
        String view = waitingTab;
        int mine = ++request;
        boolean both = view.equals("changes") && i.change() != Change.SAME, server = view.equals("there");
        int size = Math.max(both || !server ? i.hereSize() : 0, both || server ? i.thereSize() : 0);
        if (size > 1 << 20) {
            shown.set(new Shown(i, null, t("binary", kb(i.hereSize()), kb(i.thereSize())).getString()));
            return;
        }
        // 两边一样就只读本机，不用问服务端
        boolean same = i.change() == Change.SAME;
        var a = both || !server || same ? OpSyncDesk.local(at, i) : CompletableFuture.<byte[]>completedFuture(null);
        var b = both || server && !same ? OpSyncDesk.remote(at, i) : CompletableFuture.<byte[]>completedFuture(null);
        a.thenCombine(b, (mineBytes, theirs) -> {
            if (gone || mine != request) return null;
            boolean lost = (both || !server || same) && i.here() != null && mineBytes == null || (both || server && !same) && i.there() != null && theirs == null;
            if (lost) {
                shown.set(new Shown(i, null, t("unreadable").getString()));
                return null;
            }
            String x = TextDiff.text(mineBytes), y = TextDiff.text(theirs);
            if (mineBytes != null && x == null || theirs != null && y == null)
                shown.set(new Shown(i, null, t("binary", kb(i.hereSize()), kb(i.thereSize())).getString()));
            else shown.set(new Shown(i, both ? TextDiff.compare(y, x) : TextDiff.plain(server && !same ? y : x), both ? t("legend").getString() : ""));
            return null;
        });
    }

    private static String kb(int bytes) { return String.format(Locale.ROOT, "%.1f", bytes / 1024f); }

    private static List<Node> tree(List<Item> items, Predicate<Item> want) {
        var root = new Node("", "", null, new ArrayList<>());
        var folders = new TreeMap<String, Node>();
        for (Item i : items) {
            if (!want.test(i)) continue;
            Node at = root;
            String[] parts = i.path().split("/");
            var path = new StringBuilder();
            for (int k = 0; k < parts.length - 1; k++) {
                path.append(parts[k]).append('/');
                Node parent = at;
                String name = parts[k];
                at = folders.computeIfAbsent(path.toString(), p -> {
                    var n = new Node(p, name, null, new ArrayList<>());
                    parent.children().add(n);
                    return n;
                });
            }
            at.children().add(new Node(i.id(), parts[parts.length - 1], i, List.of()));
        }
        return root.children();
    }

    // ---- 动手 ----

    private UiState<Boolean> tick(Item i) { return ticks.computeIfAbsent(i.id(), k -> new UiState<>(false)); }

    private List<Item> visible() {
        if (snapshot == null) return List.of();
        String find = search.get().strip().toLowerCase(Locale.ROOT);
        return snapshot.items().stream().filter(i -> i.change() != Change.SAME && (find.isEmpty() || i.path().toLowerCase(Locale.ROOT).contains(find))).toList();
    }

    /** 勾了的里面能这么做的。 */
    private List<Item> ticked(Predicate<Item> can) {
        if (snapshot == null) return List.of();
        return snapshot.items().stream().filter(i -> i.change() != Change.SAME && Boolean.TRUE.equals(tick(i).get()) && can.test(i)).toList();
    }

    private static List<String> names(List<Item> items) { return items.stream().map(Item::path).toList(); }

    private void ask(String what, List<Item> items, Component text, Runnable run) {
        asking.set(new Ask(text.getString(), names(items), t(what).getString(), run));
    }

    private void run(CompletableFuture<Boolean> work) {
        work.thenAccept(ok -> {
            if (gone) return;
            if (ok) ticks.values().forEach(s -> s.set(false));
            Ui.toast(t(ok ? "done" : "failed"), ok ? Ui.ToastKind.GOOD : Ui.ToastKind.BAD);
            versions = null;
            stale = true;
        });
    }

    private void push(List<Item> items) {
        Snapshot at = snapshot;
        long clash = items.stream().filter(i -> i.change() == Change.CONFLICT).count();
        ask("push", items, clash > 0 ? t("ask.push_conflict", items.size(), clash) : t("ask.push", items.size()), () -> run(OpSyncDesk.push(at, items)));
    }

    private void pull(List<Item> items) {
        Snapshot at = snapshot;
        long lost = items.stream().filter(i -> i.here() != null && i.change() != Change.REMOTE).count();
        ask("pull", items, lost > 0 ? t("ask.pull_over", items.size(), lost) : t("ask.pull", items.size()), () -> run(OpSyncDesk.pull(at, items)));
    }

    private void delete(List<Item> items) {
        Snapshot at = snapshot;
        ask("delete", items, t("ask.delete", items.size()), () -> run(OpSyncDesk.push(at, items)));
    }

    private void rollback(Version v) {
        asking.set(new Ask(t("ask.rollback", v.revision(), v.author(), when(v)).getString(), List.of(), t("rollback").getString(),
                () -> run(OpSyncDesk.rollback(v.revision()))));
    }

    // ---- 画 ----

    @Override
    protected void build(Build ui) {
        ui.stack().widthPercent(100).grow().build(() -> {
            ui.column().widthPercent(100).heightPercent(100).gap(6).build(() -> {
                if (!OpSyncDesk.online()) {
                    ui.emptyState("folder", t("offline").getString(), "", null, null);
                    return;
                }
                top(ui);
                ui.row().widthPercent(100).grow().gap(8).style(s -> s.alignItems(Style.Align.STRETCH)).build(() -> {
                    ui.column().width(300).gap(6).style(s -> s.shrink(0f)).build(() -> left(ui));
                    ui.column().grow().gap(4).build(() -> content(ui));
                });
                bottom(ui);
            });
            Ask a = asking.get();
            if (a != null) confirm(ui, a);
        });
    }

    private void top(Build ui) {
        ui.row().widthPercent(100).gap(6).center().build(() -> {
            rev.get();
            // 单人世界的服务端用的就是本机的脚本包，没得比
            if (!OpSyncDesk.singleplayer()) ui.segmented(place, List.of(Place.values()), p -> t(p == Place.WORK ? "work" : "packs").getString())
                    .tooltip(t(place.get() == Place.WORK ? "work.hint" : "packs.hint"));
            ui.button(t("refresh"), () -> {
                stale = true;
                versions = null;
                if (lastTab.equals("packs")) comparePacks();
            }).enabled(!loading);
            ui.button(t("folder"), () -> OpSyncDesk.openFolder(place.peek()));
            ui.spacer();
            if (loading) ui.text(t("loading")).muted().fontSize(11);
            else if (snapshot != null) ui.text(snapshot.base() < 0 ? t("revision", snapshot.revision()) : t("revisions", snapshot.revision(), snapshot.base())).muted().fontSize(11);
        });
    }

    private void left(Build ui) {
        rev.get();
        ui.tabs(tab, tabs(), id -> t("tab." + id).getString()).widthPercent(100);
        switch (tab.get()) {
            case "here" -> files(ui, here, hereOpen);
            case "there" -> files(ui, there, thereOpen);
            case "history" -> versions(ui);
            case "packs" -> ui.scroll().widthPercent(100).grow().gap(4).build(() -> {
                if (packs.isEmpty()) ui.text(t("loading")).muted();
                for (Component line : packs) ui.text(line).plain().fontSize(11).widthPercent(100);
            });
            default -> changes(ui);
        }
    }

    private static List<String> tabs() {
        var out = new ArrayList<>(TABS);
        if (OpSyncDesk.operator()) out.add("history");
        if (!OpSyncDesk.singleplayer()) out.add("packs");   // 单人世界两边是同一个目录
        return out;
    }

    private void files(Build ui, List<Node> roots, UiState<Set<Object>> open) {
        if (roots.isEmpty()) ui.text(t(snapshot == null ? loading || stale ? "loading" : "unavailable" : "empty")).muted();
        else ui.tree(roots, Node::path, n -> n.item() != null && n.item().change() != Change.SAME ? n.name() + "  •" : n.name(), Node::children, open, picked);
    }

    private void changes(Build ui) {
        ui.textField(search).placeholder(t("search")).widthPercent(100);
        List<Item> items = visible();
        if (items.isEmpty()) {
            ui.text(t(snapshot == null ? loading || stale ? "loading" : "unavailable" : "same")).muted();
            ui.spacer();
        } else {
            ui.row().widthPercent(100).gap(6).center().build(() -> {
                boolean all = items.stream().allMatch(i -> tick(i).get());
                ui.button(t(all ? "none" : "all"), () -> items.forEach(i -> tick(i).set(!all))).height(20);
                ui.spacer();
                ui.text(t("count", items.size())).muted().fontSize(11);
            });
            ui.list(items, Item::id, 24, i -> {
                var row = ui.row().cls("tree-row").widthPercent(100).height(24).gap(4).center().tooltip(i.path()).onClick(() -> picked.set(i.id()));
                if (i.id().equals(picked.get())) row.cls("selected");
                row.build(() -> {
                    ui.checkbox(tick(i), "").width(18);
                    ui.column().grow().build(() -> {
                        int cut = i.path().lastIndexOf('/');
                        ui.text(i.path().substring(cut + 1)).plain().fontSize(11).ellipsis().widthPercent(100);
                        ui.text(i.path().substring(0, Math.max(0, cut))).plain().muted().fontSize(8).ellipsis().widthPercent(100);
                    });
                    var badge = ui.badge(t("change." + i.change().name().toLowerCase(Locale.ROOT)));
                    switch (i.change()) {
                        case CONFLICT -> badge.bad();
                        case REMOTE, REMOTE_ONLY -> badge.warn();
                        case ADDED, MODIFIED -> badge.good();
                        default -> { }
                    }
                });
            }).widthPercent(100).grow();
        }
        ui.row().widthPercent(100).gap(4).wrap().build(() -> {
            status.get();
            boolean free = !OpSyncDesk.busy() && !loading;
            var push = ticked(Item::canPush);
            var pull = ticked(Item::canPull);
            var delete = ticked(Item::canDelete);
            ui.button(t("push_n", push.size()), () -> push(push)).primary().enabled(free && !push.isEmpty());
            ui.button(t("pull_n", pull.size()), () -> pull(pull)).enabled(free && !pull.isEmpty());
            if (!delete.isEmpty()) ui.button(t("delete_n", delete.size()), () -> delete(delete)).bad().enabled(free);
        });
    }

    private static String when(Version v) { return TIME.format(Instant.ofEpochMilli(v.millis()).atZone(ZoneId.systemDefault())); }

    private void versions(Build ui) {
        if (versions == null || versions.isEmpty()) {
            ui.text(t(versions == null ? "loading" : "no_history")).muted();
            return;
        }
        int top = versions.getFirst().revision();
        ui.scroll().widthPercent(100).grow().gap(3).build(() -> {
            for (Version v : versions) ui.row().key(v.revision()).widthPercent(100).gap(6).center().padding(6, 3).build(() -> {
                ui.column().grow().build(() -> {
                    ui.text("#" + v.revision() + "  " + v.author()).plain().fontSize(12).ellipsis().widthPercent(100);
                    ui.text(t(v.rollback() ? "version_rollback" : "version_push", when(v), v.files())).muted().fontSize(10);
                });
                if (v.revision() != top) ui.button(t("rollback"), () -> rollback(v)).height(20).enabled(!OpSyncDesk.busy());
            });
        });
    }

    private void content(Build ui) {
        Shown s = shown.get();
        if (s == null) {
            ui.text(t("pick")).muted();
            return;
        }
        ui.row().widthPercent(100).gap(8).center().build(() -> {
            ui.text(s.item().path()).plain().fontSize(12).grow().ellipsis();
            if (!s.note().isEmpty() && s.lines() != null) ui.text(s.note()).muted().fontSize(10);
        });
        if (s.lines() == null) ui.text(s.note()).muted().widthPercent(100);
        else if (s.lines().isEmpty()) ui.text(t("blank")).muted();
        else ui.column().key(s.item().id()).widthPercent(100).grow().build(() -> TextDiff.show(ui, s.lines()));
    }

    private void bottom(Build ui) {
        ui.row().widthPercent(100).height(18).gap(8).center().build(() -> {
            status.get();
            var lines = OpSyncDesk.lines();
            if (progress >= 0) ui.progress(progress).width(90);
            if (!lines.isEmpty()) {
                String text = lines.getLast().getString();
                ui.text(text).plain().muted().fontSize(11).grow().ellipsis().tooltip(String.join("\n", lines.subList(Math.max(0, lines.size() - 12), lines.size()).stream().map(Component::getString).toList()));
                ui.button(t("copy"), () -> Minecraft.getInstance().keyboardHandler.setClipboard(String.join("\n", lines.stream().map(Component::getString).toList()))).height(18);
            }
        });
    }

    private void confirm(Build ui, Ask a) {
        ui.column().widthPercent(100).heightPercent(100).center().style(s -> s.justifyContent(Style.Justify.CENTER).background(0x80000000)).onClick(() -> {}).build(() ->
                ui.dialog(t("sure")).width(380).build(() -> {
                    ui.text(a.text()).plain().widthPercent(100);
                    if (!a.names().isEmpty()) ui.column().widthPercent(100).gap(1).build(() -> {
                        for (String n : a.names().subList(0, Math.min(NAMED, a.names().size()))) ui.text(n).plain().muted().fontSize(10).ellipsis().widthPercent(100);
                        if (a.names().size() > NAMED) ui.text(t("more", a.names().size() - NAMED)).muted().fontSize(10);
                    });
                    ui.row().widthPercent(100).gap(6).build(() -> {
                        ui.spacer();
                        ui.button(t("cancel"), () -> asking.set(null));
                        ui.button(a.yes(), () -> {
                            asking.set(null);
                            a.run().run();
                        }).primary();
                    });
                }));
    }
}
