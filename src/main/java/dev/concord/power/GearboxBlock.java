package dev.concord.power;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** A gearbox: an axle out of every face, turning a corner; straight through, it turns the other way. */
public class GearboxBlock extends KineticBlock {
    public static final MapCodec<GearboxBlock> CODEC = simpleCodec(GearboxBlock::new);

    public static final double INERTIA = 2, RATING = 1000, FRICTION = 4;

    public GearboxBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public Direction.Axis axis(BlockState state) {
        return null;
    }

    @Override
    public boolean axle(BlockState state, Direction face) {
        return true;
    }

    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        BlockState s = defaultBlockState();
        return Cogs.blocked(context.getLevel(), context.getClickedPos(), this, s) ? null : s;
    }

    @Override
    protected void tips(java.util.List<net.minecraft.network.chat.Component> out) {
        out.add(tip("shears", RATING));
        out.add(tip("gearbox"));
        out.add(tip("body", INERTIA, FRICTION));
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return new Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, FRICTION);
    }
}
