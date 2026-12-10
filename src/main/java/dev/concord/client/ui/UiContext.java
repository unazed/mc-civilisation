package dev.concord.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;

import java.util.List;

/** What a page can ask of the screen that hosts it. */
public interface UiContext {
    Font font();

    int mouseX();

    int mouseY();

    /** Adds a vanilla widget for this build of the page; it goes when the page is rebuilt. */
    <T extends AbstractWidget> T add(T widget);

    /** Shows these lines as a tooltip this frame. */
    void tooltip(List<Component> lines);

    /** Text cut to fit width, with an ellipsis: hovering one that was cut shows it whole. Any text that might not fit is drawn so. */
    default void text(GuiGraphics g, Component text, int x, int y, int width, int colour) {
        Font f = font();
        if (f.width(text) <= width) {
            g.drawString(f, text, x, y, colour);
            return;
        }
        Page.text(g, f, text, x, y, Math.max(0, width), colour);
        if (new Rect(x, y - 1, Math.max(0, width), 10).contains(mouseX(), mouseY())) tooltip(List.of(text));
    }

    /** As text, its right end at right (a value in a row of label and value). */
    default void textRight(GuiGraphics g, Component text, int right, int y, int width, int colour) {
        int w = Math.min(font().width(text), Math.max(0, width));
        text(g, text, right - w, y, width, colour);
    }

    /** Shows the tooltip if the mouse is inside r. */
    default void tooltipIf(Rect r, List<Component> lines) {
        if (lines != null && !lines.isEmpty() && r.contains(mouseX(), mouseY())) tooltip(lines);
    }

    /** Opens the page at path, handing it focus (a row to select, say; may be null). */
    void navigate(String path, String focus);

    /** Builds the page's widgets again (after its state changed what they'd be). */
    void rebuild();

    /** Opens a little menu on top of everything; null closes it. */
    void popup(Popup popup);
}
