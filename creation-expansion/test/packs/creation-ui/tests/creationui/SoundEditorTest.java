package creationui;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.api.ui.DroppedFile;
import com.gaodynasty.gdynworld.internal.client.sound.Acoustics;
import com.gaodynasty.gdynworld.internal.client.sound.Mixer;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.gdynworld.internal.sound.Pcm;
import com.gaodynasty.lordera.creation.sound.SoundDebug;
import com.gaodynasty.lordera.creation.sound.SoundEditor;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;
import static com.gaodynasty.gdynworld.api.script.Co.waitUntil;

/** 声音编辑器：打开内置的、试听、合成器、拖文件导入、存。 */
public class SoundEditorTest extends ScriptTest {
    @Test(timeout = 4000)
    @Coroutine
    public void editor(TestSite t) throws Exception {
        if (t.eye() == null) return;
        CreationUiTest.scale(t, 2);
        t.client(() -> {
            Minecraft.getInstance().options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.004);
            SoundEditor.open();
        });
        sleep(30);
        t.expect("built-in ones listed", CreationUiTest.has("impact/metal"));
        t.client(() -> CreationUiTest.press(CreationUiTest.find(CreationUiTest.screen().root(), n -> n.text.equals("impact/metal")).box.x + 10, CreationUiTest.find(CreationUiTest.screen().root(), n -> n.text.equals("impact/metal")).box.y + 5));
        sleep(10);
        t.screenShot("sound");
        t.expect("play", CreationUiTest.click(t, "gui.lordera_creation.sound.play"));
        sleep(4);
        t.expect("audible", Mixer.events().stream().anyMatch(e -> e.id.equals("lordera_creation:audition")));
        CreationUiTest.click(t, "gui.lordera_creation.sound.layer");
        t.client(() -> {
            var n = CreationUiTest.find(CreationUiTest.screen().root(), x -> x.type.equals("segmented"));
            CreationUiTest.press(n.box.x + n.box.w / 2, n.box.y + n.box.h / 2);
        });
        sleep(10);
        t.screenShot("layer");
        // 一秒的双声道正弦，前面空半秒
        short[] d = new short[44100 * 3];
        for (int i = 22050; i < d.length / 2; i++) d[i * 2] = d[i * 2 + 1] = (short) (Math.sin(i * 0.06) * 6000);
        Path f = Files.createTempFile("My Sound", ".wav");
        Files.write(f, new Pcm(d, 2, 44100).raw());
        t.client(() -> CreationUiTest.screen().onFilesDrop(List.of(f)));
        sleep(10);
        t.screenShot("import");
        t.expect("import", CreationUiTest.click(t, "gui.lordera_creation.sound.import.go"));
        waitUntil(() -> CreationUiTest.find(CreationUiTest.screen().root(), n -> n.type.equals("dialog")) == null);
        sleep(20);
        Path dir = Packs.get("local").root().resolve("assets/sounds");
        Path made = null;
        try (var all = Files.list(dir)) {
            made = all.filter(x -> x.getFileName().toString().startsWith("my_sound") && !x.toString().endsWith(".json")).findFirst().orElse(null);
        }
        t.expect("file arrived", made != null);
        if (made != null && made.toString().endsWith(".wav")) {
            Pcm p = Pcm.wav(Files.readAllBytes(made));
            t.expect("one channel", p.channels()).is(1);
            t.expect("silence cut", p.seconds()).near(1, 0.03);
        }
        t.expect("no OpenAL errors", Acoustics.error()).is(0);
        t.client(() -> CreationUiTest.screen().onClose());
        SoundDebug.toggle();
        com.gaodynasty.gdynworld.api.script.Sounds.emit(t.level(), t.at(3, 1, 3), "gdynworld:blast").param("radius", 6);
        sleep(6);
        t.screenShot("debug");
        SoundDebug.toggle();
        if (made != null) Files.delete(made);
        Files.delete(f);
    }
}
