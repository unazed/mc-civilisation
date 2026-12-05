package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Condenser;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A condenser shell in the liquid networks: a sink of steam (sim/flows/Feed) whose reservoir is held
 * each tick at the shell's pressure (CondenserPorts), so the exhaust pipes on it run into its vacuum.
 * It notes what came in. The lead's also keeps its condenser's state through saving.
 */
public class CondenserBlockEntity extends BlockEntity {
    private double took, seen;
    private long at = Long.MIN_VALUE;
    /** A condenser's state as saved here (its lead), until Condensers takes it up. */
    Condenser.State kept;

    public CondenserBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.CONDENSER_ENTITY.get(), pos, state);
    }

    /** The feed the steam network builds it as: no push of its own, its pressure set each tick. */
    public Feed feed() {
        return new Feed(false, BoilerPortBlockEntity.MOST, 0, Boilers.STEAM_FALLBACK, null);
    }

    /** After a network's step: the steam that came in this tick (kg/s). */
    public void took(double kgPerSecond, long now) {
        took = Math.max(0, kgPerSecond);
        at = now;
    }

    /** The steam in this tick or the last (kg/s). */
    double took(long now) {
        return now - at <= 1 ? took : 0;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            dev.concord.liquid.Liquids.add(level, worldPosition);
            Condensers.add(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) {
            dev.concord.liquid.Liquids.remove(level, worldPosition);
            Condensers.remove(level, worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        Condenser.State s = level == null ? kept : Condensers.state(level, worldPosition);
        if (s == null) return;
        tag.putDouble("pascals", s.pascals);
        tag.putDouble("water", s.water);
        tag.putDouble("kelvin", s.kelvin);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.contains("water")) return;
        kept = new Condenser.State();
        kept.pascals = tag.getDouble("pascals");
        kept.water = tag.getDouble("water");
        kept.kelvin = tag.getDouble("kelvin");
    }
}
