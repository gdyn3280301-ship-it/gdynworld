package core.kit;

import com.gaodynasty.gdynworld.api.script.ScriptPart;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.WeakHashMap;

/** Per-player consecutive interactions. Changing machine, local space or recipe restarts the count.
 * Pass a stable immutable key, never the player or a mutable ItemStack. */
public final class ProgressPart<K> extends ScriptPart {
    private record Step<K>(WeakReference<ServerLevel> level, BlockPos pos, K key, int count) {}
    private final WeakHashMap<ServerPlayer, Step<K>> steps = new WeakHashMap<>();
    private final int required;

    public ProgressPart(int required) {
        if (required < 1) throw new IllegalArgumentException("Expected positive count");
        this.required = required;
    }
    public int advance(ServerPlayer player, ServerLevel level, BlockPos pos, K key) {
        Step<K> old = steps.get(player);
        boolean same = old != null && old.level.get() == level && old.pos.equals(pos) && Objects.equals(old.key, key);
        int count = same ? old.count + 1 : 1;
        if (count >= required) reset(player);
        else steps.put(player, new Step<>(same ? old.level : new WeakReference<>(level), pos.immutable(), key, count));
        return count;
    }
    public int required() { return required; }
    public void reset(ServerPlayer player) { steps.remove(player); }
    @Override public void onDetach(Object owner) { steps.clear(); }
}
