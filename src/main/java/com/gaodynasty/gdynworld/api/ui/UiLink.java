package com.gaodynasty.gdynworld.api.ui;

/**
 * 客户端界面和服务端 {@link UiSession} 的连线。界面关了会话就关，反过来也一样。
 * <pre>{@code
 * Ui.session("mypack:shop", link -> new View() {
 *     final UiState<Integer> money = link.value("money", 0);
 *     @Override protected void build(Build ui) {
 *         ui.text("" + money.get());
 *         ui.button("买", () -> link.send("buy", "apple", 1)).enabled(!link.busy("buy"));
 *     }
 * });
 * }</pre>
 */
public interface UiLink {
    /** 服务端的一个同步值，变了会重搭读它的那一段。{@code fallback} 定类型，服务端没有这个值时用它。只读：改它不会发给服务端。 */
    <T> UiState<T> value(String field, T fallback);

    /**
     * 能在界面上直接改的同步值（滑块、输入框、开关）：改了就把新值当唯一的参数发给 {@code action}。
     * 拖动时只发最新的；服务端处理完之前不会被旧值拽回去，服务端没接受就变回服务端的值。
     */
    <T> UiState<T> edit(String field, String action, T fallback);

    /** 做一个动作，按顺序送到。内容太长或者积得太多返回 false，并在界面上提示。 */
    boolean send(String action, Object... args);

    /** 这个动作发出去还没有回音。在 build 里读，回来时会重搭。 */
    boolean busy(String action);

    boolean isOpen();
    void close();
}
