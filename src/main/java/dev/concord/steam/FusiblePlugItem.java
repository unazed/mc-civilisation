package dev.concord.steam;

import dev.concord.item.Carded;
import dev.concord.item.Card;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;


/** A boiler's fusible plug: used on a boiler's front it's fitted in the crown (BoilerBlock). */
public class FusiblePlugItem extends Item implements Carded {
    public FusiblePlugItem(Properties properties) {
        super(properties);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.num(Card.Fact.MELTS, Math.round(dev.concord.sim.flows.Boiler.PLUG_MELTS - dev.concord.sim.flows.Boiler.ZERO)).does(Card.Button.USE, "fit_plug");
    }
}
