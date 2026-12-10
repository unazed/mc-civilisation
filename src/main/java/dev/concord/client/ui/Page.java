package dev.concord.client.ui;

import net.minecraft.client.gui.GuiGraphics;

/**
 * One page of a ShellScreen. Pages live as long as the screen, so they keep their own state
 * (selection, scroll) across data updates; widgets are added afresh in init each build.
 */
public interface Page {
    /** Adds vanilla widgets inside area. */
    default void init(UiContext ui, Rect area) {
    }

    void render(net.minecraft.client.gui.GuiGraphics g, UiContext ui, Rect area);

    default boolean click(UiContext ui, Rect area, double x, double y, int button) {
        return false;
    }

    default boolean scroll(UiContext ui, Rect area, double x, double y, double amount) {
        return false;
    }

    /** The mouse moved with a button held (a Split being dragged, say). */
    default boolean drag(UiContext ui, Rect area, double x, double y) {
        return false;
    }

    /** The mouse button came up. */
    default boolean release(UiContext ui, Rect area) {
        return false;
    }

    /** Something to select or show, from a link. */
    default void focus(String focus) {
    }

    /** Whatever the widgets depend on: when it changes after new data, the page is rebuilt. */
    default String widgetKey() {
        return "";
    }

    /** Draws text wrapped to width; returns the y under it. */
    static int wrapped(GuiGraphics g, net.minecraft.client.gui.Font font, net.minecraft.network.chat.Component text, int x, int y, int width, int colour) {
        for (net.minecraft.util.FormattedCharSequence line : font.split(text, width)) {
            g.drawString(font, line, x, y, colour);
            y += 10;
        }
        return y;
    }

    /** Draws text cut to fit width, with an ellipsis. */
    static void text(GuiGraphics g, net.minecraft.client.gui.Font font, String s, int x, int y, int width, int colour) {
        if (font.width(s) > width) s = font.plainSubstrByWidth(s, Math.max(0, width - font.width("…"))) + "…";
        g.drawString(font, s, x, y, colour);
    }

    /** As above, cut so it stays told apart from the names shown beside it (see {@link #fit}). */
    /** Styled text cut to fit width, keeping its styling (a name partly in signs). */
    public static void text(GuiGraphics g, net.minecraft.client.gui.Font font, net.minecraft.network.chat.Component c, int x, int y, int width, int colour) {
        if (font.width(c) <= width) {
            g.drawString(font, c, x, y, colour);
            return;
        }
        net.minecraft.network.chat.FormattedText cut = font.substrByWidth(c, Math.max(0, width - font.width("…")));
        g.drawString(font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                net.minecraft.network.chat.FormattedText.composite(cut, net.minecraft.network.chat.FormattedText.of("…"))), x, y, colour);
    }

    static void text(GuiGraphics g, net.minecraft.client.gui.Font font, String s, int x, int y, int width, int colour,
                     java.util.Collection<String> beside) {
        g.drawString(font, fit(font, s, width, beside), x, y, colour);
    }

    /**
     * Text cut to fit width. Where it starts the same as one of the names beside it ("Bakehouse
     * (flour)", "Bakehouse (wheat)"), the shared start is what's shortened, from the word where
     * they part: "Bake… (flour)". If even that's too wide, the end is cut too: "B… (flo…".
     */
    static String fit(net.minecraft.client.gui.Font font, String s, int width, java.util.Collection<String> beside) {
        if (font.width(s) <= width) return s;
        String dots = "…";
        int shared = 0;
        for (String o : beside) {
            if (o == null || o.equals(s)) continue;
            int n = 0, max = Math.min(o.length(), s.length());
            while (n < max && o.charAt(n) == s.charAt(n)) n++;
            shared = Math.max(shared, n);
        }
        // Part at the start of the word where they differ: only where a whole word or more is shared
        // ("Farm" and "Forester's lodge" share an F, which is no reason to cut "F…orester'…").
        int cut = shared == 0 ? -1 : s.lastIndexOf(' ', Math.min(shared, s.length() - 1));
        if (cut <= 0) return font.plainSubstrByWidth(s, Math.max(0, width - font.width(dots))) + dots;
        String head = s.substring(0, cut), tail = s.substring(cut);
        int room = width - font.width(dots) - font.width(tail);
        String kept = font.plainSubstrByWidth(head, Math.max(0, room));
        if (!kept.isEmpty()) return kept + dots + tail;
        // The different part alone is too wide: keep a letter of the start, and cut the end too.
        String first = head.substring(0, 1);
        int rest = width - font.width(first) - 2 * font.width(dots);
        return first + dots + font.plainSubstrByWidth(tail, Math.max(0, rest)) + dots;
    }
}
