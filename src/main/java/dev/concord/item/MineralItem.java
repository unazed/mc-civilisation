package dev.concord.item;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.function.Function;

/**
 * A raw mineral, or something made of one (crushed ore). Its name is the viewer's: on a client it's in the enchanting table's signs as
 * far as that player's colony hasn't read it (ClientState.goodName), so nothing about the stack
 * itself changes as it's deciphered. The server, and anything before the client has set the
 * namer, sees the plain name.
 */
public class MineralItem extends Item {
    /** Gives a mineral's shown name from its item id; the client sets it at start-up. */
    private static Function<String, Component> namer;

    public MineralItem(Properties properties) {
        super(properties);
    }

    public static void namer(Function<String, Component> to) {
        namer = to;
    }

    @Override
    public Component getName(ItemStack stack) {
        Function<String, Component> n = namer;
        return n == null ? super.getName(stack) : n.apply(BuiltInRegistries.ITEM.getKey(this).toString());
    }
}
