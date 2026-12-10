package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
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

    /**
     * Which way it pours into a channel, if it does: its first side (north, east, south, west) open onto
     * a channel ends in a spout over the channel's edge, as a free outfall does in the solver
     * (PipeGraph.port: a pipe beside a channel meets it at its middle, over the water).
     */
    public enum Spout implements net.minecraft.util.StringRepresentable {
        NONE, NORTH, EAST, SOUTH, WEST;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final EnumProperty<Spout> SPOUT = EnumProperty.create("spout", Spout.class);

    public PipeBlock(Properties properties, double bore) {
        super(properties, bore);
        registerDefaultState(defaultBlockState().setValue(SPOUT, Spout.NONE));
    }

    /** Bore, where it bursts, what it carries at a brisk 2 m/s, its valve. */
    @Override
    protected void tips(java.util.List<net.minecraft.network.chat.Component> out) {
        double area = Math.PI * bore() * bore() / 4;
        out.add(tip("pipe_bore", bore() * 1000));
        out.add(tip("bursts", dev.concord.liquid.Liquids.rating(bore()) / 1000));
        out.add(tip("carries", Math.round(area * 2 * 1000 * 10) / 10.0));
        out.add(tip("valve"));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(SPOUT);
    }

    @Override
    protected BlockState shaped(BlockState state, BlockGetter level, BlockPos pos) {
        Spout spout = Spout.NONE;
        for (Direction d : new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            if (state.getValue(SIDES.get(d)) && level.getBlockState(pos.relative(d)).getBlock() instanceof ChannelBlock) {
                spout = Spout.valueOf(d.name());
                break;
            }
        }
        return state.setValue(SPOUT, spout);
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
        if (o.getBlock() instanceof dev.concord.steam.CylinderBlock) return dev.concord.steam.CylinderBlock.inlet(o).getAxis() == side.getAxis();
        if (o.getBlock() instanceof dev.concord.steam.WaterBoxBlock) return dev.concord.steam.WaterBoxBlock.inlet(o).getAxis() == side.getAxis();
        if (o.getBlock() instanceof CheckValveBlock) return CheckValveBlock.outlet(o).getAxis() == side.getAxis();
        if (o.getBlock() instanceof StopValveBlock) return o.getValue(StopValveBlock.AXIS) == side.getAxis();
        if (o.getBlock() instanceof dev.concord.steam.SteamTrapBlock) return dev.concord.steam.SteamTrapBlock.steam(o) != side.getOpposite();
        if (o.getBlock() instanceof dev.concord.steam.CondenserBlock || o.getBlock() instanceof dev.concord.steam.HotwellBlock) return true;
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
