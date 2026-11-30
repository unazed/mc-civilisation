package dev.concord.client.admin;

import dev.concord.client.ui.Rect;
import dev.concord.client.ui.UiContext;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Text that opens another page when clicked; collected while drawing, checked on click. */
final class Links {
    private record Link(Rect at, String path, String focus) {
    }

    private final List<Link> links = new ArrayList<>();

    void clear() {
        links.clear();
    }

    /** Draws text that links to path (underlined on hover); returns its width. */
    int draw(GuiGraphics g, UiContext ui, Component text, int x, int y, int colour, String path, String focus) {
        int w = ui.font().width(text);
        Rect r = new Rect(x, y - 1, w, 10);
        boolean hover = r.contains(ui.mouseX(), ui.mouseY());
        g.drawString(ui.font(), hover ? text.copy().withStyle(net.minecraft.ChatFormatting.UNDERLINE) : text, x, y, colour);
        links.add(new Link(r, path, focus));
        return w;
    }

    boolean click(UiContext ui, double x, double y) {
        for (Link l : links) {
            if (l.at().contains(x, y)) {
                ui.navigate(l.path(), l.focus());
                return true;
            }
        }
        return false;
    }
}
