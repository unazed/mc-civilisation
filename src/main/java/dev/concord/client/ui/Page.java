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
}
