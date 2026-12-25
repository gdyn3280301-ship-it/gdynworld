package ui;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.GdynSettingsScreen;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.Set;
import java.util.TreeSet;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 设置界面：每一页都打开看一遍，没有漏翻译的字。 */
public class SettingsTest extends ScriptTest {
    @Test(timeout = 1200)
    @Coroutine
    public void pages(TestSite t) {
        if (t.eye() == null) return;
        t.client(() -> language("zh_cn"));
        t.client(() -> Minecraft.getInstance().setScreen(new GdynSettingsScreen(null) {
            @Override public boolean isPauseScreen() { return false; }   // 暂停了测试就不走了
        }));
        sleep(40);   // 窗口外面露出来的世界也画完，和基准图才对得上
        for (int i = 0; i < 9; i++) {
            t.screenShot("client " + i);
            press(t, 264);
            sleep(3);
        }
        press(t, 262);
        sleep(10);
        for (int i = 0; i < 7; i++) {
            t.screenShot("server " + i);
            press(t, 264);
            sleep(3);
        }
        Set<String> raw = new TreeSet<>();
        t.client(() -> {
            for (var p : ServerSettingsBridge.pages()) {
                check(raw, p.title());
                for (var f : p.fields()) {
                    check(raw, f.section());
                    check(raw, f.label());
                    check(raw, f.hint());
                    if (f.label().getContents() instanceof TranslatableContents k)
                        for (String o : f.options()) if (!I18n.exists(k.getKey() + "." + o)) raw.add(k.getKey() + "." + o);
                }
            }
            Minecraft.getInstance().setScreen(null);
            language("en_us");
        });
        sleep(3);
        t.expect("untranslated " + raw, raw.size()).is(0);
        t.expect("pages", ServerSettingsBridge.pages().size()).above(4);
    }

    /** 只换字，不重载别的资源。 */
    private static void language(String code) {
        var mc = Minecraft.getInstance();
        mc.getLanguageManager().setSelected(code);
        mc.getLanguageManager().onResourceManagerReload(mc.getResourceManager());
    }

    private static void press(TestSite t, int key) {
        t.client(() -> {
            var s = Minecraft.getInstance().screen;
            if (s != null) s.keyPressed(key, 0, 0);
        });
    }

    private static void check(Set<String> raw, Component c) {
        if (c != null && c.getContents() instanceof TranslatableContents k && k.getFallback() == null && !I18n.exists(k.getKey())) raw.add(k.getKey());
    }
}
