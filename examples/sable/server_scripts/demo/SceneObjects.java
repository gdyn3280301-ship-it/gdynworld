package demo;

import com.gaodynasty.gdynworld.api.script.DimensionScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import com.gaodynasty.gdynworld.api.physics.PartRay;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.UUID;

/** One registry per loaded dimension. Only the server thread accesses it. */
@Script(defaultOn=true)
public final class SceneObjects extends DimensionScript {
    private static final IdentityHashMap<ServerLevel,SceneObjects> HOSTS=new IdentityHashMap<>();
    private final LinkedHashMap<UUID,SceneObject> live=new LinkedHashMap<>();
    private final ArrayList<SceneObject> ticking=new ArrayList<>();
    private final ScenePointer pointer=new ScenePointer();

    public static SceneObjects in(ServerLevel level) { return HOSTS.get(level); }
    public SceneObject find(UUID id) { return live.get(id); }
    public boolean any(java.util.function.Predicate<SceneObject> test) {
        for(var object:live.values()) if(test.test(object)) return true;
        return false;
    }

    public enum Result { MISS, BLOCKED, USED }

    /** Submit every live group to the same clipped ray. No per-query list allocation. */
    public PartRay.Hit pick(PartRay ray) {
        for(var object:live.values()) object.query(ray);
        return ray.hit();
    }

    /** Read the nearest visible part and face without triggering its interaction. */
    public PartRay.Hit aim(ServerPlayer player) {
        if(live.isEmpty() || in(player.serverLevel())!=this || !player.isAlive() || player.isSpectator()) return null;
        return pick(PartRay.look(player,1));
    }

    /** A rejected foreground part still blocks actions on everything behind it. */
    public Result interact(ServerPlayer player) {
        if(in(player.serverLevel())!=this || !player.isAlive() || player.isSpectator())
            return Result.BLOCKED;
        if(live.isEmpty()) return Result.MISS;
        var hit=aim(player);
        if(hit==null) return Result.MISS;
        var target=find(hit.scene());
        if(target==null || !target.active()) return Result.BLOCKED;
        try {
            return target.interact(player,hit) ? Result.USED : Result.BLOCKED;
        } catch(RuntimeException ex) {
            ex.printStackTrace();
            return Result.BLOCKED;
        }
    }

    @Override public void onAttach(ServerLevel level) {
        HOSTS.put(level,this);
        if(level!=null) own(com.gaodynasty.gdynworld.api.script.ScriptEvents.client(ScenePointer.CHANNEL).on(event->{
            if(event.player().serverLevel()==level) pointer.input(this,event.player(),event.data());
        }));
    }

    public <T extends SceneObject> T spawn(T object) {
        if(in(object.level)!=this) throw new IllegalArgumentException("Wrong or detached dimension");
        object.start(this);
        if(object.active()) live.put(object.id(),object);
        return object;
    }

    void forget(SceneObject object) {
        live.remove(object.id(),object);
        pointer.cancelObject(object);
    }

    @Update(interval=1)
    public void update(ServerLevel level) {
        pointer.advance(this,level);
        if(live.isEmpty()) return;
        // A step may close another object or spawn a new one for the next tick.
        for(var object:live.values()) ticking.add(object);
        try {
            for(var object:ticking) {
                try { object.advance(); }
                catch(RuntimeException ex) {
                    retire(object);
                    ex.printStackTrace();
                }
            }
        } finally { ticking.clear(); }
    }

    private void retire(SceneObject object) {
        try { object.close(); }
        catch(RuntimeException ex) { ex.printStackTrace(); }
    }

    @Override public void onDetach(ServerLevel level) {
        HOSTS.remove(level,this);
        while(!live.isEmpty()) retire(live.firstEntry().getValue());
    }
}
