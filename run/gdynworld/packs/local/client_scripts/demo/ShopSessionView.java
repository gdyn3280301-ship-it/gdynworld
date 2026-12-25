package demo;

import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiLink;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;

/** 小店界面的客户端那半，数据来自服务端的 {@code demo.ShopSession}。 */
public class ShopSessionView extends ClientScript {
    @Override
    public void init() {
        Ui.session("demo:shop", Shop::new);
    }

    static class Shop extends View {
        private final UiLink link;
        private final UiState<Integer> money, stamp, delay;
        private final UiState<Integer> count;
        private int answered;

        Shop(UiLink link) {
            this.link = link;
            money = link.value("money", 0);
            stamp = link.value("stamp", 0);
            delay = link.value("delay", -1);
            count = link.edit("count", "amount", 1);
        }

        @Override
        protected void onTick() {
            if (stamp.peek() != answered && link.send("echo", stamp.peek())) answered = stamp.peek();
        }

        @Override
        protected void build(Build ui) {
            ui.window(new ItemStack(Items.APPLE).getHoverName()).width(260).build(() -> {
                ui.text("$" + money.get());
                ui.row().widthPercent(100).gap(6).center().build(() -> {
                    ui.button("-", () -> count.set(count.peek() - 1)).enabled(count.get() > 1);
                    ui.text("× " + count.get());
                    ui.button("+", () -> count.set(count.peek() + 1)).enabled(count.get() < 16);
                    ui.spacer();
                    ui.button("$" + count.get() * 2, () -> link.send("buy")).primary().enabled(!link.busy("buy") && money.get() >= count.get() * 2);
                });
                if (delay.get() >= 0) ui.text(delay.get() * 50 + " ms").muted();
            });
        }
    }
}
