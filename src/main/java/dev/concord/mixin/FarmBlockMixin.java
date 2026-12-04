package dev.concord.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Farmland's random tick (the project's first mixin; irrigation, agreed): on a plot of a settlement's
 * farm the soil's water is Soils' to move, and vanilla's rule (wet within 4 blocks of water, else
 * drying out and back to dirt) doesn't run. Anywhere else nothing changes.
 */
@Mixin(FarmBlock.class)
public abstract class FarmBlockMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void concord$soil(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (dev.concord.settlement.Soils.tick(state, level, pos, random)) ci.cancel();
    }
}
