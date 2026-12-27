package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import dev.concord.sim.flows.PipeMaterial;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * A liquid pipe (slice 4 of heat, gas and liquids): a material and a bore of its ladder
 * ({@link PipeMaterial}), joining a pipe of its own bore (any material), a reducer, a pipe port, tank
 * or intake beside it, on the sides it's open on ({@link ConduitBlock}). Two bores meet only through
 * a reducer ({@link PipeReducerBlock}): set against each other they stay shut. An open side with nothing on it spills (it can't draw: an end in the air
 * lets nothing in). The wrench, sneaking, steps its valve (open, ¾, ½, ¼, shut); shutting a fast
 * flow hits back (water hammer). Past its rating it bursts. Liquids works the flow.
 */
public class PipeBlock extends ConduitBlock {
    public static final MapCodec<PipeBlock> CODEC = simpleCodec(p -> new PipeBlock(p, 0.05, PipeMaterial.WROUGHT_IRON));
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

    private final PipeMaterial material;

    public PipeBlock(Properties properties, double bore, PipeMaterial material) {
        super(properties, bore);
        this.material = material;
        registerDefaultState(defaultBlockState().setValue(SPOUT, Spout.NONE));
    }

    public PipeMaterial material() {
        return material;
    }

    /** A fitting between bores: it joins any pipe, and is as wide inside as the narrowest on it. */
    public boolean reducer() {
        return false;
    }

    /** Whether two pipes join end to end: the same bore, or either a reducer. */
    public static boolean fits(PipeBlock a, PipeBlock b) {
        return a.reducer() || b.reducer() || a.bore() == b.bore();
    }

    /**
     * Its open sides as the network takes them: one open onto a pipe of another bore is shut (nothing
     * passes, nothing spills) until a reducer's put between.
     */
    public static int sides(BlockGetter level, BlockPos pos, BlockState state) {
        int mask = sides(state);
        PipeBlock me = (PipeBlock) state.getBlock();
        for (Direction d : Direction.values()) {
            if ((mask & 1 << d.ordinal()) == 0) continue;
            if (level.getBlockState(pos.relative(d)).getBlock() instanceof PipeBlock o && !fits(me, o)) mask &= ~(1 << d.ordinal());
        }
        return mask;
    }

    /** Its bore where it stands (m): its own, or for a reducer the narrowest pipe on its open sides (50 mm with none). */
    public double bore(BlockGetter level, BlockPos pos, BlockState state) {
        if (!reducer()) return bore();
        double b = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            if (!state.getValue(SIDES.get(d))) continue;
            if (level.getBlockState(pos.relative(d)).getBlock() instanceof PipeBlock o && !o.reducer()) b = Math.min(b, o.bore());
        }
        return b == Double.MAX_VALUE ? 0.05 : b;
    }

    @Override
    protected boolean mates(BlockState other) {
        return other.getBlock() instanceof PipeBlock o && fits(this, o);
    }

    /** The wrench won't open a side onto a pipe of another bore: it says what's wanted. */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, net.minecraft.world.entity.player.Player player) {
        if (!state.getValue(SIDES.get(side)) && level.getBlockState(pos.relative(side)).getBlock() instanceof PipeBlock o && !fits(this, o)) {
            if (player != null) player.displayClientMessage(net.minecraft.network.chat.Component.translatable("concord.pipe.reducer",
                    Math.round(bore() * 1000), Math.round(o.bore() * 1000)), true);
            return true;
        }
        return super.turn(level, pos, state, side, player);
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
        if (o.getBlock() instanceof KneadingTroughBlock) return true;
        if (o.getBlock() instanceof WashingTableBlock) return side != Direction.UP && o.getValue(WashingTableBlock.FACING) != side.getOpposite(); // underneath is its shaft's, its low end its outlet
        return o.getBlock() instanceof PipeBlock || o.getBlock() instanceof PipePortBlock || o.getBlock() instanceof TankBlock
                || o.getBlock() instanceof IntakeBlock || o.getBlock() instanceof ChannelBlock;
    }

    @Override
    protected boolean joinsAt(BlockGetter level, BlockPos pos, Direction side) {
        if (level.getBlockState(pos.relative(side)).getBlock() instanceof PipeBlock o && !fits(this, o)) return false;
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
    protected double width() {
        return across(material, (int) Math.round(bore() * 1000));
    }

    /**
     * A pipe's outside as drawn (px): wider than its bore, to be seen, and a bored log two more for its
     * wall. tools/textures/pipes.py has the same table for the models.
     */
    public static double across(PipeMaterial material, int mm) {
        double px = mm <= 15 ? 2 : mm <= 25 ? 3 : mm <= 40 ? 3.5 : mm <= 50 ? 4 : mm <= 80 ? 5 : mm <= 100 ? 6 : mm <= 150 ? 7.5 : mm <= 200 ? 9 : 11;
        return material == PipeMaterial.WOOD ? px + 2 : px;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        double area = Math.PI * bore() * bore() / 4;
        card.words(Card.Fact.BORE, "mm", bore() * 1000)
                .text(Card.Fact.MATERIAL, net.minecraft.network.chat.Component.translatable("concord.liquid.material." + material.key()))
                .num(Card.Fact.CARRIES, Math.round(area * 2 * 1000 * 10) / 10.0) // at a brisk 2 m/s
                .num(Card.Fact.BURSTS, Math.round(material.rating(bore()) / 1000))
                .does(Card.Button.WRENCH, "side").does(Card.Button.SNEAK_WRENCH, "valve");
        if (material.limit() < Double.POSITIVE_INFINITY) card.num(Card.Fact.FAILS, Math.round(material.limit() - 273.15));
    }

    @Override
    public String cardKey() {
        return "pipe";
    }
}
