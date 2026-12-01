package dev.concord.client.ui;

import net.minecraft.client.gui.Font;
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
 * Columns hold text or Cells (steppers, dropdowns, toggles, links), and form() drops the header
 * and selection, so a table also lays out a list of labelled controls. Columns size to their
 * content; interactive columns, and everything left of the first, are always shown in full.
 * Text cut short with an ellipsis shows in full in the cell's tooltip. If the columns still
 * don't fit, the table scrolls sideways (shift + wheel), with a bar along its bottom.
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
        List<Component> headerTip;
        Click<T> click;
        Function<T, Cell> cell;
        boolean right, centre, fit;

        public Column(Component header, int width, Function<T, String> text) {
            this.header = header;
            this.width = width;
            this.text = text;
        }

        /** A column of Cells (which may differ row by row). */
        public static <T> Column<T> cells(Component header, int width, Function<T, Cell> cell) {
            Column<T> c = new Column<>(header, width, t -> "");
            c.cell = cell;
            return c;
        }

        Cell.Align align() {
            return right ? Cell.Align.RIGHT : centre ? Cell.Align.CENTRE : Cell.Align.LEFT;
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

        /** A tooltip on the header: what the column means. */
        public Column<T> headerTip(List<Component> lines) {
            this.headerTip = lines;
            return this;
        }

        /** Always shown in full: other columns give way first. */
        public Column<T> fit() {
            this.fit = true;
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
    /** Sideways scroll, and whether the columns were wider than the table when last drawn. */
    private int hscroll;
    private boolean wide;
    private static final int HBAR = 4;
    private Component empty = Component.empty();
    private boolean headed = true, selectable = true;
    private int row = ROW;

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

    /** No header row (and so no sorting). */
    public Table<T> headerless() {
        headed = false;
        return this;
    }

    /** Rows can't be selected; only interactive cells react. */
    public Table<T> unselectable() {
        selectable = false;
        return this;
    }

    /** A list of labelled controls: no header, no selection. */
    public Table<T> form() {
        return headerless().unselectable();
    }

    public Table<T> rowHeight(int height) {
        row = height;
        return this;
    }

    private int header() {
        return headed ? HEADER : 0;
    }

    /** Height of the header and every row (for sizing a form), and the sideways bar if it's showing. */
    public int height() {
        return header() + rows.size() * row + (wide ? HBAR : 0);
    }

    private static int sum(int[] w) {
        int s = 0;
        for (int v : w) s += v;
        return s;
    }

    /** Where column 0 starts, after sideways scroll. */
    private int startX(Rect r, int[] w) {
        int content = sum(w);
        wide = content > r.w();
        hscroll = wide ? Math.max(0, Math.min(hscroll, content - r.w())) : 0;
        return r.x() - hscroll;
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
                scroll = Math.max(0, i - 2) * row;
                return;
            }
        }
    }

    /** Narrowest a flex column of text is squeezed to (with an ellipsis). */
    private static final int MIN_FLEX = 20;

    /** What a column needs to show its header and every cell in full. */
    private int natural(Column<T> c, Font font) {
        int n = headed ? font.width(c.header.getString()) + 14 : 0; // room for a sort arrow
        for (T t : rows) {
            n = Math.max(n, c.cell != null ? c.cell.apply(t).width(font) : font.width(c.text.apply(t)) + 6);
        }
        return n;
    }

    /** Whether any row has a clickable cell in this column. */
    private boolean interactive(Column<T> c) {
        if (c.cell == null) return false;
        for (T t : rows) if (c.cell.apply(t).interactive()) return true;
        return false;
    }

    /** Columns that must show in full: fit() ones, interactive ones, and every one left of the first interactive one. */
    private boolean[] fixedFit() {
        int count = columns.size(), first = count;
        boolean[] out = new boolean[count];
        for (int i = 0; i < count; i++) {
            if (interactive(columns.get(i))) {
                out[i] = true;
                first = Math.min(first, i);
            }
            if (columns.get(i).fit) out[i] = true;
        }
        for (int i = 0; i < first && first < count; i++) out[i] = true;
        return out;
    }

    /**
     * Column widths for this total: each column wants its set width (at least what it needs),
     * flex columns what they need, and flex columns share what's left. Short of room, columns
     * give up width they don't need first, then columns that needn't show in full shrink (flex
     * ones before fixed; their text gets an ellipsis).
     */
    private int[] widths(int total, Font font) {
        int count = columns.size();
        boolean[] keep = fixedFit();
        int[] need = new int[count], out = new int[count];
        int sum = 0, flex = 0;
        for (int i = 0; i < count; i++) {
            Column<T> c = columns.get(i);
            need[i] = natural(c, font);
            out[i] = c.width > 0 ? Math.max(c.width, need[i]) : need[i];
            if (c.width <= 0) flex++;
            sum += out[i];
        }
        if (sum <= total) {
            int left = total - sum;
            for (int i = 0; i < count && flex > 0; i++) {
                if (columns.get(i).width > 0) continue;
                int add = left / flex--;
                out[i] += add;
                left -= add;
            }
            return out;
        }
        int over = sum - total;
        // Give back width beyond need, widest slack first.
        int slack = 0;
        for (int i = 0; i < count; i++) slack += out[i] - need[i];
        if (slack > 0) {
            int take = Math.min(over, slack), taken = 0;
            for (int i = 0; i < count; i++) {
                int s = out[i] - need[i];
                int t = i == count - 1 ? Math.min(s, take - taken) : (int) Math.round((double) take * s / slack);
                t = Math.min(t, Math.min(s, take - taken));
                out[i] -= t;
                taken += t;
            }
            over -= taken;
        }
        // Then squeeze the columns that needn't show in full, evenly, down to their minimum: flex ones, then fixed.
        for (int pass = 0; pass < 2 && over > 0; pass++) {
            while (over > 0) {
                boolean moved = false;
                for (int i = 0; i < count && over > 0; i++) {
                    if (keep[i] || (pass == 0) != (columns.get(i).width <= 0) || out[i] <= MIN_FLEX) continue;
                    out[i]--;
                    over--;
                    moved = true;
                }
                if (!moved) break;
            }
        }
        return out;
    }

    public void render(GuiGraphics g, UiContext ui, Rect r) {
        var font = ui.font();
        int[] w = widths(r.w(), font);
        int x0 = startX(r, w);
        int x = x0;
        if (headed) {
            g.enableScissor(r.x(), r.y(), r.right(), r.y() + HEADER);
            for (int i = 0; i < columns.size(); i++) {
                Column<T> c = columns.get(i);
                String h = c.header.getString() + (i == sortColumn ? (descending ? " ▾" : " ▴") : "");
                boolean over = new Rect(x, r.y(), w[i], HEADER).contains(ui.mouseX(), ui.mouseY());
                Cell.draw(g, ui, new Rect(x, r.y(), w[i], ROW), c.align(), h, c.sort != null && over ? WHITE : GREY);
                if (over && ui.mouseX() >= r.x() && ui.mouseX() < r.right()) {
                    tip(ui, c.headerTip, font.width(h) > w[i] - 6 ? c.header.getString() : null);
                }
                x += w[i];
            }
            g.disableScissor();
            g.fill(r.x(), r.y() + HEADER - 2, r.right(), r.y() + HEADER - 1, 0xFF3A3A3A);
        }
        Rect body = r.below(header(), 0);
        if (wide) body = new Rect(body.x(), body.y(), body.w(), Math.max(0, body.h() - HBAR));
        if (rows.isEmpty()) {
            g.drawString(font, empty, body.x() + 2, body.y() + 3, GREY);
            return;
        }
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() * row - body.h())));
        g.enableScissor(body.x(), body.y(), body.right(), body.bottom());
        for (int n = 0; n < rows.size(); n++) {
            int y = body.y() + n * this.row - scroll;
            if (y + this.row < body.y() || y > body.bottom()) continue;
            T row = rows.get(n);
            boolean sel = selectable && Objects.equals(key.apply(row), selected);
            boolean hover = selectable && body.contains(ui.mouseX(), ui.mouseY()) && ui.mouseY() >= y && ui.mouseY() < y + this.row;
            if (sel || hover) g.fill(body.x(), y, body.right(), y + this.row, sel ? 0x50FFFFFF : 0x28FFFFFF);
            x = x0;
            for (int i = 0; i < columns.size(); i++) {
                Column<T> c = columns.get(i);
                Rect cell = new Rect(x, y, w[i], this.row);
                if (c.cell != null) {
                    Cell cl = c.cell.apply(row);
                    if (cl.interactive() && body.contains(ui.mouseX(), ui.mouseY()) && cell.contains(ui.mouseX(), ui.mouseY())) {
                        g.fill(cell.x(), cell.y(), cell.right(), cell.bottom(), 0x30FFFFFF);
                    }
                    cl.render(g, ui, cell, c.align());
                    if (body.contains(ui.mouseX(), ui.mouseY()) && cell.contains(ui.mouseX(), ui.mouseY())) {
                        boolean cut = cl.full() != null && cl.width(font) > w[i];
                        tip(ui, c.tip == null ? null : c.tip.apply(row), cut ? cl.full() : null);
                    }
                    x += w[i];
                    continue;
                }
                String s = c.text.apply(row);
                int colour = c.colour.applyAsInt(row);
                Cell.draw(g, ui, cell, c.align(), s, colour);
                if (body.contains(ui.mouseX(), ui.mouseY()) && cell.contains(ui.mouseX(), ui.mouseY())) {
                    tip(ui, c.tip == null ? null : c.tip.apply(row), font.width(s) > w[i] - 6 ? s : null);
                }
                x += w[i];
            }
        }
        g.disableScissor();
        if (wide) { // sideways scroll bar
            int content = sum(w);
            int bar = Math.max(10, r.w() * r.w() / content);
            int bx = r.x() + (r.w() - bar) * hscroll / Math.max(1, content - r.w());
            g.fill(r.x(), body.bottom() + 1, r.right(), body.bottom() + 2, 0xFF303030);
            g.fill(bx, body.bottom() + 1, bx + bar, body.bottom() + 3, 0x80FFFFFF);
        }
        if (rows.size() * row > body.h()) { // scroll bar
            int bar = Math.max(10, body.h() * body.h() / (rows.size() * row));
            int by = body.y() + (body.h() - bar) * scroll / Math.max(1, rows.size() * row - body.h());
            g.fill(r.right() - 2, by, r.right(), by + bar, 0x80FFFFFF);
        }
    }

    /** A cell's tooltip, with its text in full added at the end if the cell cut it short. */
    private static void tip(UiContext ui, List<Component> lines, String cut) {
        if (cut == null) {
            if (lines != null && !lines.isEmpty()) ui.tooltip(lines);
            return;
        }
        List<Component> out = new ArrayList<>();
        if (lines != null) out.addAll(lines);
        out.add(Component.literal(cut.strip()));
        ui.tooltip(out);
    }

    public boolean click(UiContext ui, Rect r, double mx, double my, int button) {
        if (!r.contains(mx, my)) return false;
        int[] w = widths(r.w(), ui.font());
        int x = startX(r, w), col = -1;
        for (int i = 0; i < w.length; i++) {
            if (mx >= x && mx < x + w[i]) {
                col = i;
                break; // x stays at this column's left edge
            }
            x += w[i];
        }
        if (headed && my < r.y() + HEADER) {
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
        int n = (int) Math.floor((my - r.y() - header() + scroll) / this.row);
        if (n < 0 || n >= rows.size()) return selectable;
        T row = rows.get(n);
        int y = r.y() + header() + n * this.row - scroll;
        if (col >= 0 && columns.get(col).cell != null) {
            Cell cl = columns.get(col).cell.apply(row);
            if (cl.interactive()) {
                cl.click(ui, new Rect(x, y, w[col], this.row), mx, button);
                return true;
            }
        }
        if (col >= 0 && columns.get(col).click != null) {
            columns.get(col).click.click(row, new Rect(x, y, w[col], this.row), mx, button);
            return true;
        }
        if (!selectable) return false;
        Object k = key.apply(row);
        selected = Objects.equals(selected, k) ? null : k;
        onSelect.accept(selected == null ? null : row);
        return true;
    }

    /** The row under the mouse, or null (the header, below the last row, outside). */
    public T rowAt(Rect r, double mx, double my) {
        if (!r.contains(mx, my) || my < r.y() + header()) return null;
        int n = (int) Math.floor((my - r.y() - header() + scroll) / this.row);
        return n < 0 || n >= rows.size() ? null : rows.get(n);
    }

    /** The wheel: up and down, or sideways with shift when the columns don't fit. False if there's nothing to scroll. */
    public boolean scroll(Rect r, double mx, double my, double amount) {
        if (!r.contains(mx, my)) return false;
        if (net.minecraft.client.gui.screens.Screen.hasShiftDown()) {
            if (!wide) return false;
            hscroll = Math.max(0, hscroll - (int) Math.round(amount * 24));
            return true;
        }
        if (rows.size() * row <= r.h() - header()) return false;
        scroll = Math.max(0, scroll - (int) Math.round(amount * row * 2));
        return true;
    }
}
