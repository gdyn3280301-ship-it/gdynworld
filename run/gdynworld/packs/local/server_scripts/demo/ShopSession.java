package demo;

import com.gaodynasty.gdynworld.api.ui.Synced;
import com.gaodynasty.gdynworld.api.ui.UiAction;
import com.gaodynasty.gdynworld.api.ui.UiSession;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 数据在服务端的小店：{@code new ShopSession().open(player)} 就打开。钱和价格只有服务端说了算，
 * 客户端那半是 {@code client_scripts/demo/ShopSessionView.java}，只管显示和点。
 */
public class ShopSession extends UiSession {
    public final Synced<Integer> money = synced(0);
    public final Synced<Integer> count = synced(1);
    /** 发一个数过去、客户端原样送回来，算来回多少刻。 */
    public final Synced<Integer> stamp = synced(0);
    public final Synced<Integer> delay = synced(-1);
    public Reason closed;
    private final int coins;

    public ShopSession(int coins) {
        super("demo:shop");
        this.coins = coins;
    }

    @Override
    protected void onOpen(ServerPlayer who) {
        money.set(coins);
        stamp.set(who.server.getTickCount());
    }

    @UiAction
    public void amount(ServerPlayer who, int n) {
        count.set(Math.clamp(n, 1, 16));
    }

    @UiAction
    public void buy(ServerPlayer who) {
        int cost = count.get() * 2;
        if (money.get() < cost) return;
        money.set(money.get() - cost);
        who.getInventory().placeItemBackInInventory(new ItemStack(Items.APPLE, count.get()));
    }

    @UiAction
    public void echo(ServerPlayer who, int sent) {
        if (sent == stamp.get()) delay.set(who.server.getTickCount() - sent);
    }

    @Override
    protected void onClose(ServerPlayer who, Reason reason) {
        closed = reason;
    }
}
