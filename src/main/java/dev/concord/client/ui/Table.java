package dev.concord.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * A scrolling table of rows of T: click a header to sort by it (again to reverse), click a row to
 * select it. Rows are matched across updates by a key, so the selection survives new data.
 */
public final class Table<T> {
    public static final int ROW = 12, HEADER = 14;
    private static final int GREY = 0xFFA0A0A0, WHITE = 0xFFFFFFFF;

    /** Something a cell does when clicked, given where it was drawn. */
    public interface Click<T> {
        void click(T row, Rect cell, double mx, int button);
    }

    /** A column; width 0 shares the space left over. */
    public static final class Column<T> {
        final Component header;
        final int width;
        final Function<T, String> text;
        ToIntFunction<T> colour = t -> WHITE;
        Comparator<T> sort;
        Function<T, List<Component>> tip;
        Click<T> click;
        boolean right, centre;

        public Column(Component header, int width, Function<T, String> text) {
            this.header = header;
            this.width = width;
            this.text = text;
        }

        public Column<T> colour(ToIntFunction<T> colour) {
            this.colour = colour;
            return this;
        }

        public Column<T> sort(Comparator<T> sort) {
            this.sort = sort;
            return this;
        }

        public Column<T> tip(Function<T, List<Component>> tip) {
            this.tip = tip;
            return this;
        }

        /** Clicking the cell does this instead of selecting the row. */
        public Column<T> click(Click<T> click) {
            this.click = click;
            return this;
        }

        /** Centred in its cell (for a cell split into left and right click halves, say). */
        public Column<T> centre() {
            this.centre = true;
            return this;
        }

        public Column<T> right() {
            this.right = true;
            return this;
        }
    }

    private final List<Column<T>> columns = new ArrayList<>();
    private final Function<T, Object> key;
    private List<T> rows = List.of();
    private Object selected;
    private Consumer<T> onSelect = t -> {
    };
    private int sortColumn = -1;
    private boolean descending;
    private int scroll;
    private Component empty = Component.empty();

    public Table(Function<T, Object> key) {
        this.key = key;
    }

    public Table<T> column(Column<T> c) {
        columns.add(c);
        return this;
    }

    public Table<T> onSelect(Consumer<T> onSelect) {
        this.onSelect = onSelect;
        return this;
    }

    public Table<T> empty(Component empty) {
        this.empty = empty;
        return this;
    }

    public void setRows(List<T> rows) {
        List<T> sorted = new ArrayList<>(rows);
        if (sortColumn >= 0 && columns.get(sortColumn).sort != null) {
            Comparator<T> c = columns.get(sortColumn).sort;
            sorted.sort(descending ? c.reversed() : c);
        }
        this.rows = sorted;
    }

    public T selected() {
        for (T t : rows) if (Objects.equals(key.apply(t), selected)) return t;
        return null;
    }

    /** The selected row's key (it may not be among the rows yet, if new data hasn't been drawn). */
    public Object selectedKey() {
        return selected;
    }

    public void select(Object rowKey) {
        selected = rowKey;
        scrollTo(rowKey);
    }

    private void scrollTo(Object rowKey) {
        for (int i = 0; i < rows.size(); i++) {
            if (Objects.equals(key.apply(rows.get(i)), rowKey)) {
                scroll = Math.max(0, i - 2) * ROW;
                return;
            }
        }
    }

    private int[] widths(int total) {
        int fixed = 0, flex = 0;
        for (Column<T> c : columns) {
            if (c.width > 0) fixed += c.width;
            else flex++;
        }
        int share = flex == 0 ? 0 : Math.max(20, (total - fixed) / flex);
        int[] out = new int[columns.size()];
        for (int i = 0; i < out.length; i++) out[i] = columns.get(i).width > 0 ? columns.get(i).width : share;
        return out;
    }

    public void render(GuiGraphics g, UiContext ui, Rect r) {
        var font = ui.font();
        int[] w = widths(r.w());
        int x = r.x();
        for (int i = 0; i < columns.size(); i++) {
            Column<T> c = columns.get(i);
            String h = c.header.getString() + (i == sortColumn ? (descending ? " ▾" : " ▴") : "");
            int tx = c.right ? x + w[i] - 4 - font.width(h) : c.centre ? x + (w[i] - font.width(h)) / 2 : x + 2;
            g.drawString(font, h, tx, r.y() + 2, c.sort != null && new Rect(x, r.y(), w[i], HEADER).contains(ui.mouseX(), ui.mouseY()) ? WHITE : GREY);
            x += w[i];
        }
        g.fill(r.x(), r.y() + HEADER - 2, r.right(), r.y() + HEADER - 1, 0xFF3A3A3A);
        Rect body = r.below(HEADER, 0);
        if (rows.isEmpty()) {
            g.drawString(font, empty, body.x() + 2, body.y() + 3, GREY);
            return;
        }
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() * ROW - body.h())));
        g.enableScissor(body.x(), body.y(), body.right(), body.bottom());
        for (int n = 0; n < rows.size(); n++) {
            int y = body.y() + n * ROW - scroll;
            if (y + ROW < body.y() || y > body.bottom()) continue;
            T row = rows.get(n);
            boolean sel = Objects.equals(key.apply(row), selected);
            boolean hover = body.contains(ui.mouseX(), ui.mouseY()) && ui.mouseY() >= y && ui.mouseY() < y + ROW;
            if (sel || hover) g.fill(body.x(), y, body.right(), y + ROW, sel ? 0x50FFFFFF : 0x28FFFFFF);
            x = r.x();
            for (int i = 0; i < columns.size(); i++) {
                Column<T> c = columns.get(i);
                String s = c.text.apply(row);
                int colour = c.colour.applyAsInt(row);
                if (c.right) {
                    int sw = Math.min(font.width(s), w[i] - 6);
                    Page.text(g, font, s, x + w[i] - 4 - sw, y + 2, w[i] - 6, colour);
                } else if (c.centre) {
                    int sw = Math.min(font.width(s), w[i] - 6);
                    Page.text(g, font, s, x + (w[i] - sw) / 2, y + 2, w[i] - 6, colour);
                } else {
                    Page.text(g, font, s, x + 2, y + 2, w[i] - 6, colour);
                }
                Rect cell = new Rect(x, y, w[i], ROW);
                if (c.tip != null && body.contains(ui.mouseX(), ui.mouseY()) && cell.contains(ui.mouseX(), ui.mouseY())) {
                    ui.tooltip(c.tip.apply(row));
                }
                x += w[i];
            }
        }
        g.disableScissor();
        if (rows.size() * ROW > body.h()) { // scroll bar
            int bar = Math.max(10, body.h() * body.h() / (rows.size() * ROW));
            int by = body.y() + (body.h() - bar) * scroll / Math.max(1, rows.size() * ROW - body.h());
            g.fill(r.right() - 2, by, r.right(), by + bar, 0x80FFFFFF);
        }
    }

    public boolean click(UiContext ui, Rect r, double mx, double my, int button) {
        if (!r.contains(mx, my)) return false;
        int[] w = widths(r.w());
        int x = r.x(), col = -1;
        for (int i = 0; i < w.length; i++) {
            if (mx >= x && mx < x + w[i]) {
                col = i;
                break; // x stays at this column's left edge
            }
            x += w[i];
        }
        if (my < r.y() + HEADER) {
            if (col >= 0 && columns.get(col).sort != null) {
                if (sortColumn == col) descending = !descending;
                else {
                    sortColumn = col;
                    descending = false;
                }
                setRows(rows);
            }
            return true;
        }
        int n = (int) ((my - r.y() - HEADER + scroll) / ROW);
        if (n < 0 || n >= rows.size()) return true;
        T row = rows.get(n);
        if (col >= 0 && columns.get(col).click != null) {
            int y = r.y() + HEADER + n * ROW - scroll;
            columns.get(col).click.click(row, new Rect(x, y, w[col], ROW), mx, button);
            return true;
        }
        Object k = key.apply(row);
        selected = Objects.equals(selected, k) ? null : k;
        onSelect.accept(selected == null ? null : row);
        return true;
    }

    public boolean scroll(Rect r, double mx, double my, double amount) {
        if (!r.contains(mx, my)) return false;
        scroll = Math.max(0, scroll - (int) Math.round(amount * ROW * 2));
        return true;
    }
}
