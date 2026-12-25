package creationui;

import com.gaodynasty.gdynworld.api.render.InlineText;
import com.gaodynasty.gdynworld.api.render.InlineView;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.ScriptValidation;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.internal.client.notice.NoticeBoard;
import com.gaodynasty.gdynworld.internal.client.uikit.UiScreen;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import com.gaodynasty.lordera.creation.api.hub.Hub;
import com.gaodynasty.lordera.creation.blueprint.BlueprintCodegen;
import com.gaodynasty.lordera.creation.blueprint.BlueprintGraph;
import com.gaodynasty.lordera.creation.blueprint.BlueprintNodes;
import com.gaodynasty.lordera.creation.blueprint.BlueprintService;
import com.gaodynasty.lordera.creation.client.CreationWorkbench;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.function.Predicate;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 创造附属的界面：{@code python test/run.py CreationUiTest --view --addon --packs creation-expansion/test/packs}。 */
public class CreationUiTest extends ScriptTest {
    static UiScreen screen() { return Minecraft.getInstance().screen instanceof UiScreen s ? s : null; }

    static UiNode find(UiNode n, Predicate<UiNode> want) {
        if (want.test(n)) return n;
        for (UiNode c : n.children) {
            UiNode r = find(c, want);
            if (r != null) return r;
        }
        return null;
    }

    static void press(double x, double y) {
        screen().host().move(x, y);
        screen().host().press(x, y, 0, 0);
        if (screen() != null) screen().host().release(x, y, 0, 0);
    }

    static void tab(TestSite t, int i) {
        t.client(() -> {
            UiNode n = screen() == null ? null : find(screen().root(), x -> x.type.equals("tabs"));
            if (n != null) press(n.box.x + (i + 0.5f) * n.box.w / n.optionLabels.size(), n.box.y + n.box.h / 2);
        });
    }

    static boolean has(String text) { return screen() != null && find(screen().root(), n -> n.text.contains(text)) != null; }

    static int notices() {
        return Minecraft.getInstance().submit((java.util.function.Supplier<Integer>) () -> (int) NoticeBoard.lines().stream()
                .filter(l -> l.source().equals("notice.lordera_creation.sync")).count()).join();
    }

    static boolean click(TestSite t, String key) {
        String text = net.minecraft.network.chat.Component.translatable(key).getString();
        boolean[] ok = {false};
        t.client(() -> {
            UiNode n = screen() == null ? null : find(screen().root(), x -> x.text.equals(text));
            if (n == null) return;
            ok[0] = true;
            press(n.box.x + n.box.w / 2, n.box.y + n.box.h / 2);
        });
        return ok[0];
    }

    static void scale(TestSite t, int s) {
        t.client(() -> {
            Minecraft.getInstance().options.guiScale().set(s);
            Minecraft.getInstance().resizeDisplay();
        });
    }

    @Test(timeout = 4000)
    @Coroutine
    public void npcEditor(TestSite t) {
        if (t.eye() == null) return;
        GdynNpc npc = t.npc(4, 1, 4);
        t.eye().teleportTo(npc.getX() + 3, npc.getY(), npc.getZ());
        sleep(20);
        scale(t, 2);
        t.client(() -> CreationWorkbench.open((GdynNpc) Minecraft.getInstance().level.getEntity(npc.getId())));
        sleep(50);
        t.screenShot("stats");
        t.expect("data arrived", find(screen().root(), n -> n.type.equals("textfield") && n.boundText != null && n.boundText.peek().equals("20")) != null);
        tab(t, 1);
        sleep(40);
        t.screenShot("display");
        t.expect("choose model", click(t, "gui.lordera_creation.display.model.choose"));
        sleep(15);
        t.screenShot("models");
        tab(t, 3);
        sleep(30);
        t.screenShot("blueprint");
        tab(t, 4);
        com.gaodynasty.gdynworld.api.script.Tasks.order(npc, com.gaodynasty.gdynworld.api.script.Tasks.walkTo(npc.position().add(14, 0, 6)));
        sleep(25);
        t.screenShot("tree");
        sleep(15);
        var graph = find(screen().root(), n -> n.type.equals("graph-view"));
        int all = graph.graphModel.nodes().size();
        var top = graph.graphModel.nodes().getFirst();
        t.expect("children below", all > 2 && graph.graphModel.nodes().get(1).y > top.y + top.height);
        t.client(() -> {
            var g = graph.graphModel;
            for (int i = 0; i < 2; i++) press(graph.box.x + g.panX + (top.x + top.width / 2) * g.zoom, graph.box.y + g.panY + (top.y + top.height / 2) * g.zoom);
        });
        sleep(5);
        t.expect("folds", find(screen().root(), n -> n.type.equals("graph-view")).graphModel.nodes().size() == 1);
        tab(t, 2);
        sleep(40);
        t.screenShot("inventory");
        t.client(() -> Minecraft.getInstance().player.closeContainer());
        t.client(Ui::close);
    }

    /** 内置的标记规则：图标、错的原样留着、换行、点哪里算哪个。 */
    @Test
    public void markup(TestSite t) {
        if (t.eye() == null) return;
        t.client(() -> {
            String sample = "[item:wheat][item:minecraft:apple*12][icon:minecraft:textures/item/diamond.png]";
            var parts = InlineText.parse(sample);
            t.expect("two items and an icon", parts.size() == 3 && parts.stream().allMatch(InlineText.Icon.class::isInstance));
            t.expect("parsed once", parts == InlineText.parse(sample));
            for (String raw : List.of("[item:bad:none]", "[item:missing]", "[item:apple*0]", "[item:apple*-1]", "[item:apple*2147483648]",
                    "[item:BAD]", "[icon:missing.png]", "[other:x]", "[item:apple"))
                t.expect("stays as typed " + raw, InlineText.parse(raw).equals(List.of(new InlineText.Text(raw))));
            var font = Minecraft.getInstance().font;
            var layout = InlineView.layout(sample, font, 36, 16);
            var first = layout.runs().getFirst();
            var last = layout.runs().getLast();
            t.expect("wraps", last.y() >= first.y() + first.height() - 1 && layout.width() <= 36);
            t.expect("hit", layout.runAt(first.x() + 1, first.y() + 1) == first && layout.runAt(last.x() + 1, last.y() + 1) == last);
            t.expect("measured once", InlineView.layout(sample, font, 36, 16) == layout);
        });
    }

    /** 每种节点都接进图里，生成的代码要能编译。 */
    @Test
    public void blueprintCode(TestSite t) {
        BlueprintGraph g = new BlueprintGraph();
        g.id = "every_node";
        for (var ev : BlueprintNodes.all()) {
            if (ev.eventEmitter() == null) continue;
            String from = g.addNode(ev.type(), 0, 0).id, pin = "exec", who = ev.outputs().stream().filter(p -> p.type() == BlueprintNodes.PinType.ENTITY).findFirst().orElseThrow().id();
            String event = from;
            for (var def : BlueprintNodes.all()) {
                if (def.execEmitter() == null) continue;
                String id = g.addNode(def.type(), 0, 0).id;
                t.expect("connect " + ev.type() + " " + def.type(), g.connect(from, pin, id, "exec"));
                for (var in : def.inputs()) if (in.type() == BlueprintNodes.PinType.ENTITY) g.connect(event, who, id, in.id());
                from = id;
                pin = def.outputs().getFirst().id();
            }
        }
        var res = BlueprintCodegen.generate(g);
        var check = ScriptValidation.validate(ScriptValidation.Side.SERVER, java.util.Map.of("local/server_scripts/" + res.relativePath(), res.source()));
        t.note("errors", check.diagnostics());
        t.expect("compiles", check.success());
    }

    /** 默认的反击蓝图：生成、重载、挂到 NPC 上，打它的人要挨打。 */
    @Test
    @Coroutine
    public void blueprintRuns(TestSite t) throws java.io.IOException {
        var done = BlueprintService.localDefault().deploy(BlueprintGraph.sample("ui_test_bp")).generated();
        java.nio.file.Path file = Packs.writable("server_scripts").resolve(done.relativePath());
        String id = "local:" + done.relativePath().replace(".java", "");
        ScriptRuntime.reload(t.level().getServer());   // 测试进程不自动重载
        GdynNpc npc = t.npc(4, 1, 4), foe = t.npc(6, 1, 4);
        t.expect("mounted", ScriptRuntime.mount(npc, ScriptRuntime.listOf(npc).add(t.level().getServer(), id, false), null));
        sleep(3);   // 新 NPC 下一刻才装脚本
        boolean landed = npc.hurt(npc.damageSources().mobAttack(foe), 2);
        t.note("blow landed " + landed + ", npc health", npc.getHealth());
        t.note("foe health", foe.getHealth());
        t.expect("attacker is hurt back", foe.getHealth() < foe.getMaxHealth());
        java.nio.file.Files.deleteIfExists(file);
        ScriptRuntime.reload(t.level().getServer());
    }

    @Test(timeout = 3000)
    @Coroutine
    public void workbench(TestSite t) throws java.io.IOException {
        if (t.eye() == null) return;
        scale(t, 2);
        t.client(() -> CreationWorkbench.open(null));
        sleep(20);
        t.screenShot("workbench");
        t.client(CreationWorkbench::openAgent);
        sleep(25);
        t.screenShot("agent");
        java.nio.file.Path picture = java.nio.file.Files.createTempFile("creation-ui", ".png");
        try {
            var image = new java.awt.image.BufferedImage(320, 180, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < 320; x++) for (int y = 0; y < 180; y++) image.setRGB(x, y, x * 255 / 320 << 16 | y * 255 / 180 << 8 | 0x80);
            javax.imageio.ImageIO.write(image, "png", picture.toFile());
            t.client(() -> screen().onFilesDrop(List.of(picture)));   // 把图片拖进窗口
            for (int i = 0; i < 100 && !has(picture.getFileName().toString()); i++) sleep(2);   // 图在后台读
            t.expect("attachment chip", click(t, picture.getFileName().toString()));
            sleep(10);
            t.screenShot("lightbox");
            t.expect("closes", click(t, "gui.lordera_creation.agent.close"));
            sleep(5);
        } finally {
            java.nio.file.Files.deleteIfExists(picture);
        }
        scale(t, 3);
        sleep(15);
        t.screenShot("agent scale 3");
        scale(t, 2);
        t.client(Ui::close);
        t.client(() -> Minecraft.getInstance().player.connection.sendCommand("lordera_creation richtext"));
        sleep(15);
        t.screenShot("richtext");
        t.client(() -> Minecraft.getInstance().setScreen(null));
    }

    static String words(String key, Object... args) { return net.minecraft.network.chat.Component.translatable("gui.lordera_creation." + key, args).getString(); }

    static boolean clickText(TestSite t, String text) {
        boolean[] ok = {false};
        t.client(() -> {
            UiNode n = screen() == null ? null : find(screen().root(), x -> x.text.equals(text));
            if (n == null) return;
            ok[0] = true;
            press(n.box.x + n.box.w / 2, n.box.y + n.box.h / 2);
        });
        return ok[0];
    }

    static final class Page extends com.gaodynasty.gdynworld.api.ui.View {
        final String text;
        boolean gone;

        Page(String text) { this.text = text; }

        @Override protected void build(com.gaodynasty.gdynworld.api.ui.Build ui) { ui.text(text); }
        @Override protected void onUnmount() { gone = true; }
    }

    /** 总界面：自己登记一页、换掉、撤掉。 */
    @Test(timeout = 2000)
    @Coroutine
    public void hub(TestSite t) {
        if (t.eye() == null) return;
        scale(t, 2);
        Page[] pages = {new Page("first page"), new Page("second page")};
        t.client(() -> {
            Hub.page("test:page", "info", net.minecraft.network.chat.Component.literal("Test page"), 50, () -> pages[0]);
            Hub.open("test:page");
        });
        sleep(10);
        t.expect("shows", has("first page") && Hub.showing("test:page"));
        t.screenShot("hub");
        t.client(() -> Hub.page("test:page", "info", net.minecraft.network.chat.Component.literal("Test page"), 50, () -> pages[1]));
        sleep(5);
        t.expect("replaced", has("second page") && pages[0].gone);
        t.client(() -> Hub.remove("test:page"));
        sleep(5);
        t.expect("removed", pages[1].gone && !has("Test page") && Hub.showing("agent"));
        t.client(Ui::close);
    }

    /** 文件与同步：工作区里加一个文件，看见、看内容、推上去、改了看对比、再从服务端删掉。 */
    @Test(timeout = 4000)
    @Coroutine
    public void files(TestSite t) throws java.io.IOException {
        if (t.eye() == null) return;
        scale(t, 2);
        java.nio.file.Path root = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("gdynworld/op_sync/server_scripts/local/uitest");
        java.nio.file.Path mine = root.resolve("SyncProbe.java"), server = Packs.writable("server_scripts").resolve("uitest/SyncProbe.java");
        java.nio.file.Files.createDirectories(root);
        java.nio.file.Files.writeString(mine, "package uitest;\n\npublic class SyncProbe {\n    static final int A = 1;\n}\n");
        try {
            t.client(() -> Hub.open("files"));
            for (int i = 0; i < 60 && !has("SyncProbe.java"); i++) sleep(2);
            t.expect("found", has("SyncProbe.java"));
            t.expect("opens", clickText(t, "SyncProbe.java"));
            for (int i = 0; i < 60 && !has("    static final int A = 1;"); i++) sleep(2);
            t.expect("content", has("    static final int A = 1;"));
            t.screenShot("files new");
            t.client(() -> find(screen().root(), n -> n.type.equals("textfield")).boundText.set("SyncProbe"));   // 搜出来，勾上
            sleep(5);
            clickText(t, words("files.all"));
            sleep(5);
            t.expect("asks", clickText(t, words("files.push_n", 1)));
            sleep(5);
            t.screenShot("files confirm");
            t.expect("nothing yet", !java.nio.file.Files.exists(server));
            t.expect("push", clickText(t, words("files.push")));
            for (int i = 0; i < 100 && !java.nio.file.Files.exists(server); i++) sleep(2);
            t.expect("pushed", java.nio.file.Files.exists(server));
            sleep(60);
            t.expect("said in the panel", notices() > 0);   // 同步的消息在右上角小窗里

            java.nio.file.Files.writeString(mine, "package uitest;\n\npublic class SyncProbe {\n    static final int A = 2;\n}\n");
            clickText(t, words("files.refresh"));
            for (int i = 0; i < 60 && !has(words("files.change.modified")); i++) sleep(2);
            t.expect("changed", has(words("files.change.modified")));
            clickText(t, "SyncProbe.java");
            for (int i = 0; i < 60 && !has("    static final int A = 2;"); i++) sleep(2);
            t.expect("both lines", has("    static final int A = 2;") && has("    static final int A = 1;"));
            t.screenShot("files compare");
            tab(t, 3);
            sleep(30);
            t.expect("history", has("#"));
            t.screenShot("files history");
            tab(t, 1);
            sleep(10);
            t.screenShot("files tree");
            tab(t, 0);

            java.nio.file.Files.delete(mine);
            clickText(t, words("files.refresh"));
            for (int i = 0; i < 60 && !has(words("files.change.deleted")); i++) sleep(2);
            t.expect("deleted here", has(words("files.change.deleted")));
            t.client(() -> find(screen().root(), n -> n.type.equals("textfield")).boundText.set("SyncProbe"));   // 搜出来，勾上
            sleep(5);
            clickText(t, words("files.all"));
            sleep(5);
            t.expect("asks to delete", clickText(t, words("files.delete_n", 1)));
            sleep(5);
            t.expect("delete", clickText(t, words("files.delete")));
            for (int i = 0; i < 100 && java.nio.file.Files.exists(server); i++) sleep(2);
            t.expect("gone from server", !java.nio.file.Files.exists(server));
            sleep(40);
            t.client(Ui::close);
            t.client(() -> Minecraft.getInstance().player.connection.sendCommand("lordera_creation sync status"));
            for (int i = 0; i < 60 && screen() == null; i++) sleep(2);
            sleep(10);
            t.expect("status opens the window", screen() != null);
            t.screenShot("sync notices");
        } finally {
            java.nio.file.Files.deleteIfExists(mine);
            java.nio.file.Files.deleteIfExists(server);
            t.client(Ui::close);
        }
    }

    /** 特效编辑器：打开内置的、改一处、撤销、时间停住再跳、存进脚本包再从服务端放出来。 */
    @Test(timeout = 4000)
    @Coroutine
    public void vfxEditor(TestSite t) throws java.io.IOException {
        if (t.eye() == null) return;
        t.floor(net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState());
        t.eye().teleportTo(t.at(0.5, 1, 0.5).x, t.at(0.5, 1, 0.5).y, t.at(0.5, 1, 0.5).z);
        sleep(20);
        scale(t, 2);
        t.client(com.gaodynasty.lordera.creation.vfx.VfxEditor::open);
        sleep(30);
        t.screenShot("vfx new");
        t.expect("list arrived", has("fire"));
        t.expect("particles", com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterFx.particles() > 5);
        t.client(() -> find(screen().root(), x -> x.placeholder != null && x.placeholder.equals(net.minecraft.client.resources.language.I18n.get("gui.lordera_creation.vfx.search"))).boundText.set("sparks"));
        sleep(3);
        t.client(() -> {
            UiNode n = find(screen().root(), x -> x.text.equals("sparks"));
            press(n.box.x + n.box.w / 2, n.box.y + n.box.h / 2);
        });
        sleep(18);
        t.screenShot("vfx sparks");
        t.expect("copies a layer", clickIcon(t, "file"));
        sleep(5);
        t.expect("unsaved", has(net.minecraft.network.chat.Component.translatable("gui.lordera_creation.vfx.unsaved").getString()));
        t.client(() -> screen().host().key(90, 2 /* Ctrl+Z，测试服里没有 lwjgl */));
        sleep(5);
        t.expect("pauses", clickIcon(t, "pause"));
        sleep(10);
        int still = com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterFx.particles();
        sleep(20);
        t.expect("time stands still", com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterFx.particles() == still);
        t.screenShot("vfx paused");
        click(t, "gui.lordera_creation.vfx.source");
        sleep(10);
        t.screenShot("vfx source");
        t.client(() -> {
            UiNode n = find(screen().root(), x -> x.type.equals("textfield") && x.boundText != null && "local:sparks".equals(x.boundText.peek()));
            n.boundText.set("local:vfx_editor_test");
        });
        sleep(3);
        t.expect("saves", click(t, "gui.lordera_creation.vfx.save"));
        sleep(60);
        t.expect("server has it", com.gaodynasty.gdynworld.api.script.Vfx.ids().contains("local:vfx_editor_test"));
        t.client(Ui::close);
        sleep(5);
        t.client(() -> t.expect("camera is back", Minecraft.getInstance().getCameraEntity() == Minecraft.getInstance().player));
        java.nio.file.Files.deleteIfExists(Packs.writable(Packs.VFX).resolve("vfx_editor_test.json"));
    }

    static boolean clickIcon(TestSite t, String icon) {
        boolean[] ok = {false};
        t.client(() -> {
            UiNode n = screen() == null ? null : find(screen().root(), x -> icon.equals(x.iconName));
            if (n == null) return;
            ok[0] = true;
            press(n.box.x + n.box.w / 2, n.box.y + n.box.h / 2);
        });
        return ok[0];
    }
}
