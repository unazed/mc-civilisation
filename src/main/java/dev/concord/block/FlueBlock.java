package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * A flue pipe (slice 3 of heat, gas and liquids): one of three bores (0.1, 0.2, 0.4 m) of the same
 * iron pipe, joining any flue, flue port or firebox beside it (a firebox on any face but its mouth),
 * on the sides it's open on ({@link ConduitBlock}). An open side with nothing on it vents: under the
 * sky that's a chimney, indoors its smoke fills the room. The wrench, sneaking, steps its damper
 * (open, ¾, ½, ¼, shut). Heat's Flues works the gas.
 */
public class FlueBlock extends ConduitBlock {
    public static final MapCodec<FlueBlock> CODEC = simpleCodec(p -> new FlueBlock(p, 0.2));
    /** How far the damper is open, in quarters. */
    public static final IntegerProperty DAMPER = IntegerProperty.create("damper", 0, 4);

    public FlueBlock(Properties properties, double bore) {
        super(properties, bore);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected IntegerProperty stepper() {
        return DAMPER;
    }

    @Override
    protected String stepKey() {
        return "concord.flue.damper";
    }

    /** Whether a flue joins what's on that side: another flue or a port, or a firebox anywhere but at its mouth. */
    public static boolean joins(BlockGetter level, BlockPos pos, Direction side) {
        BlockState o = level.getBlockState(pos.relative(side));
        return o.getBlock() instanceof FlueBlock || o.getBlock() instanceof FluePortBlock
                || (o.getBlock() instanceof FireboxBlock && o.getValue(FireboxBlock.FACING) != side.getOpposite());
    }

    @Override
    protected boolean joinsAt(BlockGetter level, BlockPos pos, Direction side) {
        return joins(level, pos, side);
    }

    @Override
    protected void touched(Level level, BlockPos pos) {
        dev.concord.heat.Flues.changed(level, pos);
    }

    @Override
    protected void neighbour(Level level, BlockPos pos, BlockState state) {
        dev.concord.heat.Flues.neighbour(level, pos, state);
    }

    @Override
    protected double width() {
        return bore() >= 0.4 ? 8 : bore() >= 0.2 ? 6 : 4;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.BORE, "mm", bore() * 1000).words(Card.Fact.MATERIAL, "iron").does(Card.Button.WRENCH, "side").does(Card.Button.SNEAK_WRENCH, "damper");
    }

    @Override
    public String cardKey() {
        return "flue";
    }
}
