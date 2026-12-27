package dev.concord.item;

import net.minecraft.world.item.ItemStack;

/** A block or item that has something to say on its card past what it is ({@link Card}): what it needs and stands, and how it's used. */
public interface Carded {
    void card(Card card, ItemStack stack);

    /** What its words are kept under (concord.card.&lt;key&gt;), where several share them; null: its own name. */
    default String cardKey() {
        return null;
    }
}
