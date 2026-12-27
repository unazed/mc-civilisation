package dev.concord.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The journal's words as drawn: wrapped, with links in them ("[quern|concord:quern]" reads "quern"), and what's under the mouse. */
final class RichText {
    /** A line as drawn: where, and its text. */
    private record Line(FormattedCharSequence text, int x, int y) {
    }

    private static final Pattern ITEM = Pattern.compile("\\[([^\\[\\]|]+)\\|([a-z_]+:[a-z_0-9]+)]");
    private final List<Line> drawn = new ArrayList<>();
    private int clipTop, clipBottom;

    static boolean jei() {
        return net.neoforged.fml.ModList.get().isLoaded("jei");
    }

    /** Words as written, a "%" in them only that (I18n.get would take it for a format). */
    static String lang(String key) {
        return net.minecraft.locale.Language.getInstance().getOrDefault(key);
    }

    /** Words as written, their figures worked out. */
    static String raw(String key) {
        return dev.concord.sim.JournalFigures.fill(lang(key));
    }

    /** A link to anything, underlined. */
    static MutableComponent to(String label, String where) {
        return Component.literal(label).withStyle(s -> s.withUnderlined(true).withInsertion(where));
    }

    /** An item's name as a link: to how it's made, or its page in the index (plain if there's neither). */
    static MutableComponent link(String label, String item) {
        ResourceLocation id = ResourceLocation.parse(item);
        return BuiltInRegistries.ITEM.containsKey(id) && (jei() || IndexPage.has(BuiltInRegistries.ITEM.get(id))) ? to(label, item) : Component.literal(label);
    }

    /** Words with their items as links. */
    static Component rich(String text) {
        MutableComponent out = Component.empty();
        Matcher m = ITEM.matcher(text);
        int at = 0;
        while (m.find()) {
            out.append(text.substring(at, m.start())).append(link(m.group(1), m.group(2)));
            at = m.end();
        }
        return out.append(text.substring(at));
    }

    /** The words alone, for searching. */
    static String plain(String text) {
        return ITEM.matcher(text).replaceAll("$1");
    }

    /** A new frame, drawn between these. */
    void clear(int top, int bottom) {
        drawn.clear();
        clipTop = top;
        clipBottom = bottom;
    }

    /** Text wrapped to a width, its lines remembered; the y under it. */
    int lines(GuiGraphics g, Font font, Component text, int x, int y, int w, int colour) {
        for (var line : font.split(text, w)) {
            g.drawString(font, line, x, y, colour);
            drawn.add(new Line(line, x, y));
            y += 10;
        }
        return y;
    }

    /** What the link under a point goes to, or null. */
    String at(Font font, double mx, double my) {
        if (my < clipTop || my >= clipBottom) return null;
        for (Line l : drawn) {
            if (my < l.y() - 1 || my >= l.y() + 9 || mx < l.x() || mx >= l.x() + font.width(l.text())) continue;
            var style = font.getSplitter().componentStyleAtWidth(l.text(), (int) (mx - l.x()));
            return style == null ? null : style.getInsertion();
        }
        return null;
    }

    /** Whether JEI has anything that makes an item. */
    static boolean made(net.minecraft.world.item.ItemStack stack) {
        return jei() && dev.concord.compat.jei.JeiLinks.made(stack);
    }

    /** Opens JEI on how an item's made. */
    static void recipe(net.minecraft.world.item.ItemStack stack) {
        if (jei()) dev.concord.compat.jei.JeiLinks.recipe(stack);
    }

    /** A scrollbar down the right of a space, where there's more than fits. */
    static void bar(GuiGraphics g, int right, int top, int bottom, int scroll, int most) {
        if (most <= 0) return;
        int track = bottom - top, len = Math.max(8, track * track / (track + most)), at = (track - len) * scroll / most;
        g.fill(right - 2, top, right, bottom, 0x40FFFFFF);
        g.fill(right - 2, top + at, right, top + at + len, 0xFFA0A0A0);
    }
}
