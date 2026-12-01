package dev.concord.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/**
 * A name that becomes a text box when clicked (a villager's, a structure's): Enter saves, Esc or
 * a click elsewhere cancels. One edit is open at a time; host screens hand it their keys first
 * (key, typed) and stop it when they close.
 */
public final class TitleEdit {
    private static TitleEdit active;

    private final int boxWidth;
    private boolean flat;
    private EditBox box;
    private Consumer<String> save;
    private Rect at;

    public TitleEdit(int boxWidth) {
        this.boxWidth = boxWidth;
    }

    /** Drawn without a shadow, like a container screen's labels. */
    public TitleEdit flat() {
        flat = true;
        return this;
    }

    public boolean editing() {
        return active == this && box != null;
    }

    /** Draws text at x, y (underlined on hover), or the box while editing. */
    public void render(GuiGraphics g, Font font, Component text, int x, int y, int colour, int mouseX, int mouseY) {
        at = new Rect(x, y - 1, font.width(text), 10);
        if (editing()) {
            box.render(g, mouseX, mouseY, 0);
            return;
        }
        boolean hover = at.contains(mouseX, mouseY);
        g.drawString(font, hover ? text.copy().withStyle(net.minecraft.ChatFormatting.UNDERLINE) : text, x, y, colour, !flat);
    }

    /**
     * A click: on the text it starts editing (current is the name now, "" for none; hint shows
     * when it's empty), inside the box it goes to the box, anywhere else it cancels. True when used.
     */
    public boolean click(Font font, double mx, double my, String current, Component hint, int maxLength, Consumer<String> save) {
        if (editing()) {
            if (box.isMouseOver(mx, my)) return box.mouseClicked(mx, my, 0);
            stop();
            return false;
        }
        if (at == null || !at.contains(mx, my)) return false;
        if (active != null) active.box = null;
        box = new EditBox(font, at.x() - 2, at.y() - 3, boxWidth, 14, hint);
        box.setMaxLength(maxLength);
        box.setValue(current);
        box.setHint(hint);
        box.setFocused(true);
        this.save = save;
        active = this;
        return true;
    }

    /**
     * Starts editing in a box over r, for a value that isn't this edit's own text (a table cell's
     * number, say). The host draws it with {@link #renderOpen} and passes clicks to {@link #click}
     * while it's {@link #editing}.
     */
    public void open(Font font, Rect r, String current, int maxLength, Consumer<String> save) {
        if (active != null) active.box = null;
        box = new EditBox(font, r.x(), r.y() - 1, Math.max(r.w(), boxWidth), 14, Component.empty());
        box.setMaxLength(maxLength);
        box.setValue(current);
        box.setFocused(true);
        this.save = save;
        active = this;
    }

    /** Draws the box of an edit started with {@link #open}, on top of what's under it. */
    public void renderOpen(GuiGraphics g, int mouseX, int mouseY) {
        if (!editing()) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        box.render(g, mouseX, mouseY, 0);
        g.pose().popPose();
    }

    /** A key for the open edit, if any: Enter saves, Esc cancels, the rest types. True when used. */
    public static boolean key(int key, int scan, int mods) {
        if (active == null || active.box == null) return false;
        if (key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER) {
            TitleEdit e = active;
            String value = e.box.getValue().strip();
            stop();
            e.save.accept(value);
            return true;
        }
        if (key == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
            stop();
            return true;
        }
        active.box.keyPressed(key, scan, mods);
        return true;
    }

    public static boolean typed(char c, int mods) {
        if (active == null || active.box == null) return false;
        return active.box.charTyped(c, mods);
    }

    /** Closes the open edit without saving. */
    public static void stop() {
        if (active != null) active.box = null;
        active = null;
    }
}
