package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.concurrent.IdleGoals;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import java.util.Map;

@Mixin(GoalSelector.class)
abstract class IdleGoalsMixin implements IdleGoals {
    @Shadow @Final private Map<Goal.Flag, WrappedGoal> lockedFlags;
    @Override public boolean gdynworld$unlocked() { return lockedFlags.isEmpty(); }
}
