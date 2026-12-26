package com.gaodynasty.gdynworld.api.physics;

import java.util.ArrayList;
import java.util.function.Consumer;

/**
 * 由脚本持有的旋转传动树。每个接合分量只有一个自由度，拓扑或惯量改变时才重新投影角动量。
 * 不注册全局任务。服务端主线程每刻调用 step(.05)，角度用弧度，时间用秒，长度用格。
 * drive 是有向扭矩，load 是只耗能的负载。扭矩和负载持续至下次设置。脚本卸载前停止外接车轮。
 */
public final class Transmission {
    private final ArrayList<Shaft> order = new ArrayList<>();
    private final ArrayList<Group> groups = new ArrayList<>();
    private final ArrayList<Shaft> motors = new ArrayList<>();
    private boolean dirty;
    private int rated;
    private Consumer<Shaft> failure;

    private static final class Group {
        double angle, speed, inertia, torque, drag, load, acceleration;
    }

    public Transmission onBreak(Consumer<Shaft> listener) { failure=listener; return this; }

    /** 独立的输入轴或飞轮，惯量单位为质量单位·格²。 */
    public Shaft shaft(double inertia) { return new Shaft(null,1,inertia); }

    public final class Shaft {
        private final Shaft parent;
        private Group group;
        private double ratio, scale=1, offset, inertia, drive, drag, load, reaction, stress;
        private double rating=Double.POSITIVE_INFINITY;
        private boolean engaged=true, broken;
        private Joints.Wheel wheel;
        private double radius, limit;

        private Shaft(Shaft parent, double ratio, double inertia) {
            this.parent=parent;
            this.ratio=ratio;
            this.inertia=positive(inertia);
            if (!Double.isFinite(ratio) || ratio==0) throw new IllegalArgumentException("Invalid ratio");
            order.add(this);
            dirty=true;
        }

        /** 子轴角速度 / 父轴角速度。直连为 1，反转为负，皮带可填正比。 */
        public Shaft branch(double ratio, double inertia) { return new Shaft(this,ratio,inertia); }

        public Shaft gear(int driverTeeth, int drivenTeeth, double inertia) {
            return branch(-positive(driverTeeth)/positive(drivenTeeth),inertia);
        }

        public Shaft shift(double ratio) {
            if (parent==null || ratio==0 || !Double.isFinite(ratio)) throw new IllegalArgumentException("Invalid ratio");
            if (this.ratio!=ratio) { this.ratio=ratio; dirty=true; }
            return this;
        }

        public Shaft clutch(boolean connected) {
            if (parent==null || broken && connected) throw new IllegalStateException("No working clutch");
            if (engaged!=connected) { engaged=connected; dirty=true; }
            return this;
        }

        public Shaft rating(double maxTorque) {
            if (parent==null) throw new IllegalStateException("No upstream shaft");
            positive(maxTorque);
            if (!Double.isFinite(rating)) rated++;
            rating=maxTorque;
            return this;
        }

        public boolean broken() { return broken; }
        public double speed() { rebuild(); return scale*group.speed; }
        public double angle() { rebuild(); return offset+scale*group.angle; }
        public double angle(double seconds) { return angle()+speed()*finite(seconds); }
        public double availableTorque() { rebuild(); return group.torque/scale; }
        public double reflectedInertia() { rebuild(); return group.inertia/(scale*scale); }

        public Shaft drive(double torque) {
            finite(torque);
            if (!dirty) group.torque+=(torque-drive)*scale;
            drive=torque;
            return this;
        }

        public Shaft load(double resistance) {
            if (finite(resistance)<0) throw new IllegalArgumentException("Negative resistance");
            if (!dirty) group.load+=(resistance-load)*Math.abs(scale);
            load=resistance;
            return this;
        }

        public Shaft damping(double coefficient) {
            if (finite(coefficient)<0) throw new IllegalArgumentException("Negative damping");
            if (!dirty) group.drag+=(coefficient-drag)*scale*scale;
            drag=coefficient;
            return this;
        }

        /** 连接一个车轮，读取上刻实际驱动力矩作为反力。半径与创建车轮时一致。 */
        public Shaft wheel(Joints.Wheel target, double radius, double maxTorque) {
            positive(radius);
            positive(maxTorque);
            if (target==null || !target.active()) throw new IllegalArgumentException("Inactive wheel");
            for (Shaft s : motors) if (s!=this && s.wheel==target) throw new IllegalArgumentException("Wheel already connected");
            disconnect();
            this.radius=radius;
            this.limit=maxTorque;
            wheel=target;
            motors.add(this);
            return this;
        }

        public void disconnect() {
            if (wheel==null) return;
            if (wheel.active()) wheel.drive(0,0);
            motors.remove(this);
            wheel=null;
            reaction=0;
        }
    }

    private static double finite(double x) {
        if (!Double.isFinite(x)) throw new IllegalArgumentException("Non-finite transmission value");
        return x;
    }

    private static double positive(double x) {
        if (finite(x)<=0) throw new IllegalArgumentException("Expected a positive value");
        return x;
    }

    private void rebuild() {
        if (!dirty) return;
        groups.clear();
        for (Shaft s : order) {
            double previous=s.group==null ? 0 : s.group.speed*s.scale;
            if (s.group!=null) s.offset+=s.group.angle*s.scale;
            if (s.parent==null || !s.engaged) {
                s.group=new Group();
                groups.add(s.group);
                s.scale=1;
            } else {
                s.group=s.parent.group;
                s.scale=s.parent.scale*s.ratio;
            }
            Group g=s.group;
            double r=s.scale;
            g.inertia+=positive(s.inertia*r*r);
            g.speed+=previous*s.inertia*r;
            g.torque+=s.drive*r;
            g.drag+=s.drag*r*r;
            g.load+=s.load*Math.abs(r);
        }
        for (Group g : groups) g.speed/=g.inertia;
        dirty=false;
    }

    /** 无额定断裂限制时，稳定拓扑每步只遍历独立分量与接入的车轮。 */
    public void step(double seconds) {
        positive(seconds);
        rebuild();
        for (int i=motors.size()-1;i>=0;i--) {
            Shaft s=motors.get(i);
            if (!s.wheel.active()) { s.disconnect(); continue; }
            s.reaction=s.wheel.driveTorque();
            s.group.torque-=s.reaction*s.scale;
        }
        for (int i=0;i<groups.size();i++) {
            Group g=groups.get(i);
            double v=g.speed, momentum=g.inertia*v+seconds*g.torque;
            double net=Math.max(0, Math.abs(momentum)-seconds*Math.max(0,g.load));
            g.speed=Math.copySign(net,momentum)/(g.inertia+seconds*Math.max(0,g.drag));
            g.acceleration=(g.speed-v)/seconds;
            g.angle+=(g.speed+v)*.5*seconds;
        }
        for (int i=0;i<motors.size();i++) {
            Shaft s=motors.get(i);
            s.group.torque+=s.reaction*s.scale;
            s.wheel.drive(s.group.speed*s.scale*s.radius,s.limit/s.radius);
        }
        if (rated>0) checkStress();
    }

    private void checkStress() {
        for (int i=0;i<order.size();i++) {
            Shaft s=order.get(i);
            double speed=s.group.speed*s.scale;
            double sign=speed==0 ? Math.signum(s.group.torque*s.scale) : Math.signum(speed);
            double load=s.load;
            if (speed==0 && s.group.load>0) load*=Math.min(1,Math.abs(s.group.torque)/s.group.load);
            s.stress=s.inertia*s.group.acceleration*s.scale+s.drag*speed+sign*load-s.drive+s.reaction;
        }
        Shaft worst=null;
        double overload=1;
        for (int i=order.size()-1;i>=0;i--) {
            Shaft s=order.get(i);
            if (s.parent==null || !s.engaged) continue;
            s.parent.stress+=s.stress*s.ratio;
            double fraction=Math.abs(s.stress)/s.rating;
            if (fraction>overload) { worst=s; overload=fraction; }
        }
        if (worst!=null) {
            worst.broken=true;
            worst.clutch(false);
            rated--;
            if (failure!=null) failure.accept(worst);
        }
    }
}
