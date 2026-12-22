package dev.concord.item;

import dev.concord.ConcordRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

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
}
