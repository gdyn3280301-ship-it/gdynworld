package friends.myh;

import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.GlbEquipment;

/** 与 AtlasBodyClient 和 AtlasStaffClient 并用，保留各自的动画和第一人称逻辑。 */
public final class AtlasGrips extends ClientScript {
    @Override public void init() {
        String body="myh:atlas_body_model";
        GlbEquipment.actorRoot(body,true);
        // AtlasStaffLook 已给法杖加了 X +90°，在手腕空间抵消，保留原缩放。
        GlbEquipment.bindModel("myh:atlas_staff_model",body,"hand_r",0,0,0,-90,0,0);
        // AtlasBody 自带 Y 180°。静止手腕的局部坐标经 X -90° 对齐原版物品轴。
        GlbEquipment.bind(body,GlbEquipment.Slot.RIGHT_HAND,"hand_r",0,0,0,-90,0,0,1);
        GlbEquipment.bind(body,GlbEquipment.Slot.LEFT_HAND,"hand_l",0,0,0,-90,0,0,1);
    }
}
