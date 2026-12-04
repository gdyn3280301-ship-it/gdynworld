package food;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;
import net.minecraft.world.entity.LivingEntity;

import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcAnimation;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class EatGoldenApple extends NpcScript {
    @Around("tree:lordera:combat/utility")
    public Node addEat(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original : selector.withTask(5.6, (actor, enemy) -> {
            var effect = skill(Eat.class);
            if (effect == null || !effect.isReady()) {
                return null;
            }
if (npc.getHealth() >= AUTO_HEALTH || blocked(npc) != null) {
                return null;
            }
            return Effects.task(actor, "EatGoldenApple.Eat", SkillTarget.none(npc.position()), true);
        });
    }

    private static final double AUTO_HEALTH = 15;
    private static final String NO_APPLE = "fail.gdynworld.eat_golden_apple.missing";
    private static final String NO_HAND = "fail.gdynworld.eat_golden_apple.no_hand";
    private static final String INTERRUPTED = "fail.gdynworld.eat_golden_apple.interrupted";
    private static final ResourceLocation EAT_LEFT = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/eat_left");
    private static final ResourceLocation EAT_RIGHT = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/eat_right");

    @Effect(auto = true, urgency = Urgency.HIGH, body = "lordera:hands")
    public static final class Eat extends Skill<GdynNpc> {
        @Override
        public double utility(GdynNpc npc) {
            double deficit = AUTO_HEALTH - npc.getHealth();
            return deficit > 0 ? 3.0 + deficit / AUTO_HEALTH : 0.0;
        }

        @Override
        public Autonomy.Dispatch autoDispatch(GdynNpc npc, SkillTarget target) {
            return Autonomy.Dispatch.CONCURRENT;
        }

        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) -> {
                String reason = blocked(npc);
                return reason == null ? Usable.ready() : Usable.disabled(reason);
            });
        }

        @Override
        public NpcTask task(SkillTarget target) {
            GdynNpc npc = target.actor(GdynNpc.class);
            return new Eating();
        }
    }

    private static String blocked(GdynNpc npc) {
        InteractionHand hand = eatingHand(npc);
        if (npc.isUsingItem() || hand == null) {
            return NO_HAND;
        }
        return isGoldenApple(npc.getItemInHand(hand)) || appleSlot(npc) >= 0 ? null : NO_APPLE;
    }

    private static InteractionHand eatingHand(GdynNpc npc) {
        for (InteractionHand hand : InteractionHand.values()) {
            if (isGoldenApple(npc.getItemInHand(hand))) {
                return hand;
            }
        }
        if (npc.getMainHandItem().isEmpty()) {
            return InteractionHand.MAIN_HAND;
        }
        return npc.getOffhandItem().isEmpty() ? InteractionHand.OFF_HAND : null;
    }

    private static int appleSlot(GdynNpc npc) {
        for (int i = 0; i < npc.backpack().getSlots(); i++) {
            if (isGoldenApple(npc.backpack().getStackInSlot(i))) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isGoldenApple(ItemStack stack) {
        return stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE);
    }

    private static final class Eating implements NpcTask {
        private InteractionHand hand;
        private ItemStack apple = ItemStack.EMPTY;
        private int initialCount;
        private boolean fromBackpack;
        private int animation;
        private String failure;
        private boolean eaten;
        private boolean begun;

        private void begin(GdynNpc npc) {
            failure = blocked(npc);
            if (failure != null) {
                return;
            }
            hand = eatingHand(npc);
            apple = npc.getItemInHand(hand);
            if (apple.isEmpty()) {
                apple = npc.backpack().extractItem(appleSlot(npc), 1, false);
                if (apple.isEmpty()) {
                    failure = NO_APPLE;
                    return;
                }
                fromBackpack = true;
                npc.setItemInHand(hand, apple);
            }
            initialCount = apple.getCount();
            npc.startUsingItem(hand);
            if (!usingApple(npc)) {
                failure = INTERRUPTED;
                return;
            }
            HumanoidArm mainArm = npc.getMainArm();
            HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? mainArm : mainArm.getOpposite();
            animation = NpcAnimation.play(npc, arm == HumanoidArm.LEFT ? EAT_LEFT : EAT_RIGHT, 0);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (!begun) {
                begun = true;
                // 施法包装先创建任务，首次推进时调度器已按此任务申请手部资源。
                begin(npc);
            }
            if (failure != null) {
                return true;
            }
            if (usingApple(npc)) {
                return false;
            }
            eaten = apple.getCount() < initialCount;
            if (!eaten) {
                failure = INTERRUPTED;
            }
            return true;
        }

        private boolean usingApple(GdynNpc npc) {
            return hand != null && !apple.isEmpty() && npc.isUsingItem()
                    && npc.getUsedItemHand() == hand && npc.getUseItem() == apple;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
                animation = 0;
            }
            if (usingApple(npc)) {
                npc.stopUsingItem();
            }
            if (fromBackpack && npc.getItemInHand(hand) == apple) {
                npc.setItemInHand(hand, ItemStack.EMPTY);
                if (!apple.isEmpty()) {
                    ItemStack rest = npc.storeLoot(apple);
                    if (!rest.isEmpty()) {
                        npc.spawnAtLocation(rest);
                    }
                }
            }
            fromBackpack = false;
        }

        @Override
        public boolean succeeded() {
            return eaten;
        }

        @Override
        public String failReason() {
            return failure;
        }

        @Override
        public NpcActivity activity() {
            return NpcActivity.IDLE;
        }

        @Override
        public String phase() {
            return "phase.gdynworld.eat_golden_apple";
        }

        @Override
        public long body() {
            return BodyParts.HANDS.bit();
        }
    }
}
