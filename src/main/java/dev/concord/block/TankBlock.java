package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A tank (slice 4): a cubic metre of open-topped tank. Stacked, tanks are one taller tank, so the
 * depth gives pressure at its foot (about 9.8 kPa a metre of water); tanks filling a box are one wide
 * vessel (Vessels); pipes join it on any face. It holds one fluid at a time; a pipe of another fluid
 * doesn't join it. Overfull, it spills over the top. Breaking one loses what it held. Each side's
 * flag says whether its vessel carries on that way, for the connected look.
 */
public class TankBlock extends Block implements EntityBlock, Wrenchable {
    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        java.util.List<net.minecraft.network.chat.Component> out = new java.util.ArrayList<>();
        out.add(ConduitBlock.tip("tank", TankBlockEntity.VOLUME * 1000));
        out.add(ConduitBlock.tip("tank_column"));
        out.add(ConduitBlock.tip("tank_open"));
        for (var c : out) tooltip.add(c.copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    public static final MapCodec<TankBlock> CODEC = simpleCodec(TankBlock::new);

    /** Whether its vessel carries on that way, by side. */
    public static final java.util.Map<net.minecraft.core.Direction, net.minecraft.world.level.block.state.properties.BooleanProperty> JOINED =
            net.minecraft.world.level.block.PipeBlock.PROPERTY_BY_DIRECTION;
    /** The most tank blocks one reshape walks through. */
    private static final int MOST = 4096;

    public TankBlock(Properties properties) {
        super(properties);
        BlockState s = stateDefinition.any();
        for (var p : JOINED.values()) s = s.setValue(p, false);
        registerDefaultState(s);
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Block, BlockState> builder) {
        JOINED.values().forEach(builder::add);
    }

    /** The vessel's key cell (its lowest, most westerly and northerly), walking its joined sides. */
    public static BlockPos key(Level level, BlockPos pos) {
        BlockPos at = pos;
        for (net.minecraft.core.Direction d : new net.minecraft.core.Direction[]{net.minecraft.core.Direction.DOWN,
                net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.NORTH}) {
            for (int i = 0; i < MOST; i++) {
                BlockState s = level.getBlockState(at);
                if (!(s.getBlock() instanceof TankBlock) || !s.getValue(JOINED.get(d))) break;
                at = at.relative(d);
            }
        }
        return at;
    }

    /**
     * Sets the joined sides of every tank joined to these (a tank placed or broken can make a box of
     * them, or break one up): the vessels as Vessels groups them.
     */
    public static void reshape(Level level, java.util.Collection<BlockPos> from) {
        if (level.isClientSide) return;
        java.util.Set<Long> tanks = new java.util.HashSet<>();
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        for (BlockPos p : from) if (level.getBlockState(p).getBlock() instanceof TankBlock && tanks.add(p.asLong())) queue.add(p.immutable());
        while (!queue.isEmpty() && tanks.size() < MOST) {
            BlockPos c = queue.poll();
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos q = c.relative(d);
                if (!tanks.contains(q.asLong()) && level.isLoaded(q) && level.getBlockState(q).getBlock() instanceof TankBlock) {
                    tanks.add(q.asLong());
                    queue.add(q);
                }
            }
        }
        var vessels = dev.concord.sim.flows.Vessels.of(tanks);
        for (long c : tanks) {
            BlockPos p = BlockPos.of(c);
            BlockState s = level.getBlockState(p), t = s;
            int bits = dev.concord.sim.flows.Vessels.joined(vessels, c);
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) t = t.setValue(JOINED.get(d), (bits >> d.ordinal() & 1) != 0);
            if (t != s) level.setBlock(p, t, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TankBlockEntity(pos, state);
    }

    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                               Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (dev.concord.item.Instruments.reads(stack)) return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    /**
     * The wrench: sets its vessel to run over when full, or back to shutting its inlets (its float
     * valve). Kept by the vessel's key tank. It tidies the vessel's look too (tanks from before boxes).
     */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, net.minecraft.core.Direction side, Player player) {
        reshape(level, java.util.List.of(pos));
        BlockPos floor = key(level, pos);
        if (!(level.getBlockEntity(floor) instanceof TankBlockEntity tank)) return false;
        tank.overflows(!tank.overflows());
        dev.concord.liquid.Liquids.changed(level, pos);
        player.displayClientMessage(Component.translatable(tank.overflows() ? "concord.tank.overflow.on" : "concord.tank.overflow.off"), true);
        return true;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl && player instanceof net.minecraft.server.level.ServerPlayer sp) {
            dev.concord.liquid.LiquidReadouts.sendTank(sp, sl, pos, true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) {
            reshape(level, java.util.List.of(pos));
            dev.concord.liquid.Liquids.changed(level, pos);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) {
            java.util.List<BlockPos> around = new java.util.ArrayList<>();
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) around.add(pos.relative(d));
            reshape(level, around);
            dev.concord.liquid.Liquids.changed(level, pos);
        }
    }
}
