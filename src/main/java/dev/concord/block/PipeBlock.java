package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * A liquid pipe (slice 4 of heat, gas and liquids): one of three bores (25, 50, 100 mm) of the same
 * iron pipe, joining any pipe, pipe port, tank or intake beside it, on the sides it's open on
 * ({@link ConduitBlock}). An open side with nothing on it spills (it can't draw: an end in the air
 * lets nothing in). The wrench, sneaking, steps its valve (open, ¾, ½, ¼, shut); shutting a fast
 * flow hits back (water hammer). Past its rating it bursts. Liquids works the flow.
 */
public class PipeBlock extends ConduitBlock {
    public static final MapCodec<PipeBlock> CODEC = simpleCodec(p -> new PipeBlock(p, 0.05));
    /** How far the valve is open, in quarters. */
    public static final IntegerProperty VALVE = IntegerProperty.create("valve", 0, 4);

    public PipeBlock(Properties properties, double bore) {
        super(properties, bore);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected IntegerProperty stepper() {
        return VALVE;
    }

    @Override
    protected String stepKey() {
        return "concord.pipe.valve";
    }

    /**
     * Whether a pipe joins what's on that side: another pipe or a pipe port, a tank, an intake or a channel, a
     * pump's inlet or outlet (not its sides), or a well head above or below (pipes pass up through it).
     */
    public static boolean joins(BlockGetter level, BlockPos pos, Direction side) {
        BlockState o = level.getBlockState(pos.relative(side));
        if (o.getBlock() instanceof PumpBlock) return PumpBlock.inlet(o) == side.getOpposite() || PumpBlock.outlet(o) == side.getOpposite();
        if (o.getBlock() instanceof WellBlock) return side.getAxis() == Direction.Axis.Y;
        return o.getBlock() instanceof PipeBlock || o.getBlock() instanceof PipePortBlock || o.getBlock() instanceof TankBlock
                || o.getBlock() instanceof IntakeBlock || o.getBlock() instanceof ChannelBlock;
    }

    @Override
    protected boolean joinsAt(BlockGetter level, BlockPos pos, Direction side) {
        return joins(level, pos, side);
    }

    @Override
    protected void touched(Level level, BlockPos pos) {
        dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    protected void neighbour(Level level, BlockPos pos, BlockState state) {
        dev.concord.liquid.Liquids.neighbour(level, pos, state);
    }

    @Override
    protected int width() {
        return bore() >= 0.1 ? 6 : bore() >= 0.05 ? 4 : 3;
    }
}
