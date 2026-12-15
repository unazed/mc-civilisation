package dev.concord.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * A plain screen that hosts the kit's components (Table, Cell, Popup) outside the admin menu:
 * it's the UiContext they need, drawing popups and tooltips on top. Subclasses draw in draw()
 * and take clicks and scrolls in pressed() and scrolled().
 */
public abstract class KitScreen extends Screen implements UiContext {
    private Popup popup;
    private List<Component> tip;
    private int mx, my;

    protected KitScreen(Component title) {
        super(title);
    }

    protected abstract void draw(GuiGraphics g);

    protected boolean pressed(double x, double y, int button) {
        return false;
    }

    protected boolean scrolled(double x, double y, double amount) {
        return false;
    }

    /** The mouse moved with a button held (a Split being dragged, say). */
    protected boolean dragged(double x, double y) {
        return false;
    }

    /** The mouse button came up. */
    protected boolean released(double x, double y) {
        return false;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (dragged(x, y)) return true;
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (released(x, y)) return true;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public Font font() {
        return font;
    }

    @Override
    public int mouseX() {
        return mx;
    }

    @Override
    public int mouseY() {
        return my;
    }

    @Override
    public <T extends AbstractWidget> T add(T widget) {
        return addRenderableWidget(widget);
    }

    @Override
    public void tooltip(List<Component> lines) {
        tip = lines;
    }

    /** A plain screen has no pages: navigation does nothing. */
    @Override
    public void navigate(String path, String focus) {
    }

    @Override
    public void rebuild() {
        rebuildWidgets();
    }

    @Override
    public void popup(Popup popup) {
        this.popup = popup;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        mx = mouseX;
        my = mouseY;
        tip = null;
        super.render(g, mouseX, mouseY, partialTick);
        if (popup != null) { // nothing under a popup reacts to the mouse
            mx = -1;
            my = -1;
        }
        draw(g);
        if (popup != null) popup.render(g, font, mouseX, mouseY, width, height);
        else if (tip != null) g.renderComponentTooltip(font, tip, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (popup != null) {
            Popup open = popup;
            if (open.click(font, x, y, width, height) && popup == open) popup = null; // picking may have opened another
            return true;
        }
        if (super.mouseClicked(x, y, button)) return true;
        return pressed(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (popup != null) {
            popup.scroll(scrollY);
            return true;
        }
        if (scrolled(x, y, scrollY)) return true;
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (TitleEdit.key(key, scan, mods)) return true;
        if (popup != null) { // every key is the popup's while it's open (typing in a Picker mustn't close the screen)
            Popup open = popup;
            if ((key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE || open.key(key)) && popup == open) popup = null;
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (TitleEdit.typed(c, mods)) return true;
        if (popup != null) {
            popup.typed(c);
            return true;
        }
        return super.charTyped(c, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
