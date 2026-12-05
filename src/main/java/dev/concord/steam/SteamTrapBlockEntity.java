package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A steam trap in the liquid networks: a source of water (sim/flows/Feed) joined on every face but
 * the one it drains (PipeFlood.At.feed with sides), given its share of its main's condensate each
 * tick (CondenserPorts).
 */
public class SteamTrapBlockEntity extends BlockEntity {
    public SteamTrapBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.STEAM_TRAP_ENTITY.get(), pos, state);
    }

    public Feed feed() {
        return new Feed(true, 0, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
    }

    /** The faces water pipes join it on (bits as Cells: down, up, north, south, west, east): all but the one it drains. */
    public int sides() {
        return Cells.ALL & ~(1 << SteamTrapBlock.steam(getBlockState()).ordinal());
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            dev.concord.liquid.Liquids.add(level, worldPosition);
            Condensers.addTrap(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) {
            dev.concord.liquid.Liquids.remove(level, worldPosition);
            Condensers.removeTrap(level, worldPosition);
        }
    }
}
