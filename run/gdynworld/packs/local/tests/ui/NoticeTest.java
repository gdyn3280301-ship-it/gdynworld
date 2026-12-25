package ui;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Notices;
import com.gaodynasty.gdynworld.api.script.client.ClientNotices;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.internal.client.notice.NoticeBoard;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 加载、上传的消息在右上角小窗里，不进聊天栏。 */
public class NoticeTest extends ScriptTest {
    @Test(timeout = 600)
    @Coroutine
    public void panel(TestSite t) {
        if (t.eye() == null) return;
        Notices.send(t.eye(), Notices.SCRIPTS, Notices.Level.GOOD, Component.translatable("message.gdynworld.scripts_loaded", 42));
        Notices.send(t.eye(), Notices.SHADERS, Notices.Level.BAD, Component.literal("local:storm.fsh:12 undeclared identifier 'speed' in the main function, and this line goes on and on"));
        for (int i = 0; i < 12; i++) {
            float done = 0.4F + i * 0.03F;
            Minecraft.getInstance().execute(() -> ClientNotices.busy(Notices.REPORTS, Component.translatable("notice.gdynworld.assets.downloading", 3, 8), done));
            sleep(2);
        }
        t.shot("panel", t.at(-6, 4, -6), t.at(0, 1, 0));
        t.expect("both kept", Minecraft.getInstance().submit((java.util.function.Supplier<Boolean>) () -> NoticeBoard.lines().size() >= 2).join());
        t.client(ClientNotices::open);
        sleep(20);
        t.expect("window", Minecraft.getInstance().submit((java.util.function.Supplier<Boolean>) Ui::isOpen).join());
        t.screenShot("window");
        Minecraft.getInstance().execute(() -> { Ui.close(); ClientNotices.done(Notices.REPORTS); });
        sleep(5);
    }
}
