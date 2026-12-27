package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A creative source or sink of liquid or gas, for testing (no recipe): an endless reservoir joined to
 * the pipes (a liquid one) or flues (a gas one) that are open toward it, on any face. It gives or takes
 * a set flow, or holds a set pressure (sim/flows/Feed); its settings are its screen's (use it).
 */
public class FeedBlock extends Block implements EntityBlock, Carded {
    /** What it is: liquid or gas, source or sink. */
    public enum Kind {
        LIQUID_SOURCE(true, true), LIQUID_SINK(true, false), GAS_SOURCE(false, true), GAS_SINK(false, false);

        public final boolean liquid, source;

        Kind(boolean liquid, boolean source) {
            this.liquid = liquid;
            this.source = source;
        }
    }

    public static final MapCodec<FeedBlock> CODEC = simpleCodec(p -> new FeedBlock(p, Kind.LIQUID_SOURCE));

    private final Kind kind;

    public FeedBlock(Properties properties, Kind kind) {
        super(properties);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FeedBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) TestSources.sendView(sp, sl, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private void changed(Level level, BlockPos pos) {
        if (kind.liquid) dev.concord.liquid.Liquids.changed(level, pos);
        else dev.concord.heat.Flues.changed(level, pos);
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

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "screen");
    }
}
