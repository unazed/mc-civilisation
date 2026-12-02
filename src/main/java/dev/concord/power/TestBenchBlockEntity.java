package dev.concord.power;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The creative test engine's or test load's settings. Engine: stall torque (N·m), free speed (rpm),
 * and whether it turns the other way. Load: friction (N·m against the turn) and drag (N·m more for
 * every rpm).
 */
public class TestBenchBlockEntity extends KineticBlockEntity {
    private double first, second;
    private boolean reverse;

    public TestBenchBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.TEST_ENTITY.get(), pos, state);
        boolean engine = state.getBlock() instanceof TestEngineBlock;
        first = engine ? TestEngineBlock.STALL : 500;
        second = engine ? TestEngineBlock.FREE * 60 / (2 * Math.PI) : 0;
    }

    public double first() {
        return first;
    }

    public double second() {
        return second;
    }

    public boolean reverse() {
        return reverse;
    }

    public void set(double first, double second, boolean reverse) {
        this.first = first;
        this.second = second;
        this.reverse = reverse;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("first", first);
        tag.putDouble("second", second);
        tag.putBoolean("reverse", reverse);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("first")) {
            first = tag.getDouble("first");
            second = tag.getDouble("second");
            reverse = tag.getBoolean("reverse");
        }
    }
}
