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
public class SteamTrapBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    public SteamTrapBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.STEAM_TRAP_ENTITY.get(), pos, state);
    }

    @Override
    public dev.concord.sim.flows.PipeFlood.At at() {
        return dev.concord.sim.flows.PipeFlood.At.feed("water", sides());
    }

    @Override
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

    /** Condensate leaves a trap just off the boil, whatever the main's pressure (K). */
    private static final double KELVIN = 372;

    /** Its share of what its main's walls condense, carrying what that steam did, pushed out by the steam behind it. */
    @Override
    public Offer offers(String fluid) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel sl) || !"water".equals(fluid)) return null;
        double rate = dev.concord.liquid.CondenserPorts.trapShare(sl, worldPosition);
        if (rate <= 0) return null;
        dev.concord.sim.flows.Fluid w = dev.concord.sim.flows.Fluid.WATER;
        dev.concord.sim.flows.Parcel water = dev.concord.sim.flows.Parcel.of("water", rate * dev.concord.liquid.FluidPort.TICK, KELVIN)
                .carrying(w.share("ammonia"), dev.concord.liquid.CondenserPorts.trapAmmonia(sl, worldPosition), w.shares());
        return Offer.pushed(water, dev.concord.sim.flows.Pumping.STIFFNESS, dev.concord.sim.flows.Pumping.RELIEF);
    }
}
