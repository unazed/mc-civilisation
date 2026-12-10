package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.heat.Heat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A gas burner's flame (GasBurnerBlock): a heating wall's burning (its gas, its air register, its
 * flue, its pipes: ByProductPorts takes it as one), but its heat goes by contact into what touches it,
 * as a firebox's does, and it's never part of an oven.
 */
public class GasBurnerBlockEntity extends HeatingWallBlockEntity {
    public GasBurnerBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.GAS_BURNER_ENTITY.get(), pos, state);
    }

    @Override
    protected boolean gives() {
        return false;
    }

    @Override
    public BeehiveOvenBlockEntity oven() {
        return null;
    }

    @Override
    public double contact() {
        return Heat.CONTACT;
    }

    @Override
    public boolean fire() {
        return true;
    }

    /** Free-standing: a lined box, losing a little more to the room than a wall does. */
    @Override
    public double loss() {
        return 5;
    }
}
