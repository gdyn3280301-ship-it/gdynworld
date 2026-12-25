package ui;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.client.PinyinSearch;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.client.ime.Imm32;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;

import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 输入法只在打字时接上；拼音能在创造栏里找到东西。 */
public class TypingTest extends ScriptTest {
    private static long window() { return Minecraft.getInstance().getWindow().getWindow(); }

    private static boolean on(TestSite t) {
        boolean[] r = {false};
        t.client(() -> r[0] = Imm32.attached(window()));
        return r[0];
    }

    private static void show(TestSite t, Supplier<Screen> s) { t.client(() -> Minecraft.getInstance().setScreen(s.get())); }

    /** 光标报到哪了。 */
    private static void caret(TestSite t, String name) {
        int[][] at = {null};
        t.client(() -> at[0] = Imm32.placed(window()));
        t.note("caret " + name, at[0] == null ? "none" : at[0][0] + "," + at[0][1]);
        t.expect("caret inside window: " + name, at[0] != null && at[0][0] > 0 && at[0][1] > 0);
    }

    @Test(timeout = 1200)
    @Coroutine
    public void inputMethod(TestSite t) {
        if (t.eye() == null) return;
        t.expect("system calls work", Imm32.works());
        show(t, () -> null);
        sleep(4);
        t.expect("off while playing", !on(t));

        show(t, () -> new ChatScreen(""));
        sleep(4);
        t.expect("on in chat", on(t));
        caret(t, "chat");
        Boolean[] mode = {null, null};
        t.client(() -> mode[0] = Imm32.nativeMode(window()));
        t.client(() -> ((EditBox) Minecraft.getInstance().screen.getFocused()).setValue("/time"));
        sleep(6);
        t.client(() -> mode[1] = Imm32.nativeMode(window()));
        // 窗口一直没有真的焦点，这里只能看状态写进去了没有
        t.note("chinese layout, chinese mode in chat, in a command", Imm32.chinese() + ", " + mode[0] + ", " + mode[1]);
        if (Boolean.TRUE.equals(mode[0])) t.expect("commands start in english", Boolean.FALSE.equals(mode[1]));
        t.screenShot("chat");

        show(t, () -> new InventoryScreen(Minecraft.getInstance().player));
        sleep(4);
        t.expect("off in the inventory", !on(t));

        show(t, () -> new BookEditScreen(Minecraft.getInstance().player, new ItemStack(Items.WRITABLE_BOOK), InteractionHand.MAIN_HAND) {
            @Override public boolean isPauseScreen() { return false; }   // 暂停了测试就不走了
        });
        sleep(4);
        t.expect("on in a book", on(t));
        caret(t, "book");

        show(t, () -> new SignEditScreen(new SignBlockEntity(BlockPos.containing(Minecraft.getInstance().player.position()), Blocks.OAK_SIGN.defaultBlockState()) {
            @Override public boolean playerIsTooFarAwayToEdit(java.util.UUID who) { return false; }
        }, true, false));
        sleep(4);
        t.expect("on at a sign", on(t));
        caret(t, "sign");

        // 自己的界面库：点进输入框才接上
        t.client(() -> Ui.open(new Fields()));
        sleep(5);
        t.expect("off before the field has focus", !on(t));
        t.expect("clicked", UiTest.click(t, n -> n.type.equals("textfield")));
        sleep(4);
        t.expect("on in our own field", on(t));
        caret(t, "field");
        t.expect("clicked number", UiTest.click(t, n -> n.type.equals("numberfield")));
        sleep(4);
        t.expect("off in a number field", !on(t));

        show(t, () -> null);
        sleep(4);
        t.expect("off again after closing", !on(t));

        t.client(() -> GdynClientConfig.setImeControl(false));
        sleep(4);
        t.expect("back to the system when turned off", on(t));
        t.client(() -> GdynClientConfig.setImeControl(true));
        sleep(4);
        t.expect("off once more", !on(t));
    }

    /** 按键打开界面时，跟着来的那个字不进输入框；后面打的字照常进。 */
    @Test(timeout = 600)
    @Coroutine
    public void leak(TestSite t) {
        if (t.eye() == null) return;
        String[] got = {null, null, null};
        t.client(() -> {
            var mc = Minecraft.getInstance();
            try {
                var type = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("charTyped", long.class, int.class, int.class);
                type.setAccessible(true);
                mc.setScreen(new Screen(Component.empty()) {
                    @Override public boolean keyPressed(int key, int scan, int mods) {
                        mc.setScreen(new ChatScreen(""));
                        return true;
                    }
                });
                mc.keyboardHandler.keyPress(window(), 75, 0, 1, 0);
                type.invoke(mc.keyboardHandler, window(), (int) 'k', 0);
                got[0] = ((EditBox) mc.screen.getFocused()).getValue();
                mc.keyboardHandler.keyPress(window(), 75, 0, 1, 0);
                type.invoke(mc.keyboardHandler, window(), (int) '、', 0);
                got[1] = ((EditBox) mc.screen.getFocused()).getValue();
                type.invoke(mc.keyboardHandler, window(), (int) '、', 0);
                got[2] = ((EditBox) mc.screen.getFocused()).getValue();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            mc.setScreen(null);
        });
        t.expect("the opening key is dropped: " + got[0], "".equals(got[0]));
        t.expect("chinese slash starts a command: " + got[1], "/".equals(got[1]));
        t.expect("later ones stay: " + got[2], "/、".equals(got[2]));
    }

    @Test(timeout = 2400)
    @Coroutine
    public void creativeSearch(TestSite t) {
        if (t.eye() == null) return;
        var mc = Minecraft.getInstance();
        t.client(() -> {
            language("zh_cn");
            var p = mc.player;
            var registries = mc.level.registryAccess();
            CreativeModeTabs.tryRebuildTabContents(p.connection.enabledFeatures(), true, registries);
            var items = List.copyOf(CreativeModeTabs.searchTab().getDisplayItems());
            p.connection.searchTrees().updateCreativeTooltips(registries, items);
        });
        t.client(() -> mc.player.connection.searchTrees().creativeNameSearch());
        for (String q : List.of("hongshihuoba", "hshb", "hongshihb", "红shi", "红石火把", "redstone_torch")) {
            var found = search(t, q);
            boolean torch = found.stream().anyMatch(s -> s.is(Items.REDSTONE_TORCH));
            t.note(q, found.size() + (torch ? " with torch" : " without torch"));
            if (!q.contains("_")) t.expect(q, torch);
        }
        t.expect("anchor by both readings", search(t, "chongshengmao").stream().anyMatch(s -> s.is(Items.RESPAWN_ANCHOR)));
        t.expect("namespace still works", search(t, "minecraft:hshb").stream().anyMatch(s -> s.is(Items.REDSTONE_TORCH)));
        t.expect("nonsense finds nothing", search(t, "qqxxzz").isEmpty());
        double[] ms = {0, 0};
        int[] all = {0};
        t.client(() -> {
            all[0] = CreativeModeTabs.searchTab().getDisplayItems().size();
            var tree = mc.player.connection.searchTrees().creativeNameSearch();
            for (int r = 0; r < 60; r++) for (String q : List.of("h", "hs", "hongshi", "shengmao", "zzz")) {
                long a = System.nanoTime();
                tree.search(q);
                double d = (System.nanoTime() - a) / 1e6;
                if (r < 30) continue;
                ms[0] += d / 150;
                ms[1] = Math.max(ms[1], d);
            }
        });
        t.note("creative items", all[0]);
        t.note("search ms, mean and worst", String.format(Locale.ROOT, "%.3f %.3f", ms[0], ms[1]));
        t.expect("worst search ms", ms[1]).below(8);

        var before = t.eye().gameMode.getGameModeForPlayer();
        t.eye().setGameMode(GameType.CREATIVE);
        sleep(5);
        t.client(() -> mc.setScreen(new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(), true)));
        sleep(5);
        t.client(() -> {
            try {
                var select = CreativeModeInventoryScreen.class.getDeclaredMethod("selectTab", net.minecraft.world.item.CreativeModeTab.class);
                select.setAccessible(true);
                select.invoke(mc.screen, CreativeModeTabs.searchTab());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            for (char c : "hshb".toCharArray()) mc.screen.charTyped(c, 0);
        });
        sleep(5);
        t.expect("input method on in the search tab", !Imm32.works() || on(t));
        t.screenShot("creative hshb");
        t.expect("script entry", PinyinSearch.matches("红石火把", "hshb") && !PinyinSearch.matches("红石火把", "lan"));
        t.client(() -> {
            mc.setScreen(null);
            language("en_us");
        });
        t.eye().setGameMode(before);
    }

    private static List<ItemStack> search(TestSite t, String q) {
        List<ItemStack>[] out = new List[1];
        t.client(() -> out[0] = Minecraft.getInstance().player.connection.searchTrees().creativeNameSearch().search(q));
        return out[0];
    }

    /** 只换字，不重载别的资源。 */
    private static void language(String code) {
        var mc = Minecraft.getInstance();
        mc.getLanguageManager().setSelected(code);
        mc.getLanguageManager().onResourceManagerReload(mc.getResourceManager());
    }

    public static class Fields extends View {
        private final UiState<String> text = new UiState<>("");
        private final UiState<Double> number = new UiState<>(1.0);

        @Override
        protected void build(Build ui) {
            ui.column().width(240).height(120).padding(12).gap(8).build(() -> {
                ui.textField(text).widthPercent(100);
                ui.numberField(number, 0, 10, 1).widthPercent(100);
            });
        }
    }
}
