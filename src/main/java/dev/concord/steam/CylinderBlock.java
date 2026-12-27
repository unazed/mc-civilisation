package dev.concord.steam;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.sim.kinetics.SteamEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * A steam engine's cylinder (steam slice 5), small (150 × 300 mm) or large (200 × 400 mm),
 * double-acting: standing on its bed, or lying beyond a crosshead guide. Its valve chest takes steam
 * on one face across its bore (the inlet) and lets it out on the opposite one (the exhaust): into
 * a pipe open toward it, else puffing into the air. The wrench turns the inlet to the side picked
 * (picked again, the two swap); sneaking, it sets the cutoff: use later, hit earlier
 * (sim/kinetics/SteamEngine.CUTOFFS).
 */
public class CylinderBlock extends Block implements EntityBlock, dev.concord.block.Wrenchable, Carded {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final IntegerProperty CUTOFF = IntegerProperty.create("cutoff", 0, SteamEngine.CUTOFFS.length - 1);
    public static final net.minecraft.world.level.block.state.properties.DirectionProperty INLET =
            net.minecraft.world.level.block.state.properties.DirectionProperty.create("inlet");
    public static final MapCodec<CylinderBlock> CODEC = simpleCodec(p -> new CylinderBlock(p, SteamEngine.Size.SMALL));

    private final SteamEngine.Size size;

    public CylinderBlock(Properties properties, SteamEngine.Size size) {
        super(properties);
        this.size = size;
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.Y).setValue(CUTOFF, SteamEngine.CUTOFF_SET)
                .setValue(INLET, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    public SteamEngine.Size size() {
        return size;
    }

    public static double cutoff(BlockState state) {
        return state.getBlock() instanceof CylinderBlock ? SteamEngine.CUTOFFS[state.getValue(CUTOFF)] : SteamEngine.CUTOFFS[SteamEngine.CUTOFF_SET];
    }

    /** ¼, ⅓, ½, ⅔, ¾. */
    public static String fraction(double cutoff) {
        String[] names = {"¼", "⅓", "½", "⅔", "¾"};
        for (int i = 0; i < SteamEngine.CUTOFFS.length; i++) if (Math.abs(SteamEngine.CUTOFFS[i] - cutoff) < 1e-6) return names[i];
        return String.format(java.util.Locale.ROOT, "%.2f", cutoff);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, CUTOFF, INLET);
    }

    /** On a bed it stands; against a guide it lies along it; else along the face it's set against. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState against = context.getLevel().getBlockState(context.getClickedPos().relative(context.getClickedFace().getOpposite()));
        Direction.Axis axis = context.getClickedFace().getAxis();
        if (against.getBlock() instanceof EngineBedBlock) axis = Direction.Axis.Y;
        else if (against.getBlock() instanceof CrossheadGuideBlock) axis = against.getValue(CrossheadGuideBlock.AXIS);
        // The inlet toward whoever sets it down, if that's across its bore; else on top.
        Direction inlet = context.getHorizontalDirection().getOpposite();
        if (inlet.getAxis() == axis) inlet = Direction.UP;
        return defaultBlockState().setValue(AXIS, axis).setValue(INLET, inlet);
    }

    /** Its valve chest's inlet face. */
    public static Direction inlet(BlockState state) {
        return state.getValue(INLET);
    }

    /** Its exhaust: the face opposite the inlet. */
    public static Direction exhaust(BlockState state) {
        return state.getValue(INLET).getOpposite();
    }

    /** The wrench: the inlet turns to the side picked (across the bore only); picked again, inlet and exhaust swap. */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (side.getAxis() == state.getValue(AXIS)) {
            player.displayClientMessage(Component.translatable("concord.engine.inlet_across"), true);
            return true;
        }
        Direction now = side == state.getValue(INLET) ? side.getOpposite() : side;
        level.setBlock(pos, state.setValue(INLET, now), 3);
        dev.concord.liquid.Liquids.changed(level, pos);
        player.displayClientMessage(Component.translatable("concord.engine.inlet_set", Component.translatable("concord.side." + now.getName()),
                Component.translatable("concord.side." + now.getOpposite().getName())), true);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(INLET);
    }

    @Override
    public Boolean open(BlockState state, Direction side) {
        return side.getAxis() == state.getValue(INLET).getAxis();
    }

    @Override
    protected BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) {
        Direction.Axis a = state.getValue(AXIS);
        if (a != Direction.Axis.Y && (rotation == net.minecraft.world.level.block.Rotation.CLOCKWISE_90
                || rotation == net.minecraft.world.level.block.Rotation.COUNTERCLOCKWISE_90)) {
            a = a == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        }
        return state.setValue(AXIS, a).setValue(INLET, rotation.rotate(state.getValue(INLET)));
    }

    @Override
    protected BlockState mirror(BlockState state, net.minecraft.world.level.block.Mirror mirror) {
        return state.setValue(INLET, mirror.mirror(state.getValue(INLET)));
    }

    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        int now = Math.max(0, Math.min(SteamEngine.CUTOFFS.length - 1, state.getValue(CUTOFF) + by));
        if (now != state.getValue(CUTOFF)) level.setBlock(pos, state.setValue(CUTOFF, now), 3);
        player.displayClientMessage(Component.translatable("concord.engine.cutoff_set", fraction(SteamEngine.CUTOFFS[now])), true);
        return true;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CylinderBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) {
            dev.concord.liquid.Liquids.changed(level, pos);
            Engines.changed(level);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) {
            dev.concord.liquid.Liquids.changed(level, pos);
            Engines.changed(level);
        }
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.NEEDS, "engine_bed").words(Card.Fact.BORE, "mm", size.bore * 1000).words(Card.Fact.STROKE, "mm", size.stroke * 1000)
                .does(Card.Button.WRENCH, "inlet").does(Card.Button.SNEAK_WRENCH, "cutoff");
    }

    @Override
    public String cardKey() {
        return "cylinder";
    }
}
