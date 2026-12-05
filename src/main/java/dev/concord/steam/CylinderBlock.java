package dev.concord.steam;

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
 * double-acting: standing on its bed, or lying beyond a crosshead guide. Steam pipes join it on any
 * face, as a boiler's valves; its exhaust puffs out of its top. The wrench, sneaking, sets its
 * cutoff: use later, hit earlier (sim/kinetics/SteamEngine.CUTOFFS).
 */
public class CylinderBlock extends Block implements EntityBlock, dev.concord.block.Wrenchable {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final IntegerProperty CUTOFF = IntegerProperty.create("cutoff", 0, SteamEngine.CUTOFFS.length - 1);
    public static final MapCodec<CylinderBlock> CODEC = simpleCodec(p -> new CylinderBlock(p, SteamEngine.Size.SMALL));

    private final SteamEngine.Size size;

    public CylinderBlock(Properties properties, SteamEngine.Size size) {
        super(properties);
        this.size = size;
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.Y).setValue(CUTOFF, SteamEngine.CUTOFF_SET));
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
        builder.add(AXIS, CUTOFF);
    }

    /** On a bed it stands; against a guide it lies along it; else along the face it's set against. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState against = context.getLevel().getBlockState(context.getClickedPos().relative(context.getClickedFace().getOpposite()));
        Direction.Axis axis = context.getClickedFace().getAxis();
        if (against.getBlock() instanceof EngineBedBlock) axis = Direction.Axis.Y;
        else if (against.getBlock() instanceof CrossheadGuideBlock) axis = against.getValue(CrossheadGuideBlock.AXIS);
        return defaultBlockState().setValue(AXIS, axis);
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
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(BoilerShellBlock.tip("cylinder", Math.round(size.bore * 1000), Math.round(size.stroke * 1000)));
    }
}
