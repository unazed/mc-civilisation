package dev.concord.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A wide screen with a sidebar tree of pages on the left and the open page on the right. Subclasses
 * give the tree and make pages by path; a page keeps its state for as long as the screen is open.
 */
public abstract class ShellScreen extends Screen implements UiContext {
    private static final int MARGIN = 8, SIDEBAR = 112, GAP = 10, FOOTER = 32;
    protected final Sidebar sidebar = new Sidebar();
    private final Map<String, Page> pages = new HashMap<>();
    private String path;
    private Popup popup;
    private List<Component> tip;
    private int mx, my;

    protected ShellScreen(Component title, String start) {
        super(title);
        this.path = start;
    }

    /** The sidebar's nodes, from the current data. */
    protected abstract List<Sidebar.Node> tree();

    /** A new page for path, or null if there's no such page. */
    protected abstract Page createPage(String path);

    /** Adds the buttons along the bottom, centred under the page (y is their top). */
    protected void footer(int y) {
    }

    /** Drawn when there's no page at all (say, nothing to manage yet). */
    protected void renderEmpty(GuiGraphics g) {
    }

    public String path() {
        return path;
    }

    protected Page page() {
        if (path == null) return null;
        return pages.computeIfAbsent(path, this::createPage);
    }

    /** Forget pages that no longer exist in the tree (a disbanded settlement's, say). */
    private void prune() {
        pages.keySet().removeIf(p -> !sidebar.has(p));
    }

    private Rect sidebarRect() {
        return new Rect(MARGIN, MARGIN, SIDEBAR, height - MARGIN - FOOTER - 4);
    }

    protected Rect area() {
        int x = MARGIN + SIDEBAR + GAP;
        return new Rect(x, MARGIN + 2, width - x - MARGIN, height - MARGIN - FOOTER - 6);
    }

    @Override
    protected void init() {
        sidebar.setNodes(tree());
        prune();
        if (path == null || !sidebar.has(path)) path = sidebar.firstPage();
        Page p = page();
        if (p != null) p.init(this, area());
        footer(height - FOOTER + 6);
    }

    /** Call after new data: rebuilds the widgets if the tree or the page's widgets would change. */
    protected void dataChanged(String before) {
        if (!before.equals(shapeKey())) rebuildWidgets();
    }

    /** Everything the widgets depend on: take it before new data arrives and pass it to dataChanged. */
    protected String shapeKey() {
        StringBuilder b = new StringBuilder();
        for (Sidebar.Node n : tree()) b.append(n.kind()).append(n.id()).append(n.label().getString()).append(';');
        Page p = page();
        if (p != null) b.append('|').append(p.widgetKey());
        return b.toString();
    }

    // ---- UiContext ----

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

    @Override
    public void navigate(String path, String focus) {
        if (sidebar.has(path)) this.path = path;
        popup = null;
        Page p = page();
        if (p != null && focus != null) p.focus(focus);
        rebuildWidgets();
    }

    @Override
    public void rebuild() {
        rebuildWidgets();
    }

    @Override
    public void popup(Popup popup) {
        this.popup = popup;
    }

    // ---- drawing ----

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(4, 4, width - 4, height - 4, 0xC0101010);
        g.renderOutline(4, 4, width - 8, height - 8, 0xFF3A3A3A);
        int dx = MARGIN + SIDEBAR + GAP / 2;
        g.fill(dx, 4, dx + 1, height - FOOTER, 0xFF3A3A3A);
        g.fill(4, height - FOOTER, width - 4, height - FOOTER + 1, 0xFF3A3A3A);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        mx = mouseX;
        my = mouseY;
        tip = null;
        super.render(g, mouseX, mouseY, partialTick);
        // With a popup open, nothing under it reacts to the mouse.
        if (popup != null) {
            mx = -1;
            my = -1;
        }
        sidebar.render(g, font, sidebarRect(), path, mx, my);
        Page p = page();
        if (p != null) p.render(g, this, area());
        else renderEmpty(g);
        if (popup != null) popup.render(g, font, mouseX, mouseY, width, height);
        else if (tip != null) g.renderComponentTooltip(font, tip, mouseX, mouseY);
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (popup != null) {
            Popup open = popup;
            popup = null;
            open.click(font, x, y, width, height);
            return true;
        }
        if (super.mouseClicked(x, y, button)) return true;
        String open = sidebar.click(sidebarRect(), x, y);
        if (open != null) {
            navigate(open, null);
            return true;
        }
        Page p = page();
        return p != null && p.click(this, area(), x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (popup != null) return true;
        if (sidebar.scroll(sidebarRect(), x, y, scrollY)) return true;
        Page p = page();
        if (p != null && p.scroll(this, area(), x, y, scrollY)) return true;
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (popup != null && key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            popup = null;
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
