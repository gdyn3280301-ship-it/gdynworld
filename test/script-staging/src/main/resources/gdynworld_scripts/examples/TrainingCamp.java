package examples;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.NpcData;
import com.gaodynasty.gdynworld.api.script.Ring;
import com.gaodynasty.gdynworld.api.script.Spot;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.nbt.CompoundTag;

import java.util.List;

/**
 * 建筑示例脚本「TrainingCamp」（挂到能住人的建筑上，比如基础小屋）：住进来的人每人各自训练，
 * 头像外的光圈是各自的进度；满了士气 +10。建筑上有一条「已训练」的自定义条；玩家走近能看到住户在里面站着、坐着。
 */
public class TrainingCamp extends BuildingScript {
    /** 训练一轮要多少秒。 */
    private static final int ROUND = 60;
    /** 这座建筑训练完的轮数（只是展示用，不存档）。 */
    private int trained;

    /** 每秒，建筑运作时：每个住户进度 +1（进度存在住户自己的数据里，跟着住户走）。 */
    @Update(interval = 20, whileWorking = true)
    public void train(BuildingInstance building) {
        for (NpcData r : Gdyn.Npcs.residentsOf(building)) {
            CompoundTag data = r.persistentData();
            int p = data.getInt("camp:progress") + 1;
            if (p >= ROUND) {
                p = 0;
                r.setMorale(r.morale() + 10);
                trained++;
            }
            data.putInt("camp:progress", p);
        }
    }

    /** 住户头像外的光圈：各自的训练进度。 */
    @Override
    public Ring residentRing(BuildingInstance building, CompoundTag resident) {
        int p = resident.getCompound("NeoForgeData").getInt("camp:progress");
        return Ring.of(p / (float) ROUND);
    }

    /** 单位面板里的条：训练完了几轮（满 10 显示满）。 */
    @Override
    public List<Bar> bars(BuildingInstance building) {
        return List.of(Bar.of("bar.TrainingCamp.trained", Math.min(trained, 10), 10, 0xFF34C759));
    }

    /** 住户待的位置（蓝图里的相对坐标）：一个站着，一个坐着。 */
    @Override
    public List<Spot> residentSpots(BuildingInstance building) {
        return List.of(Spot.stand(1.5, 1, 1.5, 0), Spot.sit(3.5, 1, 2.5, 90));
    }
}
