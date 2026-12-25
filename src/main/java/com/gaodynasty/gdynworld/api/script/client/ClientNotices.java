package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.Notices;
import com.gaodynasty.gdynworld.internal.client.notice.NoticeBoard;
import net.minecraft.network.chat.Component;

/**
 * 右上角的小窗：正在加载、上传、编译什么，做到几成。只在客户端主线程调。
 * {@code source} 是哪一类事的语言键，同一类只占一行（见 {@link Notices}）。
 */
public final class ClientNotices {
    private ClientNotices() {}

    /** 说一句。记进全部消息里，点一下能复制。 */
    public static void say(String source, Notices.Level level, Component text) {
        NoticeBoard.say(source, level, text);
    }

    /** 轻重按文字颜色。 */
    public static void say(String source, Component text) {
        say(source, Notices.level(text), text);
    }

    /** 还在做，{@code progress} 是 0～1，不知道做到几成写 -1。每刻调也行，不会记进全部消息。 */
    public static void busy(String source, Component text, double progress) {
        NoticeBoard.busy(source, text, (float) progress);
    }

    /** 做完了，没什么要说的。 */
    public static void done(String source) {
        NoticeBoard.done(source);
    }

    /** 打开全部消息。 */
    public static void open() {
        NoticeBoard.open();
    }
}
