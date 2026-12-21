package demo;

import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.physics.PartRay;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.UUID;

/** One transient world object. Server thread only. Physics is optional. */
public abstract class SceneObject implements AutoCloseable {
    protected boolean intersectsPart(com.gaodynasty.gdynworld.api.physics.Colliders.Shape shape,
                                     com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose) { return false; }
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

    /** Opt in per object. Geometry lives in the owning script. */
    protected void targets(java.util.function.Consumer<SceneImpacts.Target> sink) {}
    protected void onImpact(SceneImpacts.Hit hit) {}

    private boolean select,buildSurface;
    protected final void buildable(boolean enabled) { buildSurface=enabled; flags(); }
    final boolean canBuild() { return buildSurface; }
    protected boolean placeBlock(ServerPlayer player,PartRay.Hit hit,net.minecraft.world.InteractionHand hand,int token) { return false; }
    protected boolean usePart(ServerPlayer player,PartRay.Hit hit,net.minecraft.world.InteractionHand hand) {
        return interact(player,hit);
    }
    final com.gaodynasty.gdynworld.api.physics.SpatialNode partNode(String key) { return stream.node(key); }
    private double durability;
    private String templateItem;
    private final java.util.Map<String,Double> damage=new java.util.HashMap<>();
    private void flags() { stream.actions((select?1:0)|(durability>0?2:0)|(templateItem!=null?4:0)|(buildSurface?8:0)); }
    protected final void selectable(boolean enabled) { select=enabled; flags(); }
    /** Zero disables mining. Positive values are hit points per part. */
    protected final void breakable(double hp) {
        if(!Double.isFinite(hp) || hp<0) throw new IllegalArgumentException("Invalid durability");
        durability=hp;
        flags();
    }
    /** Server-selected script or vanilla item ID. Null disables pick. */
    protected final void pickable(String item) { templateItem=item; flags(); }
    protected String templateItem(String key) { return templateItem; }
    /** Return a vanilla reference state to opt into continuous mining instead of melee damage. */
    protected net.minecraft.world.level.block.state.BlockState miningMaterial(String key) { return null; }
    void miningStage(String key,int stage) {
        if(!active() || stream.node(key)==null) return;
        double prior=damage.getOrDefault(key,0d);
        stream.cracks(key,Math.max(stage,prior<=0?0:Math.min(3,1+(int)(prior*3/durability(key)))));
    }
    protected double durability(String key) { return durability; }
    protected void onBroken(SceneImpacts.Hit hit) { close(); }
    protected final void forgetDamage(String key) { damage.remove(key); }
    final boolean canBreak() { return durability>0; }
    private net.minecraft.world.item.Item item(String key) {
        return templateItem==null?null:com.gaodynasty.gdynworld.api.script.ItemScript.itemOf(templateItem(key));
    }
    final void pick(ServerPlayer player,String key) {
        var type=item(key);
        if(type==null) return;
        var inventory=player.getInventory();
        var stack=new net.minecraft.world.item.ItemStack(type);
        int slot=inventory.findSlotMatchingItem(stack);
        if(slot>=0 && slot<9) inventory.selected=slot;
        else if(slot>=9) inventory.pickSlot(slot);
        else if(player.isCreative()) inventory.setPickedItem(stack);
        else return;
        player.inventoryMenu.broadcastChanges();
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(inventory.selected));
    }
    final void receive(SceneImpacts.Hit hit) {
        if(!active() || stream.node(hit.key())==null) return;
        onImpact(hit);
        if(!active() || !canBreak() || hit.strength()<=0 || stream.node(hit.key())==null) return;
        var point=hit.point();
        boolean instant=hit.kind()==SceneImpacts.Kind.MELEE && hit.owner() instanceof ServerPlayer p && p.isCreative();
        double max=durability(hit.key());
        double total=damage.merge(hit.key(),hit.strength(),Double::sum);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,point.x,point.y,point.z,5,.08,.08,.08,.05);
        if(!instant && total<max) {
            stream.cracks(hit.key(),Math.min(3,1+(int)(total*3/max)));
            return;
        }
        var drop=item(hit.key());
        forgetDamage(hit.key());
        onBroken(hit);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF,point.x,point.y,point.z,10,.16,.16,.16,.08);
        if(!instant && hit.kind()==SceneImpacts.Kind.MELEE && drop!=null && level.getGameRules().getBoolean(
                net.minecraft.world.level.GameRules.RULE_DOBLOCKDROPS))
            level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level,point.x,point.y,point.z,
                    new net.minecraft.world.item.ItemStack(drop)));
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
