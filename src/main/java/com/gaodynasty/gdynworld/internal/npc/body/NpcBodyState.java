package com.gaodynasty.gdynworld.internal.npc.body;

import com.gaodynasty.gdynworld.api.script.BodyLayout;
import com.gaodynasty.gdynworld.api.script.BodyTrail;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.phys.AABB;

import java.util.List;

/** 一个 NPC 的体节：排法、部件、走过的路、这一刻的位置。两端各一份，每刻按同样的方法更新。 */
public final class NpcBodyState {
    private final BodyLayout layout;
    private final NpcPart[] parts;
    private final BodyLayout.Pose[] poses;
    private final BodyTrail trail;

    public NpcBodyState(GdynNpc npc, BodyLayout layout, int baseId) {
        this.layout = layout;
        List<BodyLayout.Segment> segs = layout.segments();
        int n = Math.min(64, segs.size());
        parts = new NpcPart[n];
        poses = new BodyLayout.Pose[n];
        for (int i = 0; i < n; i++) {
            BodyLayout.Segment s = segs.get(i);
            parts[i] = new NpcPart(npc, i, s.name(), s.width(), s.height(), s.damage());
            parts[i].setId(baseId + i);
            poses[i] = new BodyLayout.Pose();
        }
        trail = new BodyTrail(layout.trailLength());
        tick(npc);
        for (NpcPart p : parts) {
            p.setOldPosAndRot();
        }
    }

    public BodyLayout layout() {
        return layout;
    }

    public NpcPart[] parts() {
        return parts;
    }

    public BodyLayout.Pose[] poses() {
        return poses;
    }

    /** 每刻：记路、排节、把部件挪过去（旧位置留给插值）。 */
    public void tick(GdynNpc npc) {
        trail.record(npc.position(), npc.yBodyRot);
        try {
            layout.place(npc, trail, poses);
        } catch (RuntimeException e) {
            return;   // 脚本的排法出错：这一刻不动
        }
        for (int i = 0; i < parts.length; i++) {
            NpcPart p = parts[i];
            BodyLayout.Pose q = poses[i];
            p.setOldPosAndRot();
            p.setPos(q.x, q.y, q.z);
            p.setYRot(q.yaw);
            p.setXRot(q.pitch);
        }
    }

    /** 本体加所有节的范围（视锥裁剪用：头出了屏幕尾巴还在也要画）。 */
    public AABB bounds(AABB own) {
        AABB out = own;
        for (NpcPart p : parts) {
            out = out.minmax(p.getBoundingBox());
        }
        return out;
    }
}
