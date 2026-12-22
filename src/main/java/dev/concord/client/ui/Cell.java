package dev.concord.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * What a Table cell shows and does. Text by default; a stepper ("-  value  +": click either half,
 * shift for a big step), a dropdown ("value ▾": a Popup under the cell), a toggle (yes / no), a tick (a small box), a
 * link (text that does something), an expander (folds a Tree group), an item (icon and name; named: the icon as small as the text), bars (a signal-strength meter: so many of
 * n rising bars lit), rich (text with its own styling) or progress (a bar filled so far). Kinds can
 * differ row by row, so a table also works as a form.
 */
public interface Cell {
    int WHITE = 0xFFFFFFFF, LINK = 0xFFA0C8FF;

    enum Align { LEFT, CENTRE, RIGHT }

    void render(GuiGraphics g, UiContext ui, Rect r, Align align);

    /** Its text in full, for a tooltip when the cell is too narrow to show it (null: none). */
    default String full() {
        return null;
    }

    /** The width it needs to show in full (0: whatever its column gives it). */
    default int width(net.minecraft.client.gui.Font font) {
        return 0;
    }

    /** Whether clicking it does something (it's highlighted under the mouse). */
    default boolean interactive() {
        return false;
    }

    default void click(UiContext ui, Rect r, double mx, int button) {
    }

    /** One step of a stepper: dir is -1 or +1, big when shift is held. */
    interface Step {
        void step(int dir, boolean big);
    }

    static void draw(GuiGraphics g, UiContext ui, Rect r, Align align, String s, int colour) {
        var font = ui.font();
        int sw = Math.min(font.width(s), r.w() - 6);
        int x = switch (align) {
            case LEFT -> r.x() + 2;
            case CENTRE -> r.x() + (r.w() - sw) / 2;
            case RIGHT -> r.right() - 4 - sw;
        };
        ui.text(g, net.minecraft.network.chat.Component.literal(s), x, r.y() + (r.h() - 8) / 2, r.w() - 6, colour);
    }

    /** Signal-strength bars: the first lit of n rising bars in colour, the rest dark. */
    static Cell bars(int lit, int n, int colour) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                int w = n * 3 - 1, tall = Math.min(r.h() - 2, 2 * n);
                int x = switch (align) {
                    case LEFT -> r.x() + 2;
                    case CENTRE -> r.x() + (r.w() - w) / 2;
                    case RIGHT -> r.right() - 4 - w;
                };
                int base = r.y() + (r.h() + tall) / 2;
                for (int i = 0; i < n; i++) {
                    int h = Math.max(1, tall * (i + 1) / n);
                    g.fill(x + i * 3, base - h, x + i * 3 + 2, base, i < lit ? colour : 0xFF3A3A3A);
                }
            }

            public int width(net.minecraft.client.gui.Font font) {
                return n * 3 + 5;
            }
        };
    }

    static Cell text(String s, int colour) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                draw(g, ui, r, align, s, colour);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return s.isEmpty() ? 0 : font.width(s) + 6;
            }

            public String full() {
                return s;
            }
        };
    }

    static Cell link(String s, int colour, Runnable click) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                draw(g, ui, r, align, s, colour);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return font.width(s) + 6;
            }

            public String full() {
                return s;
            }

            public boolean interactive() {
                return true;
            }

            public void click(UiContext ui, Rect r, double mx, int button) {
                click.run();
            }
        };
    }

    /** "-" at the left edge, "+" at the right, the value centred between: columns of steppers line up. */
    static Cell stepper(String value, int colour, Step step) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                var font = ui.font();
                int ty = r.y() + (r.h() - 8) / 2;
                g.drawString(font, "-", r.x() + 3, ty, WHITE);
                g.drawString(font, "+", r.right() - 3 - font.width("+"), ty, WHITE);
                int inner = r.w() - 20;
                Page.text(g, font, value, r.x() + 10 + (inner - Math.min(font.width(value), inner)) / 2, ty, inner, colour);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return font.width(value) + 28;
            }

            public boolean interactive() {
                return true;
            }

            public void click(UiContext ui, Rect r, double mx, int button) {
                step.step(mx < r.x() + r.w() / 2.0 ? -1 : 1, Screen.hasShiftDown());
            }
        };
    }

    static Cell dropdown(String value, int colour, List<Component> options, int current, IntConsumer pick) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                draw(g, ui, r, align, value + " ▾", colour);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return font.width(value + " ▾") + 6;
            }

            public String full() {
                return value;
            }

            public boolean interactive() {
                return true;
            }

            public void click(UiContext ui, Rect r, double mx, int button) {
                ui.popup(new Popup(r.x(), r.bottom(), options, current, pick));
            }
        };
    }

    /** "▾ label" / "▸ label": click to fold or unfold key in folds. */
    static Cell expander(Folds folds, Object key, String label, int colour) {
        return link(folds.label(key, label), colour, () -> folds.toggle(key));
    }

    static Cell toggle(boolean on, Runnable flip) {
        return link(Component.translatable(on ? "concord.ui.yes" : "concord.ui.no").getString(), LINK, flip);
    }

    /** A small box, filled while it's ticked: for a list of what's allowed. */
    static Cell tick(boolean on, Runnable flip) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                int x = r.x() + 2, y = r.y() + (r.h() - 8) / 2;
                g.renderOutline(x, y, 8, 8, on ? WHITE : 0xFFA0A0A0);
                if (on) g.fill(x + 2, y + 2, x + 6, y + 6, 0xFFFFD27F);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return 12;
            }

            public boolean interactive() {
                return true;
            }

            public void click(UiContext ui, Rect r, double mx, int button) {
                flip.run();
            }
        };
    }

    /** Text with its own styling (a name partly in another font, say). Drawn whole: it isn't cut to fit. */
    static Cell rich(Component text, int colour) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                int sw = ui.font().width(text);
                int x = switch (align) {
                    case LEFT -> r.x() + 2;
                    case CENTRE -> r.x() + (r.w() - sw) / 2;
                    case RIGHT -> r.right() - 4 - sw;
                };
                g.drawString(ui.font(), text, x, r.y() + (r.h() - 8) / 2, colour);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return font.width(text) + 6;
            }
        };
    }

    /** Another cell with an item's small icon before it: a click anywhere is the other's. */
    static Cell before(net.minecraft.world.item.ItemStack icon, Cell cell) {
        return new Cell() {
            private Rect rest(Rect r) {
                return r.rightOf(Icon.room(icon), 0);
            }

            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                Icon.line(g, icon, r.x() + 2, r.y() + (r.h() - 8) / 2);
                cell.render(g, ui, rest(r), align);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return Icon.room(icon) + cell.width(font);
            }

            public String full() {
                return cell.full();
            }

            public boolean interactive() {
                return cell.interactive();
            }

            public void click(UiContext ui, Rect r, double mx, int button) {
                cell.click(ui, rest(r), mx, button);
            }
        };
    }

    /** An item's icon the height of the text, then its name (no icon, no gap), so far in: for a row of the ordinary height. */
    static Cell named(net.minecraft.world.item.ItemStack icon, Component name, int colour, int in) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                int x = r.x() + 2 + in, y = r.y() + (r.h() - 8) / 2;
                x += Icon.line(g, icon, x, y);
                ui.text(g, name, x, y, r.right() - 4 - x, colour);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return in + Icon.room(icon) + font.width(name) + 6;
            }
        };
    }

    /** A number and an item's icon after it, the height of the text ("3 ◉"). */
    static Cell after(String text, net.minecraft.world.item.ItemStack icon, int colour) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                int room = icon.isEmpty() ? 0 : Icon.SIZE + 2;
                draw(g, ui, new Rect(r.x(), r.y(), r.w() - room, r.h()), align, text, colour);
                int w = Math.min(ui.font().width(text), r.w() - room - 6), y = r.y() + (r.h() - 8) / 2;
                int x = switch (align) {
                    case LEFT -> r.x() + 2 + w;
                    case CENTRE -> r.x() + (r.w() - room + w) / 2;
                    case RIGHT -> r.right() - 4 - room;
                };
                Icon.draw(g, icon, x + 2, y - 1, Icon.SIZE);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return font.width(text) + 6 + (icon.isEmpty() ? 0 : Icon.SIZE + 2);
            }
        };
    }

    /** An item's icon (its count on it, if more than one) and a name beside it: the row wants to be 18 high. */
    static Cell item(net.minecraft.world.item.ItemStack stack, String name, int colour) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                int y = r.y() + (r.h() - 16) / 2;
                g.renderItem(stack, r.x() + 2, y);
                g.renderItemDecorations(ui.font(), stack, r.x() + 2, y);
                Page.text(g, ui.font(), name, r.x() + 22, r.y() + (r.h() - 8) / 2, r.w() - 26, colour);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return font.width(name) + 28;
            }

            public String full() {
                return name;
            }
        };
    }

    /** A bar across the cell, filled as far as fraction (0..1). */
    static Cell progress(double fraction, int colour) {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                int x = r.x() + 2, w = Math.max(0, r.w() - 8), y = r.y() + (r.h() - 5) / 2;
                g.fill(x, y, x + w, y + 5, 0xFF303030);
                g.fill(x, y, x + (int) Math.round(w * Math.max(0, Math.min(1, fraction))), y + 5, colour);
            }
        };
    }
}
