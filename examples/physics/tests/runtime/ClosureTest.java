package runtime;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.script.*;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.phys.Vec3;
import java.util.List;

public class ClosureTest extends ScriptTest {
    @Coroutine private int number() {
        Co.sleep(3);
        return 17;
    }

    @Coroutine(checkpoints={"first","second"})
    private static int pair() {
        Co.sleep(1);
        Co.sleep(1);
        return 5;
    }

    private int mark(int[] calls) { return ++calls[0]; }

    @Test(timeout=60) @Coroutine
    public void expressions(TestSite t) {
        int[] calls={0};
        long sum=4_000_000_000L + mark(calls) + pair() + number();
        t.expect("wide operand and stable receiver",sum==4_000_000_023L && calls[0]==1);
        var text=new StringBuilder("start");
        text.append(pair()).append(number());
        t.expect("receiver across suspension",text.toString().equals("start517"));
        double value=1.25+pair()*2.5;
        t.expect("double on operand stack",value).near(13.75,.0001);
    }

    @Test(timeout=60) @Coroutine
    public void scope(TestSite t) {
        CoScope group=Co.own(Coroutines.scope(t.level()));
        Task<Integer> old=group.async("value",this::number);
        Task<Integer> next=group.async("value",this::number);
        t.expect("replaced task cancelled",old.status()==Task.State.CANCELLED);
        group.pause();
        Co.sleep(5);
        t.expect("scope paused",next.status()==Task.State.PAUSED);
        group.resume();
        int n=Co.await(next);
        t.expect("typed result",n==17);
        Co.sleep(1);
        t.expect("finished jobs released",group.active().isEmpty());
    }

    @Test(timeout=60) @Coroutine
    public void batches(TestSite t) {
        Cell<Integer> count=new Cell<>("closure:count",0);
        int[] seen={0,0};
        Co.own(count.changes().on(v->{ seen[0]++; seen[1]=v; }));
        Cell.batch(()->{
            count.set(2);
            Cell.batch(()->count.set(3));
            count.set(0);
        });
        Co.sleep(2);
        t.expect("net zero batch",seen[0]==0);
        Cell.batch(()->{ count.set(1); count.set(5); });
        Co.sleep(2);
        t.expect("only final value",seen[0]==1 && seen[1]==5);
    }

    @Test(timeout=100) @Coroutine
    public void contact(TestSite t) {
        var body=Bodies.create(this,t.level(),Colliders.box(1,1,1))
                .at(t.at(0,2,0)).material(.6,0).spawn();
        var phases=new java.util.ArrayList<Bodies.Contact>();
        Co.own(Bodies.CONTACT.on(c->{
            if(c.body()==body && c.other()==null) phases.add(c);
        }));
        Co.sleep(30);
        t.expect("ground load began",!phases.isEmpty() && phases.getFirst().phase()==Bodies.Phase.BEGIN);
        t.expect("positive sustained load",phases.stream().anyMatch(c->c.phase()==Bodies.Phase.STAY && c.impulse()>0));
        if(!phases.isEmpty()) {
            var first=phases.getFirst();
            t.expect("normal points to ground",first.normal().y<-.9);
            t.expect("local bottom face",first.localPoint().y).near(-.5,.05);
        }
        body.teleport(t.at(0,6,0),new org.joml.Quaterniond());
        body.velocity(Vec3.ZERO,Vec3.ZERO);
        Co.sleep(5);
        t.expect("separation ended load",!phases.isEmpty() && phases.getLast().phase()==Bodies.Phase.END
                && phases.getLast().impulse()==0);
    }

    @Test
    public void historicalRay(TestSite t) {
        var origin=t.at(0,4,0);
        var body=Bodies.create(this,t.level(),Colliders.box(1,1,1)).at(origin).gravityScale(0).spawn();
        try (var history=com.gaodynasty.gdynworld.api.physics.BodyHistory.track(this,body,6)) {
            int tick=t.level().getServer().getTickCount();
            body.teleport(origin.add(3,0,0),new org.joml.Quaterniond());
            var from=origin.add(0,0,2);
            var to=origin.add(0,0,-2);
            var hit=history.ray(tick,from,to);
            t.expect("snapshot retained",hit!=null);
            if (hit!=null) t.expect("historic face",hit.localPoint().z).near(.5,.0001);
            t.expect("future rejected",history.ray(tick+1,from,to)==null);
            t.expect("live pose unchanged",body.position().distanceTo(origin.add(3,0,0))).near(0,.0001);
        } finally {
            body.close();
        }
    }

    @Test(timeout=400) @Coroutine
    public void dimensionDoor(TestSite t) {
        var target=t.level().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        if (target==null || target==t.level()) throw new IllegalStateException("Requires isolated overworld and nether");
        var center=t.at(0,4,0);
        var up=new Vec3(0,1,0);
        var in=Portals.open(t.level(),center,new Vec3(0,0,1),up,4,4);
        var out=Portals.open(target,new Vec3(136,192,136),new Vec3(1,0,0),up,4,4);
        if (in!=null) Co.own(in::close);
        if (out!=null) Co.own(out::close);
        if (in==null || out==null) throw new IllegalStateException("Enable portals for this test");
        in.link(out);
        t.expect("reciprocal portals",out.equals(in.other()) && in.equals(out.other()));
        int attempts=0;
        while (!target.isPositionEntityTicking(net.minecraft.core.BlockPos.containing(out.center())) && attempts++<160)
            Co.sleep(2);
        t.expect("exit loaded",target.isPositionEntityTicking(net.minecraft.core.BlockPos.containing(out.center())));
        var cell=net.minecraft.core.BlockPos.ZERO;
        var block=net.minecraft.world.level.block.Blocks.IRON_BLOCK;
        var body=Bodies.create(this,t.level()).at(center.add(0,0,1))
                .blocks(new Colliders.Pose(new Vec3(-.5,-.5,-.5)),java.util.Map.of(cell,block.defaultBlockState()))
                .gravityScale(0).velocity(new Vec3(0,0,-8),new Vec3(0,0,-1)).spawn();
        var id=body.id();
        var rider=t.spawn(net.minecraft.world.entity.EntityType.SHEEP,0,5,1);
        rider.setNoAi(true);
        var riderId=rider.getUUID();
        Co.own(()->{
            var there=target.getEntity(riderId);
            if (there!=null) there.discard();
            if (!rider.isRemoved()) rider.discard();
        });
        var seat=new Vec3(0,.55,0);
        t.expect("rider mounted",com.gaodynasty.gdynworld.api.physics.Seats.sit(rider,body,seat));
        int[] arrivals={0};
        boolean[] carried=new boolean[4];
        Co.own(Bodies.TRANSFERRED.on(e->{
            if (!e.portal() || !e.root().id().equals(id)) return;
            arrivals[0]++;
            var moved=e.root();
            try {
                var passenger=com.gaodynasty.gdynworld.api.physics.Seats.rider(moved,seat);
                carried[3]=passenger!=null && passenger.level()==target && passenger.getUUID().equals(riderId);
                carried[0]=moved.velocity().x>7;
                carried[1]=moved.spin().x>.8;
                carried[2]=moved.pieces().size()==1 && moved.pieces().getFirst().get(cell).is(block);
            } finally {
                moved.close();
            }
        }));
        Co.sleep(16);
        t.expect("single arrival",arrivals[0]==1);
        t.expect("velocity turned",carried[0]);
        t.expect("spin turned",carried[1]);
        t.expect("piece retained",carried[2]);
        t.expect("same rider and seat",carried[3]);
        t.expect("source retired",!body.active() && Bodies.find(t.level(),id)==null);
        t.expect("no duplicate",Bodies.find(target,id)==null);
    }

    @Test
    public void projection(TestSite t) {
        var at=new Colliders.Pose(new Vec3(10,3,-4));
        var sphere=Colliders.sphere(1);
        t.expect("sphere distance",sphere.nearest(at,at.world(new Vec3(3,4,0))).distance()).near(4,1e-6);
        t.expect("inside",sphere.nearest(at,at.position()).distance()).near(0,1e-6);
        var tetra=Colliders.convex(List.of(Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,1,0),new Vec3(0,0,1)));
        var hit=tetra.nearest(at,at.world(new Vec3(1,1,1)));
        t.expect("triangle face",hit.distance()).near(2/Math.sqrt(3),1e-5);
        t.expect("edge",tetra.nearest(at,at.world(new Vec3(.5,-1,0))).distance()).near(1,1e-5);
    }
}
