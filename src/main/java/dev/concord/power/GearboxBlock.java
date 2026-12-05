package dev.concord.power;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A gearbox: an axle out of every face, turning a corner; straight through, it turns the other way.
 * The joinery tier's (dark oak, cherry teeth, iron-strapped) is half as strong again and runs smoother.
 */
public class GearboxBlock extends KineticBlock {
    public static final MapCodec<GearboxBlock> CODEC = simpleCodec(GearboxBlock::new);

    private final Tier tier;
    private final double inertia, rating, friction;

    public GearboxBlock(Properties properties) {
        this(properties, Tier.PLAIN);
    }

    public GearboxBlock(Properties properties, Tier tier) {
        super(properties);
        this.tier = tier;
        boolean j = tier == Tier.JOINERY;
        inertia = j ? 2.4 : 2;
        rating = j ? 1600 : 1000;
        friction = j ? 3 : 4;
    }

    @Override
    public Tier tier() {
        return tier;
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
        out.add(tip("shears", rating));
        out.add(tip("gearbox"));
        out.add(tip("body", inertia, friction));
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return new Kinetics.Part(pos.asLong(), inertia, rating, 0, 0, friction);
    }
}
