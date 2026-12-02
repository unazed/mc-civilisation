package dev.concord.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * A tree of pages: group headings (click to fold), pages under them, and actions (which run
 * something instead of opening a page). Folded groups stay folded while the screen is open.
 */
public final class Sidebar {
    public enum Kind { GROUP, PAGE, ACTION }

    /** id is a page's path or a group's key; group is the heading a page or action sits under (null at the top). */
    public record Node(Kind kind, String id, Component label, String group, Runnable action) {
        public static Node group(String id, Component label) {
            return new Node(Kind.GROUP, id, label, null, null);
        }

        public static Node page(String path, Component label, String group) {
            return new Node(Kind.PAGE, path, label, group, null);
        }

        public static Node action(Component label, String group, Runnable action) {
            return new Node(Kind.ACTION, "", label, group, action);
        }
    }

    private static final int ROW = 13;
    private List<Node> nodes = List.of();
    private final Folds folds = Folds.open();
    private int scroll;

    public void setNodes(List<Node> nodes) {
        this.nodes = nodes;
    }

    public void fold(String group) {
        folds.set(group, false);
    }

    public void unfold(String group) {
        folds.set(group, true);
    }

    private List<Node> visible() {
        return nodes.stream().filter(n -> n.group() == null || folds.isOpen(n.group())).toList();
    }

    /** The first page in the tree, for when the current one has gone. */
    public String firstPage() {
        for (Node n : nodes) if (n.kind() == Kind.PAGE) return n.id();
        return null;
    }

    public boolean has(String path) {
        for (Node n : nodes) if (n.kind() == Kind.PAGE && n.id().equals(path)) return true;
        return false;
    }

    public void render(GuiGraphics g, Font font, Rect r, String current, int mx, int my) {
        g.enableScissor(r.x(), r.y(), r.right(), r.bottom());
        int y = r.y() - scroll;
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (Node n : visible()) labels.add(n.label().getString());
        for (Node n : visible()) {
            boolean hover = r.contains(mx, my) && my >= y && my < y + ROW && n.kind() != Kind.GROUP;
            boolean selected = n.kind() == Kind.PAGE && n.id().equals(current);
            if (selected) g.fill(r.x(), y, r.right(), y + ROW, 0x60FFFFFF);
            else if (hover) g.fill(r.x(), y, r.right(), y + ROW, 0x30FFFFFF);
            int indent = n.group() == null ? 2 : 12;
            String label = n.label().getString();
            if (n.kind() == Kind.GROUP) label = folds.label(n.id(), label);
            int colour = n.kind() == Kind.GROUP ? 0xFFFFD27F : n.kind() == Kind.ACTION ? 0xFFA0C8FF : 0xFFFFFFFF;
            Page.text(g, font, label, r.x() + indent, y + 3, r.w() - indent - 2, colour, labels);
            y += ROW;
        }
        g.disableScissor();
    }

    /** Returns the page to open, or null (a fold, an action, or nothing). */
    public String click(Rect r, double mx, double my) {
        if (!r.contains(mx, my)) return null;
        int i = (int) ((my - r.y() + scroll) / ROW);
        List<Node> v = visible();
        if (i < 0 || i >= v.size()) return null;
        Node n = v.get(i);
        switch (n.kind()) {
            case GROUP -> {
                folds.toggle(n.id());
            }
            case ACTION -> n.action().run();
            case PAGE -> {
                return n.id();
            }
        }
        return null;
    }

    public boolean scroll(Rect r, double mx, double my, double amount) {
        if (!r.contains(mx, my)) return false;
        int max = Math.max(0, visible().size() * ROW - r.h());
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.round(amount * ROW)));
        return true;
    }
}
