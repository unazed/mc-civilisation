package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.TarStill;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

import java.util.List;

/**
 * A tar still's receiver: beside its worm, it takes the cut it's set to (the wrench steps it through
 * light oil, carbolic oil, creosote and anthracene oil) and lets it out into pipes on any face, by
 * its own weight.
 */
public class StillReceiverBlock extends Block implements EntityBlock, Wrenchable {
    public static final MapCodec<StillReceiverBlock> CODEC = simpleCodec(StillReceiverBlock::new);
    public static final IntegerProperty CUT = IntegerProperty.create("cut", 0, TarStill.CUTS.size() - 1);

    public StillReceiverBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(CUT, 0));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(CUT);
    }

    /** The liquid a receiver in this state takes. */
    public static String fluid(BlockState state) {
        return TarStill.CUTS.get(state.hasProperty(CUT) ? state.getValue(CUT) : 0);
    }

    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        int n = TarStill.CUTS.size(), cut = Math.floorMod(state.getValue(CUT) + by, n);
        if (level.getBlockEntity(pos) instanceof StillReceiverBlockEntity r && r.held() > 0.01) {
            player.displayClientMessage(Component.translatable("concord.still_receiver.not_empty"), true);
            return true;
        }
        level.setBlock(pos, state.setValue(CUT, cut), 3);
        dev.concord.liquid.Liquids.changed(level, pos);
        player.displayClientMessage(Component.translatable("concord.still_receiver.set", Component.translatable("concord.fluid." + TarStill.CUTS.get(cut))), true);
        return true;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StillReceiverBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) changed(level, pos);
    }

    private static void changed(Level level, BlockPos pos) {
        dev.concord.liquid.Liquids.changed(level, pos);
        dev.concord.settlement.TarStills.touched(level, pos);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(dev.concord.steam.BoilerShellBlock.tip("still_receiver"));
    }
}
