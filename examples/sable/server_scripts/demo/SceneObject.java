package demo;

import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.physics.PartRay;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.UUID;

/** One transient world object. Server thread only. Physics is optional. */
public abstract class SceneObject implements AutoCloseable {
    protected final ServerLevel level;
    protected final SceneStream stream;
    private final ArrayList<Handle> handles=new ArrayList<>();
    private SceneObjects host;
    private boolean closed;
    private int age;

    protected SceneObject(ServerLevel level) {
        this.level=level;
        stream=new SceneStream(level);
    }

    public final UUID id() { return stream.id(); }
    public final boolean active() { return host!=null && !closed; }
    public final void query(PartRay ray) { if(active()) stream.query(ray); }

    /** Only the closest part receives the action. Each template decides who may use it. */
    protected boolean interact(ServerPlayer player,PartRay.Hit hit) { return false; }

    /** Opt in only after checking the held tool and permissions. Null refuses capture. */
    protected ScenePointer.Drag press(ServerPlayer player,PartRay.Hit hit) { return null; }

    protected final <T extends Handle> T track(T handle) {
        if(!active()) {
            handle.close();
            throw new IllegalStateException("Inactive scene object");
        }
        handles.add(handle);
        return handle;
    }

    protected abstract void build(SceneObjects owner);
    /** Return false to retire before the next publication. */
    protected abstract boolean step(int age);

    final void start(SceneObjects owner) {
        if(closed || host!=null) throw new IllegalStateException("Already used");
        host=owner;
        try {
            build(owner);
        } catch(RuntimeException ex) {
            close();
            throw ex;
        }
    }

    final void advance() {
        if(!active()) return;
        if(!step(++age)) close();
        else if(active()) stream.publish();
    }

    @Override public final void close() {
        if(closed) return;
        closed=true;
        if(host!=null) host.forget(this);
        host=null;
        try {
            stream.close();
        } finally {
            for(int i=handles.size()-1;i>=0;i--) {
                try { handles.get(i).close(); }
                catch(RuntimeException ex) { ex.printStackTrace(); }
            }
            handles.clear();
        }
    }
}
