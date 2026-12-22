package dev.concord.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * A popup for a long list: a search box over rows of an icon, a name and a dimmer detail, ten rows
 * at most (the wheel scrolls). Typing filters by name or detail; arrows move, enter picks, escape
 * closes. Rows marked pinned stay whatever's typed ("Auto"). Picking calls back with the row's index
 * in the list given. A short list of things with icons can go without the box ({@link #plain}); one of
 * plain words wants a {@link Popup}. {@link #filters} puts chips under the search box.
 */
public final class Picker extends Popup {
    /** A row: its icon (may be empty), its name, what's said after it in grey, and what's said on hovering it (both may be empty; both are searched). */
    public record Row(ItemStack icon, Component name, Component detail, Component tip, boolean pinned) {
        public static Row of(ItemStack icon, Component name, Component detail) {
            return of(icon, name, detail, Component.empty());
        }

        public static Row of(ItemStack icon, Component name, Component detail, Component tip) {
            return new Row(icon, name, detail, tip, false);
        }

        public static Row pinned(Component name) {
            return new Row(ItemStack.EMPTY, name, Component.empty(), Component.empty(), true);
        }
    }

    private static final int ROW = 14, SHOWN = 10, MAX_W = 300, ICON = 14, TICK = 12, CHIP = 13;
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070, GOLD = 0xFFFFD27F;

    private final List<Row> rows;
    private final List<String> words = new ArrayList<>();
    private final int current, x, y;
    private final IntConsumer pick;
    /** The rows matching what's typed (indices into rows), the first one shown, and the one the keys are on. */
    private final List<Integer> found = new ArrayList<>();
    private String query = "";
    private int top, cursor;
    /** The search box's height: 0 without one. */
    private int search = 14;
    private List<Filter> filters = List.of();
    /** The filter that's on, or -1. */
    private int filter = -1;
    /** The rows ticked, where several may be (null: one is picked), and who's told. */
    private java.util.TreeSet<Integer> ticked;
    private java.util.function.Consumer<java.util.Set<Integer>> picked;

    public Picker(int x, int y, List<Row> rows, int current, IntConsumer pick) {
        super(x, y, List.of(), current, pick);
        this.x = x;
        this.y = y;
        this.rows = rows;
        this.current = current;
        this.pick = pick;
        for (Row r : rows) words.add((r.name().getString() + " " + r.detail().getString() + " " + r.tip().getString()).toLowerCase(Locale.ROOT));
        filter();
        cursor = Math.max(0, found.indexOf(current));
        show(cursor);
    }

    /**
     * Several may be picked: a tick box a row (but the pinned ones). Clicking a box takes the row in or out and
     * leaves the list open; clicking a name picks that one alone, a pinned one none, and closes it.
     */
    public Picker ticks(java.util.Set<Integer> on, java.util.function.Consumer<java.util.Set<Integer>> picked) {
        this.ticked = new java.util.TreeSet<>(on);
        this.picked = picked;
        return this;
    }

    private void only(int row) {
        picked.accept(rows.get(row).pinned() ? java.util.Set.of() : java.util.Set.of(row));
    }

    /** A chip under the search box: its rows alone are listed while it's on. */
    public record Filter(ItemStack icon, Component name, java.util.Set<Integer> rows) {
    }

    /** Chips to narrow the list by, one on at a time ("All": none). */
    public Picker filters(List<Filter> filters) {
        this.filters = filters;
        return this;
    }

    private int chipWidth(Font font, int chip) {
        if (chip < 0) return font.width(Component.translatable("concord.screen.filter.all")) + 6;
        return Icon.room(filters.get(chip).icon()) + font.width(filters.get(chip).name()) + 6;
    }

    /** Where each chip is, "All" first, in a list so wide: as many to a line as fit. */
    private List<Rect> chips(Font font, int left, int top, int w) {
        List<Rect> out = new ArrayList<>();
        int cx = left + 4, cy = top + 2;
        for (int i = -1; i < filters.size(); i++) {
            int cw = Math.min(chipWidth(font, i), w - 8);
            if (cx > left + 4 && cx + cw > left + w - 4) {
                cx = left + 4;
                cy += CHIP + 2;
            }
            out.add(new Rect(cx, cy, cw, CHIP));
            cx += cw + 3;
        }
        return out;
    }

    /** What's over the rows: the search box, and the chips under it. */
    private int head(Font font, int w) {
        if (filters.isEmpty()) return search;
        List<Rect> chips = chips(font, 0, search, w);
        return chips.get(chips.size() - 1).bottom() + 2;
    }

    /** Without the search box: a list short enough to take in at once. */
    public Picker plain() {
        search = 0;
        return this;
    }

    private void filter() {
        found.clear();
        String q = query.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).pinned() || (filter < 0 || filters.get(filter).rows().contains(i)) && (q.isEmpty() || words.get(i).contains(q))) found.add(i);
        }
        cursor = 0;
        top = 0;
    }

    private int shown() {
        return Math.min(SHOWN, rows.size());
    }

    /** Scrolls so a found row is in view. */
    private void show(int i) {
        if (i < top) top = i;
        if (i >= top + shown()) top = i - shown() + 1;
        top = Math.max(0, Math.min(top, Math.max(0, found.size() - shown())));
    }

    private int nameWidth(Font font) {
        int w = 0;
        for (Row r : rows) w = Math.max(w, font.width(r.name()));
        return w;
    }

    private Rect bounds(Font font, int screenW, int screenH) {
        int detail = 0;
        for (Row r : rows) detail = Math.max(detail, font.width(r.detail()));
        int w = Math.max(140, Math.min(MAX_W, (ticked == null ? 0 : TICK) + ICON + 4 + nameWidth(font) + (detail > 0 ? 10 + detail : 0) + 14));
        w = Math.min(w, screenW - 4);
        int h = head(font, w) + shown() * ROW + 4;
        return new Rect(Math.max(2, Math.min(x, screenW - w - 2)), Math.max(2, Math.min(y, screenH - h - 2)), w, h);
    }

    @Override
    public void render(GuiGraphics g, Font font, int mx, int my, int screenW, int screenH) {
        Rect r = bounds(font, screenW, screenH);
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(r.x(), r.y(), r.right(), r.bottom(), 0xF0181818);
        g.renderOutline(r.x(), r.y(), r.w(), r.h(), 0xFF707070);
        // The search box: what's typed and a caret.
        if (search > 0) {
            boolean caret = System.currentTimeMillis() / 500 % 2 == 0;
            g.drawString(font, query + (caret ? "_" : ""), r.x() + 5, r.y() + 3, WHITE);
            if (query.isEmpty() && !caret) g.drawString(font, "…", r.x() + 5, r.y() + 3, DIM);
            g.fill(r.x() + 1, r.y() + search - 1, r.right() - 1, r.y() + search, 0xFF707070);
        }
        if (!filters.isEmpty()) {
            List<Rect> chips = chips(font, r.x(), r.y() + search, r.w());
            for (int i = 0; i < chips.size(); i++) {
                Rect c = chips.get(i);
                boolean on = i - 1 == filter;
                if (c.contains(mx, my)) g.fill(c.x(), c.y(), c.right(), c.bottom(), 0x30FFFFFF);
                g.renderOutline(c.x(), c.y(), c.w(), c.h(), on ? GOLD : 0xFF505050);
                Component name = i == 0 ? Component.translatable("concord.screen.filter.all") : filters.get(i - 1).name();
                int in = i == 0 ? 0 : Icon.line(g, filters.get(i - 1).icon(), c.x() + 2, c.y() + 3);
                Page.text(g, font, name, c.x() + 3 + in, c.y() + 3, c.w() - 5 - in, on ? GOLD : GREY);
            }
            int under = r.y() + head(font, r.w()) - 1;
            g.fill(r.x() + 1, under, r.right() - 1, under + 1, 0xFF707070);
        }
        int nameW = nameWidth(font), listY = r.y() + head(font, r.w()) + 2;
        boolean bar = found.size() > shown();
        int right = r.right() - (bar ? 6 : 3);
        List<Component> tip = null;
        for (int i = 0; i < shown() && top + i < found.size(); i++) {
            int index = found.get(top + i);
            Row row = rows.get(index);
            int ry = listY + i * ROW;
            boolean hover = mx >= r.x() && mx < r.right() && my >= ry && my < ry + ROW;
            if (hover || top + i == cursor) g.fill(r.x() + 1, ry, r.right() - 1, ry + ROW, hover ? 0x40FFFFFF : 0x20FFFFFF);
            int tx = r.x() + 5, left = r.x();
            if (ticked != null && !row.pinned()) {
                left += TICK;
                boolean on = hover && mx < left + 2;
                g.renderOutline(r.x() + 4, ry + 3, 8, 8, on ? WHITE : GREY);
                if (ticked.contains(index)) g.fill(r.x() + 6, ry + 5, r.x() + 10, ry + 9, GOLD);
            }
            if (!row.pinned()) {
                if (!row.icon().isEmpty()) {
                    g.pose().pushPose();
                    g.pose().translate(left + 3, ry + 1, 0);
                    g.pose().scale(0.75f, 0.75f, 1);
                    g.renderItem(row.icon(), 0, 0);
                    g.pose().popPose();
                }
                tx = left + 3 + ICON + 2;
            }
            Page.text(g, font, row.name(), tx, ry + 3, right - tx, index == current ? GOLD : WHITE);
            int dx = tx + nameW + 10;
            if (!row.pinned() && dx < right - 10) {
                Page.text(g, font, row.detail(), dx, ry + 3, right - dx, GREY);
                if (hover && font.width(row.detail()) > right - dx) tip = List.of(row.name(), row.detail().copy().withStyle(net.minecraft.ChatFormatting.GRAY));
            } else if (hover && !row.pinned() && !row.detail().getString().isEmpty()) {
                tip = List.of(row.name(), row.detail().copy().withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            if (hover && !row.tip().getString().isEmpty()) tip = List.of(row.tip());
        }
        if (found.isEmpty()) g.drawString(font, "—", r.x() + 5, listY + 3, DIM);
        if (bar) {
            int trackH = shown() * ROW, barH = Math.max(8, trackH * shown() / found.size());
            int barY = listY + (trackH - barH) * top / Math.max(1, found.size() - shown());
            g.fill(r.right() - 4, barY, r.right() - 2, barY + barH, 0xFF909090);
        }
        if (tip != null) g.renderComponentTooltip(font, tip, mx, my);
        g.pose().popPose();
    }

    /** Picks the row under the click and closes; a click in the search box keeps it open; one outside closes. */
    @Override
    public boolean click(Font font, double mx, double my, int screenW, int screenH) {
        Rect r = bounds(font, screenW, screenH);
        if (!r.contains(mx, my)) return true;
        int head = head(font, r.w());
        if (!filters.isEmpty() && my < r.y() + head) {
            List<Rect> chips = chips(font, r.x(), r.y() + search, r.w());
            for (int i = 0; i < chips.size(); i++) {
                if (!chips.get(i).contains(mx, my)) continue;
                filter = i - 1 == filter ? -1 : i - 1;
                filter();
            }
            return false;
        }
        int i = (int) Math.floor((my - r.y() - head - 2) / ROW);
        if (my < r.y() + head + 2 || i < 0 || i >= shown() || top + i >= found.size()) return false;
        int row = found.get(top + i);
        if (ticked == null) {
            pick.accept(row);
        } else if (rows.get(row).pinned() || mx >= r.x() + TICK + 2) {
            only(row);
        } else {
            if (!ticked.remove(row)) ticked.add(row);
            picked.accept(java.util.Set.copyOf(ticked));
            return false;
        }
        return true;
    }

    @Override
    public void scroll(double by) {
        top = Math.max(0, Math.min(top - (int) Math.signum(by), Math.max(0, found.size() - shown())));
    }

    /** Arrows move, enter picks (and closes), backspace takes a letter back. */
    @Override
    public boolean key(int key) {
        switch (key) {
            case GLFW.GLFW_KEY_DOWN -> cursor = Math.min(found.size() - 1, cursor + 1);
            case GLFW.GLFW_KEY_UP -> cursor = Math.max(0, cursor - 1);
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (cursor >= 0 && cursor < found.size()) {
                    if (ticked == null) pick.accept(found.get(cursor));
                    else only(found.get(cursor));
                }
                return true;
            }
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (!query.isEmpty()) {
                    query = query.substring(0, query.length() - 1);
                    filter();
                }
                return false;
            }
            default -> {
                return false;
            }
        }
        show(Math.max(0, cursor));
        return false;
    }

    @Override
    public void typed(char c) {
        if (search == 0 || c < ' ' || query.length() >= 40) return;
        query += c;
        filter();
        // The keys start on the first row that's a match, past what's pinned.
        for (int i = 0; i < found.size(); i++) {
            if (!rows.get(found.get(i)).pinned()) {
                cursor = i;
                break;
            }
        }
    }
}
