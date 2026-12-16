package dev.concord.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * An animal's paths never go through a fence gate, open or shut (the owner's call, 2026-12-16: a
 * pen's animals walked out whenever its gate stood open, a villager's passing included). To an
 * animal planning a walk by itself a gate is a fence. One being led or lured (on a lead, or
 * following food in a player's hand) plans through an open gate as before, or nothing could be
 * brought into a pen. A block's own path type can't say this: vanilla asks it with no mob.
 */
@Mixin(WalkNodeEvaluator.class)
public abstract class AnimalGateMixin {
    /** Set for the search under way: its mob is an animal walking by itself. */
    @Unique
    private boolean concord$noGates;

    @Inject(method = "prepare", at = @At("TAIL"))
    private void concord$whoPlans(PathNavigationRegion level, Mob mob, CallbackInfo ci) {
        concord$noGates = mob instanceof Animal a && !a.isLeashed()
                && a.goalSelector.getAvailableGoals().stream().noneMatch(g -> g.isRunning() && g.getGoal() instanceof TemptGoal);
    }

    @Inject(method = "getPathType(Lnet/minecraft/world/level/pathfinder/PathfindingContext;III)Lnet/minecraft/world/level/pathfinder/PathType;",
            at = @At("HEAD"), cancellable = true)
    private void concord$gateIsAFence(PathfindingContext context, int x, int y, int z, CallbackInfoReturnable<PathType> cir) {
        if (concord$noGates && context.getBlockState(new BlockPos(x, y, z)).getBlock() instanceof FenceGateBlock) cir.setReturnValue(PathType.FENCE);
    }
}
