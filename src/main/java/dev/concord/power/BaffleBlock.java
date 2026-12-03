package dev.concord.power;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A baffle: keeps water out of its cell but has no body, so a wheel's paddles sweep through it.
 * For shielding half a wheel from the current. Water won't enter it because it's registered solid
 * (forceSolidOn) while its collision shape is empty, which is all a wheel looks at.
 */
public class BaffleBlock extends Block {
    public static final MapCodec<BaffleBlock> CODEC = simpleCodec(BaffleBlock::new);

    public BaffleBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected boolean isPathfindable(BlockState state, net.minecraft.world.level.pathfinder.PathComputationType type) {
        return false;
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(KineticBlock.tip("baffle").copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
