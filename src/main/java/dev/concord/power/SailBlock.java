package dev.concord.power;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;

/** A windmill sail: built in four arms round a windmill hub, then taken into the mill when it's assembled. */
public class SailBlock extends Block {
    public static final MapCodec<SailBlock> CODEC = simpleCodec(SailBlock::new);

    public SailBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(KineticBlock.tip("sail", WindmillBlockEntity.SAIL_MASS).copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
