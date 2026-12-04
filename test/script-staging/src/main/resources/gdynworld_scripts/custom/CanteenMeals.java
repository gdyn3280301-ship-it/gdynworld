package custom;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.Button;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Ring;
import com.gaodynasty.gdynworld.api.script.Spot;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

public class CanteenMeals extends BuildingScript {
    private static final ResourceLocation CANTEEN = ResourceLocation.fromNamespaceAndPath("gdynworld", "builtin/canteen");
    private static final String HUNGER_TAG = "Hunger";
    private static final int MEAL_COLOR = 0xFFE8A849;
    // 坐姿的脚部原点放低，让模型落在阶梯座椅的低台阶上。
    private static final List<Spot> SEATS = List.of(
            Spot.sit(2.70, 0.75, 4.5, -90), Spot.sit(4.30, 0.75, 4.5, 90),
            Spot.sit(6.70, 0.75, 4.5, -90), Spot.sit(8.30, 0.75, 4.5, 90),
            Spot.sit(2.70, 0.75, 6.5, -90), Spot.sit(4.30, 0.75, 6.5, 90),
            Spot.sit(6.70, 0.75, 6.5, -90), Spot.sit(8.30, 0.75, 6.5, 90));

    private ServerLevel level;

    // ---- 参数（选中食堂时在单位面板左边调） ----
    /** 营业：关了就不接客（已经坐着的照常吃完）。 */
    @Param(order = 0)
    boolean open = true;
    /** 每 2 秒加多少饱食度。关门时没意义，所以藏起来。 */
    @Param(min = 0.5, max = 6, step = 0.5, when = "whenOpen", order = 1)
    double mealSize = 2.0;
    /** 菜单（选项）：盛宴每次加的饱食度翻倍。 */
    @Param(when = "whenOpen", order = 2)
    Menu menu = Menu.PLAIN;

    enum Menu { PLAIN, FEAST }

    Usable whenOpen(BuildingInstance building) {
        return open ? Usable.ready() : Usable.hidden();
    }

    /** 按钮：把在吃饭的人都请出去。没人时变灰。 */
    @Button(when = "hasDiners", order = 3)
    void sendOut(BuildingInstance building) {
        for (int i = building.residents().size() - 1; i >= 0; i--) {
            Housing.evict(level, building, i);
        }
    }

    Usable hasDiners(BuildingInstance building) {
        return Usable.when(!building.residents().isEmpty(), "param.CanteenMeals.sendOut.empty");
    }

    @Override
    public void onAttach(ServerLevel level, BuildingInstance building) {
        this.level = level;
    }

    @Override
    public boolean canResidentEnter(ServerLevel level, BuildingInstance building, GdynNpc npc) {
        // 与自动调度的半饱门槛一致，避免 NPC 走到门口才因饱食度被拒绝。
        return open && npc.hunger() < GdynNpc.MAX_HUNGER / 2;
    }

    /**
     * 供给：饱食度（上门）。饿了、背包里又没吃的 NPC 会被调度派来；到了门口就请它入座，坐下后慢慢吃饱（见 serveMeals），吃饱自己出来。
     * 有几个空位就提供几份。
     */
    @Override
    public void provides(BuildingInstance building, com.gaodynasty.gdynworld.api.script.Offers out) {
        if (level == null || !open || !CANTEEN.equals(building.typeId())) {
            return;
        }
        int free = Housing.capacity(level, building) - building.residents().size();
        if (free > 0) {
            out.offer(com.gaodynasty.gdynworld.api.script.Res.HUNGER, free * (long) GdynNpc.MAX_HUNGER)
                    .serve((npc, amount) -> Housing.enter(level, building, npc) ? amount : 0);
        }
    }

    @Override
    public List<Spot> residentSpots(BuildingInstance building) {
        return CANTEEN.equals(building.typeId()) ? SEATS : List.of();
    }

    @Override
    public List<Bar> bars(BuildingInstance building) {
        return List.of(Bar.of("bar.gdynworld.canteen.seats", building.residents().size(),
                Housing.capacity(level, building), MEAL_COLOR));
    }

    @Override
    public Ring residentRing(BuildingInstance building, CompoundTag resident) {
        return Ring.of(hungerOf(resident) / GdynNpc.MAX_HUNGER, MEAL_COLOR);
    }

    @Effect(interval = 40, when = "isServing")
    public void serveMeals(BuildingInstance building) {
        boolean restored = false;
        // 倒序处理，满饱食度的 NPC 吃完就从门口离开。
        for (int i = building.residents().size() - 1; i >= 0; i--) {
            var resident = building.residents().get(i);
            float hunger = hungerOf(resident);
            if (hunger < GdynNpc.MAX_HUNGER) {
                hunger = Math.min(GdynNpc.MAX_HUNGER, hunger + (float) (menu == Menu.FEAST ? mealSize * 2 : mealSize));
                resident.putFloat(HUNGER_TAG, hunger);
                restored = true;
            }
            if (hunger >= GdynNpc.MAX_HUNGER) {
                Housing.evict(level, building, i);
            }
        }
        if (restored) {
            BuildingManager.get(level).setDirty();
        }
    }

    com.gaodynasty.gdynworld.api.script.Usable isServing(BuildingInstance building) {
        return com.gaodynasty.gdynworld.api.script.Usable.when(
                building.functional() && !building.demolishing() && !building.residents().isEmpty(), "");
    }

    private static float hungerOf(CompoundTag resident) {
        return resident.contains(HUNGER_TAG, Tag.TAG_ANY_NUMERIC)
                ? resident.getFloat(HUNGER_TAG) : GdynNpc.MAX_HUNGER;
    }
}
