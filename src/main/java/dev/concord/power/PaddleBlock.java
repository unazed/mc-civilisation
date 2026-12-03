package dev.concord.power;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;

/** A wheel paddle: built in a ring round a water wheel hub, then taken into the wheel when it's assembled. */
public class PaddleBlock extends Block {
    public static final MapCodec<PaddleBlock> CODEC = simpleCodec(PaddleBlock::new);

    public PaddleBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(KineticBlock.tip("paddle", WheelBlockEntity.PADDLE_MASS).copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
