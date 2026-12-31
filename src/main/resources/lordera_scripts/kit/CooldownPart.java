package core.kit;

import com.gaodynasty.gdynworld.api.script.ScriptPart;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;

/** One instance per action. Server ticks, per player session, no polling or global string keys. */
public final class CooldownPart extends ScriptPart {
    private final WeakHashMap<ServerPlayer,Integer> last = new WeakHashMap<>();
    private final int ticks;

    public CooldownPart(int ticks) {
        if (ticks < 1) throw new IllegalArgumentException("Expected positive ticks");
        this.ticks = ticks;
    }
    public int remaining(ServerPlayer player) {
        Integer start = last.get(player);
        if (start == null) return 0;
        long elapsed = Integer.toUnsignedLong(player.serverLevel().getServer().getTickCount() - start);
        return elapsed >= ticks ? 0 : ticks - (int) elapsed;
    }
    public boolean ready(ServerPlayer player) { return remaining(player) == 0; }
    public boolean tryStart(ServerPlayer player) {
        if (!ready(player)) return false;
        last.put(player, player.serverLevel().getServer().getTickCount());
        return true;
    }
    public void reset(ServerPlayer player) { last.remove(player); }
    @Override public void onDetach(Object owner) { last.clear(); }
}
