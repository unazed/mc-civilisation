package dev.concord.item;

import dev.concord.ConcordRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;


/** A struck coin: called what its settlement called it, else by its metal. Its face is drawn by client/CoinModel. */
public class CoinItem extends Item implements Carded {
    public CoinItem(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        Coin c = stack.get(ConcordRegistry.COIN.get());
        return c == null || c.name().isEmpty() ? super.getName(stack) : Component.literal(c.name());
    }

    @Override
    public void card(Card card, ItemStack stack) {
        Coin c = stack.get(ConcordRegistry.COIN.get());
        if (c != null && !c.town().isEmpty()) card.text(Card.Fact.STRUCK, Component.literal(c.colony().isEmpty() ? c.town() : c.town() + ", " + c.colony()));
    }
}
