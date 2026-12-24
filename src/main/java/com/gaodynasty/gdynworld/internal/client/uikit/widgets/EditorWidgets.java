package com.gaodynasty.gdynworld.internal.client.uikit.widgets;

import org.lwjgl.glfw.GLFW;
import org.jetbrains.annotations.Nullable;
import com.gaodynasty.gdynworld.api.ui.UiEvent;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.EditHistory;
import com.gaodynasty.gdynworld.api.ui.Field;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.UiState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * 编辑器核心复合控件：层级树（Tree）、可排序表格（Table）、属性面板（Inspector）。
 * 全部由基础保留节点组合而成，天然共享布局、主题、焦点、矢量字与调试检查能力。
 */
public final class EditorWidgets {
    private EditorWidgets() {}

    public record TableColumn<T>(String id, String title, Style.Length width,
                                 Function<T, String> cellText, Comparator<T> comparator) {}

    /** 构建可折叠层级树。 */
    public static <T> void buildTree(Build ui, List<T> roots,
                                     Function<T, Object> keyFn,
                                     Function<T, String> labelFn,
                                     Function<T, List<T>> childrenFn,
                                     UiState<Set<Object>> expanded,
                                     UiState<Object> selected) {
        Set<Object> open = expanded.get() == null ? Set.of() : expanded.get();
        Object picked = selected.get();
        var rows = new ArrayList<Row<T>>();
        for (T root : roots) flatten(rows, root, 0, null, open, keyFn, childrenFn);
        ui.scroll().cls("tree").widthPercent(100).grow().focusable().onEvent(e -> {
            if (e.kind == UiEvent.Kind.KEY_DOWN && treeKey(rows, e.keyCode, expanded, selected)) e.preventDefault();
        }).build(() -> {
            for (var r : rows) treeRow(ui, r, labelFn, expanded, selected, Objects.equals(r.key, picked));
        });
    }

    private record Row<T>(T item, Object key, @Nullable Object parent, int depth, boolean branch, boolean open) {}

    private static <T> void flatten(List<Row<T>> out, T item, int depth, @Nullable Object parent, Set<Object> open, Function<T, Object> keyFn, Function<T, List<T>> childrenFn) {
        Object key = keyFn.apply(item);
        List<T> kids = childrenFn.apply(item);
        boolean branch = kids != null && !kids.isEmpty(), shown = branch && open.contains(key);
        out.add(new Row<>(item, key, parent, depth, branch, shown));
        if (shown) for (T k : kids) flatten(out, k, depth + 1, key, open, keyFn, childrenFn);
    }

    private static void fold(UiState<Set<Object>> state, Object key, boolean open) {
        Set<Object> next = new LinkedHashSet<>(state.peek() == null ? Set.of() : state.peek());
        if (open) next.add(key); else next.remove(key);
        state.set(next);
    }

    /** 上下换行，右展开、左收起（已经收起就到上一层），回车开合。 */
    private static <T> boolean treeKey(List<Row<T>> rows, int key, UiState<Set<Object>> expanded, UiState<Object> selected) {
        int at = -1;
        for (int i = 0; i < rows.size(); i++) if (Objects.equals(rows.get(i).key, selected.peek())) at = i;
        Row<T> row = at < 0 ? null : rows.get(at);
        switch (key) {
            case GLFW.GLFW_KEY_DOWN -> { if (at + 1 < rows.size()) selected.set(rows.get(at + 1).key); }
            case GLFW.GLFW_KEY_UP -> { if (at > 0) selected.set(rows.get(at - 1).key); }
            case GLFW.GLFW_KEY_RIGHT -> {
                if (row != null && row.branch && !row.open) fold(expanded, row.key, true);
                else if (row != null && row.open) selected.set(rows.get(at + 1).key);
            }
            case GLFW.GLFW_KEY_LEFT -> {
                if (row != null && row.open) fold(expanded, row.key, false);
                else if (row != null && row.parent != null) selected.set(row.parent);
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_SPACE -> { if (row != null && row.branch) fold(expanded, row.key, !row.open); }
            default -> { return false; }
        }
        return true;
    }

    private static <T> void treeRow(Build ui, Row<T> r, Function<T, String> labelFn, UiState<Set<Object>> expanded, UiState<Object> selected, boolean picked) {
        var row = ui.row().key(r.key).cls("tree-row").gap(3).center().widthPercent(100).height(22)
                .style(s -> s.padding(2, 6, 2, 4 + r.depth * 14f)).onClick(() -> selected.set(r.key));
        if (picked) row.cls("selected");
        if (r.branch) row.onDoubleClick(() -> fold(expanded, r.key, !r.open));
        row.build(() -> {
            for (int i = 0; i < r.depth; i++) {   // 上层的竖线，一行接一行连起来
                float x = 4 + i * 14f + 7.5f;
                ui.box().cls("tree-guide").width(1).heightPercent(100).style(s -> s.position(Style.Position.ABSOLUTE).left(x).top(0));
            }
            if (r.branch) ui.iconButton(r.open ? "chevron_down" : "chevron_right", () -> fold(expanded, r.key, !r.open)).cls("tree-fold").width(16).height(16)
                    .style(s -> s.minWidth(16).minHeight(16).padding(0));
            else ui.box().width(16).height(16);
            ui.icon(r.branch ? "folder" : "file").muted().style(s -> s.shrink(0f));
            ui.text(labelFn.apply(r.item)).grow().ellipsis();
        });
    }

    /** 构建可点击列头排序的表格。 */
    public static <T> void buildTable(Build ui, List<TableColumn<T>> cols, List<T> rows,
                                      Function<T, Object> keyFn,
                                      UiState<String> sortCol, UiState<Boolean> sortAsc) {
        String activeSort = sortCol == null ? null : sortCol.get();
        boolean asc = sortAsc == null || Boolean.TRUE.equals(sortAsc.get());

        List<T> sorted = new ArrayList<>(rows);
        if (activeSort != null && !activeSort.isEmpty()) {
            for (TableColumn<T> c : cols) {
                if (activeSort.equals(c.id()) && c.comparator() != null) {
                    sorted.sort(asc ? c.comparator() : c.comparator().reversed());
                    break;
                }
            }
        }

        Style.Length[] trackWidths = cols.stream().map(TableColumn::width).toArray(Style.Length[]::new);
        ui.column().cls("table").widthPercent(100).grow().build(() -> {
            // Header row
            ui.grid(trackWidths).cls("table-header").widthPercent(100).padding(6, 4).gap(6).build(() -> {
                for (TableColumn<T> col : cols) {
                    String title = col.title();
                    if (col.id().equals(activeSort)) {
                        title += asc ? " ↑" : " ↓";
                    }
                    ui.button(title, () -> {
                        if (sortCol == null || col.comparator() == null) return;
                        if (col.id().equals(sortCol.peek())) {
                            if (sortAsc != null) sortAsc.set(!Boolean.TRUE.equals(sortAsc.peek()));
                        } else {
                            sortCol.set(col.id());
                            if (sortAsc != null) sortAsc.set(true);
                        }
                    }).cls("table-header-cell");
                }
            });
            ui.divider();
            // Data rows (virtualized!)
            ui.list(sorted, keyFn, 22, item -> {
                ui.grid(trackWidths).widthPercent(100).padding(6, 2).gap(6).build(() -> {
                    for (TableColumn<T> col : cols) {
                        ui.text(col.cellText().apply(item)).ellipsis();
                    }
                });
            }).widthPercent(100).grow();
        });
    }

    /** 构建属性面板：根据 {@link Field} 列表自动生成对应控件、多选混合标记、内联校验红字与撤销栈记录。 */
    @SuppressWarnings("unchecked")
    public static void buildInspector(Build ui, List<Field<?>> fields, EditHistory history, Runnable onMutated) {
        ui.scroll().cls("inspector").widthPercent(100).grow().gap(6).padding(8).build(() -> {
            for (Field<?> raw : fields) {
                if (!raw.isVisible()) continue;
                ui.column().key(raw.key()).widthPercent(100).gap(3).build(() -> {
                    ui.row().widthPercent(100).gap(6).center().build(() -> {
                        Build.NodeBuilder lbl = ui.text(raw.label()).width(96).ellipsis();
                        if (!raw.hint().isEmpty()) lbl.tooltip(raw.hint());
                        if (raw.isMixed()) ui.badge(net.minecraft.network.chat.Component.translatable("ui.gdynworld.inspector.mixed").getString()).warn();

                        switch (raw.kind()) {
                            case NUMBER -> {
                                Field<Double> nf = (Field<Double>) raw;
                                double cur = nf.read() == null ? nf.min() : nf.read();
                                UiState<Double> proxy = new UiState<>(cur);
                                ui.slider(proxy, nf.min(), nf.max(), nf.step()).grow()
                                        .onEvent(ev -> syncNumberField(nf, proxy, history, onMutated));
                                Build.NodeBuilder nb = ui.numberField(proxy, nf.min(), nf.max(), nf.step()).width(64)
                                        .onEvent(ev -> syncNumberField(nf, proxy, history, onMutated));
                                if (!nf.lastError().isEmpty()) nb.error(nf.lastError());
                            }
                            case BOOL -> {
                                Field<Boolean> bf = (Field<Boolean>) raw;
                                UiState<Boolean> proxy = new UiState<>(Boolean.TRUE.equals(bf.read()));
                                ui.toggle(proxy).onEvent(ev -> {
                                    Boolean v = proxy.peek();
                                    if (!Objects.equals(v, bf.read()) || bf.isMixed()) {
                                        bf.write(v, history);
                                        if (onMutated != null) onMutated.run();
                                    }
                                });
                            }
                            case TEXT -> {
                                Field<String> tf = (Field<String>) raw;
                                UiState<String> proxy = new UiState<>(tf.read() == null ? "" : tf.read());
                                Build.NodeBuilder tb = ui.textField(proxy).grow().onEvent(ev -> {
                                    String v = proxy.peek();
                                    if (!Objects.equals(v, tf.read()) || tf.isMixed()) {
                                        tf.write(v, history);
                                        if (onMutated != null) onMutated.run();
                                    }
                                });
                                if (!tf.lastError().isEmpty()) tb.error(tf.lastError());
                            }
                            case CHOICE -> {
                                Field<Object> cf = (Field<Object>) raw;
                                UiState<Object> proxy = new UiState<>(cf.read());
                                ui.dropdown(proxy, (List<Object>) cf.choices(), cf.choiceLabel()).grow()
                                        .onEvent(ev -> {
                                            Object v = proxy.peek();
                                            if (!Objects.equals(v, cf.read()) || cf.isMixed()) {
                                                cf.write(v, history);
                                                if (onMutated != null) onMutated.run();
                                            }
                                        });
                            }
                        }
                    });
                });
            }
        });
    }

    private static void syncNumberField(Field<Double> nf, UiState<Double> proxy, EditHistory history, Runnable onMutated) {
        Double v = proxy.peek();
        if (v != null && (!Objects.equals(v, nf.read()) || nf.isMixed())) {
            nf.write(v, history);
            if (onMutated != null) onMutated.run();
        }
    }
}
