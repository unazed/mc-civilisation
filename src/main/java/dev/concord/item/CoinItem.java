package dev.concord.item;

import dev.concord.ConcordRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** A struck coin: called what its settlement called it, else by its metal. Its face is drawn by client/CoinModel. */
public class CoinItem extends Item {
    public CoinItem(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        Coin c = stack.get(ConcordRegistry.COIN.get());
        return c == null || c.name().isEmpty() ? super.getName(stack) : Component.literal(c.name());
    }

    /** Where it was struck: its settlement and colony. */
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Coin c = stack.get(ConcordRegistry.COIN.get());
        if (c == null || c.town().isEmpty()) return;
        lines.add((c.colony().isEmpty() ? Component.translatable("concord.coin.struck", c.town())
                : Component.translatable("concord.coin.struck_colony", c.town(), c.colony())).withStyle(ChatFormatting.GRAY));
    }
}
