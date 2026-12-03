package dev.concord.power;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A fantail: the little rotor on a tower mill's cap, side-on to the sails. Put right behind a
 * windmill's hub, it turns the mill to face the wind; the cap turning, the drive comes down an
 * upright shaft, out of the bottom of the hub instead of the back.
 */
public class FantailBlock extends Block {
    public static final MapCodec<FantailBlock> CODEC = simpleCodec(FantailBlock::new);

    public FantailBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    /** Hubs whose back is this block. */
    private static void tell(Level level, BlockPos pos, boolean on) {
        if (level.isClientSide) return;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos hub = pos.relative(d);
            BlockState s = level.getBlockState(hub);
            if (s.getBlock() instanceof WindmillBlock && s.getValue(WindmillBlock.FACING) == d) WindmillBlock.fantail(level, hub, on);
        }
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(this)) tell(level, pos, true);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        super.onRemove(state, level, pos, now, moving);
        if (!now.is(this)) tell(level, pos, false);
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(KineticBlock.tip("fantail").copy().withStyle(net.minecraft.ChatFormatting.GRAY));
        tooltip.add(KineticBlock.tip("fantail_drive").copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
