package dev.concord;

import dev.concord.sim.mining.Lore;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

/** Names a colony can't read yet, drawn in the enchanting table's signs (vanilla's alt font). */
public final class Glyphs {
    private static final ResourceLocation ALT = ResourceLocation.withDefaultNamespace("alt");

    private Glyphs() {
    }

    /** The whole text in signs. */
    public static MutableComponent of(String text) {
        return Component.literal(text).withStyle(s -> s.withFont(ALT));
    }

    /** A name read as far as fraction (0..1; under 0: not at all): its first letters plain, the rest in signs. */
    public static MutableComponent name(String name, double fraction) {
        int n = Lore.readable(name, fraction);
        if (n >= name.length()) return Component.literal(name);
        if (n == 0) return of(name);
        return Component.literal(name.substring(0, n)).append(of(name.substring(n)));
    }
}
