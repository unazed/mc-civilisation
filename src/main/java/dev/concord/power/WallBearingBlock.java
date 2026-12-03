package dev.concord.power;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * A wall bearing: a block of masonry with a shaft running through it on a bushing. Mechanically
 * a shaft (an axle out of both ends along its axis); as a building block, a full piece of wall.
 */
public class WallBearingBlock extends KineticBlock {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final MapCodec<WallBearingBlock> CODEC = simpleCodec(WallBearingBlock::new);
    public static final double INERTIA = 0.5, RATING = 1600, FRICTION = 2;

    public WallBearingBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(AXIS, context.getClickedFace().getAxis());
    }

    @Override
    public Direction.Axis axis(BlockState state) {
        return state.getValue(AXIS);
    }

    @Override
    public boolean axle(BlockState state, Direction face) {
        return face.getAxis() == state.getValue(AXIS);
    }

    @Override
    public boolean seals() {
        return true;
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return new Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, FRICTION);
    }

    /**
     * The power going into a room through this bearing (W; negative: out of it), or NaN when
     * neither end opens into a structure's room or nothing turns through it.
     */
    public static double intoRoom(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof WallBearingBlock)) return Double.NaN;
        dev.concord.sim.kinetics.Network n = Power.networkAt(level, pos);
        if (n == null) return Double.NaN;
        dev.concord.data.ConcordData data = dev.concord.data.ConcordData.get(level.getServer());
        String dim = dev.concord.settlement.SettlementService.dimensionId(level);
        for (Direction d : Direction.values()) {
            if (d.getAxis() != s.getValue(AXIS)) continue;
            BlockPos in = pos.relative(d);
            if (!inRoom(level, data, dim, in)) continue;
            if (!n.contains(in.asLong())) return 0;
            double t = n.across(pos.asLong(), in.asLong());
            if (Double.isNaN(t)) {
                double back = n.across(in.asLong(), pos.asLong());
                return Double.isNaN(back) ? Double.NaN : back * n.speed(in.asLong());
            }
            return -t * n.speed(pos.asLong());
        }
        return Double.NaN;
    }

    private static boolean inRoom(ServerLevel level, dev.concord.data.ConcordData data, String dim, BlockPos p) {
        long packed = dev.concord.room.RoomScanner.pack(p.getX(), p.getY(), p.getZ());
        for (BlockPos c : data.controllersIn(dim)) {
            if (c.distManhattan(p) > 96 || !level.isLoaded(c)) continue;
            if (dev.concord.settlement.Rooms.of(level, c).contains(packed)) return true;
        }
        return false;
    }

    @Override
    protected void tips(java.util.List<net.minecraft.network.chat.Component> out) {
        out.add(tip("shears", RATING));
        out.add(tip("wall_bearing"));
        out.add(tip("body", INERTIA, FRICTION));
    }
}
