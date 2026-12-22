package dev.concord.client.admin;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.BlockView;
import dev.concord.network.AdminSnapshotPayload.DayView;
import dev.concord.network.AdminSnapshotPayload.TimetableView;
import dev.concord.network.AdminSnapshotPayload.TimetablesView;
import dev.concord.network.TimetableActionPayload;
import dev.concord.sim.Timetables;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.Util;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/**
 * The colony's timetables: a list on the left (the standard week, "Everyone", first, then the jobs somebody has, a dot by those with hours
 * of their own: these can be changed and reset, not renamed or deleted; then the chief's own), the selected
 * one on the right as its seven days, a 24-hour strip each (hours outside a block's window dimmed,
 * now marked by a red dot on today's). Clicking a day picks it: its blocks are under the week as a
 * form table: kind (a dropdown), start and end (steppers), remove, and "Copy to" puts the day on
 * others. New and Rename take a name in place of the title; Delete needs a second click within 4 s.
 */
public final class TimetablesPage implements Page {
    private static final int LIST_W = 120, BLOCK_ROW = 14, STRIP_H = 10, BLOCKS_W = 186;
    /** The week: a row a day, the day's name left of its strip; the picked day's heading and blocks under it. */
    private static final int DAY_ROW = 14, DAY_LABEL = 26, WEEK_TOP = 18, DAY_HEAD = WEEK_TOP + Timetables.DAYS * DAY_ROW + 10,
            BLOCKS_TOP = DAY_HEAD + 14;
    /** List | editor: drag to resize. */
    private final dev.concord.client.ui.Split split = new dev.concord.client.ui.Split("admin:timetables", dev.concord.client.ui.Split.Keep.LEFT, LIST_W, 60, 200, 14);
    private static final long CONFIRM_MS = 4000;
    private static final Map<String, Integer> COLOURS = colours();

    private static Map<String, Integer> colours() {
        Map<String, Integer> out = new java.util.HashMap<>(Map.of(Timetables.JOB, 0xFF7E9CC0, Timetables.MEAL, 0xFFE0A040));
        for (dev.concord.sim.Professions.Profession p : dev.concord.sim.Professions.ALL) out.put(p.block(), p.colour());
        return Map.copyOf(out);
    }

    private final Supplier<AdminSnapshotPayload> data;
    /** The selected timetable's name; "" is the standard day. */
    private String selected;
    /** The day of the week being edited. */
    private int day;
    /** Where "Copy to" is drawn, or null. */
    private Rect copyLink;
    /** "new", "rename" or null. */
    private String naming;
    private String draft = "";
    private long deleteArmed;
    /** Select this once the server has it (after New or Rename). */
    private String pending;
    /** The selected timetable's blocks, by index: colour, kind, start, end, remove. */
    private final Table<Integer> blocks = new Table<Integer>(i -> i).form().rowHeight(BLOCK_ROW)
            .column(Table.Column.<Integer>cells(Component.empty(), 8, i -> swatch(block(i))))
            .column(Table.Column.<Integer>cells(Component.empty(), 62, this::kindCell)
                    .tip(i -> isMeal(i) ? null : windowTip(view(), block(i))))
            .column(Table.Column.<Integer>cells(Component.empty(), 50, i -> hourCell(i, "start")).centre())
            .column(Table.Column.<Integer>cells(Component.empty(), 50, i -> hourCell(i, "end")).centre())
            .column(Table.Column.<Integer>cells(Component.empty(), 16, i -> isMeal(i) ? Cell.text("", 0)
                    : Cell.link("×", RED, () -> send(selected, "remove", i, ""))).centre());

    public TimetablesPage(Supplier<AdminSnapshotPayload> data) {
        this.data = data;
        List<TimetableView> list = view().list();
        selected = list.isEmpty() ? "" : list.get(0).name();
        day = view().today();
    }

    private TimetablesView view() {
        return data.get().timetables();
    }

    private TimetableView current() {
        TimetablesView v = view();
        return java.util.stream.Stream.concat(v.standards().stream(), v.list().stream()).filter(t -> t.name().equals(selected)).findFirst().orElse(null);
    }

    /** The standard week or a job's: put back as it was, never renamed or deleted. */
    private boolean fixed() {
        return selected.isEmpty() || Timetables.Week.job(selected) != null;
    }

    /** What a timetable's called: "Everyone" for the standard week, the profession for a job's. */
    static Component name(String timetable) {
        if (timetable.isEmpty()) return Component.translatable("concord.screen.timetables.standard");
        var job = Timetables.Week.job(timetable);
        return job == null ? Component.literal(timetable) : Component.translatable("concord.profession." + job.id());
    }

    /** A line of the list: a timetable, or with none a heading. */
    private record Entry(TimetableView of, Component label, int in) {
    }

    private List<Entry> entries() {
        TimetablesView v = view();
        List<Entry> out = new ArrayList<>();
        out.add(new Entry(v.standard(), name(""), 0));
        if (!v.jobs().isEmpty()) out.add(new Entry(null, Component.translatable("concord.screen.timetables.jobs"), 0));
        for (TimetableView t : v.jobs()) out.add(new Entry(t, name(t.name()), 6));
        if (!v.list().isEmpty()) out.add(new Entry(null, Component.translatable("concord.screen.timetables.yours"), 0));
        for (TimetableView t : v.list()) out.add(new Entry(t, name(t.name()), 6));
        return out;
    }

    /** The picked day of the selected timetable. */
    private DayView dayView() {
        TimetableView t = current();
        return t == null ? DayView.EMPTY : t.day(day);
    }

    private boolean armed() {
        return deleteArmed > 0 && Util.getMillis() - deleteArmed < CONFIRM_MS;
    }

    private void send(String timetable, String action, int index, String value) {
        PacketDistributor.sendToServer(new TimetableActionPayload(timetable, action, day, index, value, new UUID(0, 0)));
    }

    private boolean nameOk(String name) {
        String n = name.strip();
        return !n.isEmpty() && view().list().stream().noneMatch(t -> t.name().equals(n));
    }

    @Override
    public String widgetKey() {
        StringBuilder b = new StringBuilder(selected).append('|').append(naming).append('|').append(armed()).append('|').append(day).append('|');
        for (Entry e : entries()) if (e.of() != null) b.append(e.of().name()).append(e.of().own()).append(',');
        DayView t = dayView();
        for (BlockView bl : t.blocks()) b.append(bl.kind()).append(';');
        b.append("meal").append(t.meal());
        return b.toString();
    }

    private Rect editor(Rect a) {
        return split.right(a);
    }

    private int listW(Rect a) {
        return split.left(a).w();
    }

    @Override
    public void init(UiContext ui, Rect a) {
        int listBottom = a.y() + entries().size() * ROW;
        ui.add(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.timetables.new"), b -> {
            naming = "new";
            draft = "";
            ui.rebuild();
        }).bounds(a.x(), listBottom + 4, 60, 16).build());

        Rect e = editor(a);
        if (naming != null) {
            EditBox box = ui.add(new EditBox(ui.font(), e.x(), e.y() - 4, e.w() - 104, 16, Component.translatable("concord.screen.timetables.name")));
            box.setMaxLength(dev.concord.settlement.Timetabling.NAME_MAX);
            box.setValue(draft);
            box.setResponder(s -> draft = s);
            box.setFocused(true);
            ui.add(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.timetables.save"), b -> {
                if (!nameOk(draft)) return;
                String n = draft.strip();
                if (naming.equals("new")) send("", "new", 0, n);
                else send(selected, "rename", 0, n);
                pending = n;
                naming = null;
                ui.rebuild();
            }).bounds(e.right() - 100, e.y() - 4, 48, 16).build());
            ui.add(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.timetables.cancel"), b -> {
                naming = null;
                ui.rebuild();
            }).bounds(e.right() - 48, e.y() - 4, 48, 16).build());
        }

        TimetableView t = current();
        if (t == null) return;
        int y = e.y() + BLOCKS_TOP + (dayView().blocks().size() + 1) * BLOCK_ROW;
        ui.add(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.timetables.add_block"), b -> send(selected, "add_block", 0, ""))
                .bounds(e.x(), y + 2, 60, 16).build());

        int by = a.bottom() - 20;
        if (fixed()) {
            // The standard week and the jobs' can't be renamed or deleted, only put back as they were.
            if (!selected.isEmpty() && !t.own()) return;
            ui.add(dev.concord.client.ui.FlatButton.of(Component.translatable(armed() ? "concord.screen.timetables.sure" : "concord.screen.timetables.reset"), b -> {
                if (armed()) {
                    send(selected, "reset", 0, "");
                    deleteArmed = 0;
                } else {
                    deleteArmed = Util.getMillis();
                }
                ui.rebuild();
            }).bounds(e.x(), by, 70, 20).build());
            return;
        }
        ui.add(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.timetables.rename"), b -> {
            naming = "rename";
            draft = selected;
            ui.rebuild();
        }).bounds(e.x(), by, 70, 20).build());
        ui.add(dev.concord.client.ui.FlatButton.of(Component.translatable(armed() ? "concord.screen.timetables.sure" : "concord.screen.timetables.delete"), b -> {
            if (armed()) {
                send(selected, "delete", 0, "");
                deleteArmed = 0;
            } else {
                deleteArmed = Util.getMillis();
            }
            ui.rebuild();
        }).bounds(e.x() + 74, by, 70, 20).build());
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        TimetablesView v = view();
        if (pending != null && v.list().stream().anyMatch(t -> t.name().equals(pending))) {
            selected = pending;
            pending = null;
            ui.rebuild();
        }
        if (current() == null) {
            selected = v.list().isEmpty() ? "" : v.list().get(0).name();
            ui.rebuild();
        }
        if (deleteArmed > 0 && !armed()) {
            deleteArmed = 0;
            ui.rebuild();
        }

        // The list, and a ruler between it and the editor.
        split.render(g, new Rect(a.x(), a.y() - 2, a.w(), a.h() + 2), ui.mouseX(), ui.mouseY());
        int y = a.y();
        int lw = listW(a);
        for (Entry en : entries()) {
            boolean on = en.of() != null && en.of().name().equals(selected);
            row(g, ui, a, lw, y, en.label().getString(), en.in(), on, en.of() == null ? GREY : WHITE);
            if (en.of() != null && en.of().own()) g.drawString(ui.font(), "•", a.x() + lw - 8, y, GOLD);
            y += ROW;
        }

        // The selected timetable.
        Rect e = editor(a);
        TimetableView t = current();
        if (t == null) return;
        var font = ui.font();
        if (naming == null) {
            g.drawString(font, name(selected), e.x(), e.y(), GOLD);
        }
        // The week: a strip a day, the picked one lit.
        copyLink = null;
        int sx = e.x() + DAY_LABEL, cw = Math.max(1, (e.w() - DAY_LABEL) / 24);
        for (int d = 0; d < Timetables.DAYS; d++) {
            int sy = e.y() + WEEK_TOP + d * DAY_ROW;
            if (d == day) g.fill(e.x() - 2, sy - 4, sx + 24 * cw + 1, sy + STRIP_H, 0x30FFFFFF);
            g.drawString(font, Component.translatable("concord.day.short." + d), e.x(), sy + 1, d == day ? GOLD : d == v.today() ? WHITE : GREY);
            strip(g, ui, v, t.day(d), sx, sy, cw, true, d == v.today(), d == Timetables.DAYS - 1);
        }

        // The picked day: its name, "Copy to", its hours, then its blocks.
        DayView dv = dayView();
        int hy = e.y() + DAY_HEAD;
        String dayName = Component.translatable("concord.day." + day).getString();
        g.drawString(font, dayName, e.x(), hy, WHITE);
        {
            String copy = Component.translatable("concord.screen.timetables.copy").getString() + " ▾";
            int cx = e.x() + font.width(dayName) + 10;
            g.drawString(font, copy, cx, hy, LINK);
            copyLink = new Rect(cx, hy - 1, font.width(copy), 10);
        }
        int hours = v.hours(dv);
        double over = hours - v.dayHours();
        Component total = over > 0
                ? Component.translatable("concord.screen.timetables.over", hours, fmt(over))
                : Component.translatable("concord.screen.timetables.hours", hours);
        int tx = Math.min(e.right(), e.x() + Math.max(BLOCKS_W, DAY_LABEL + 24 * cw)) - font.width(total);
        g.drawString(font, total, tx, hy, over > 0 ? AMBER : GREY);

        blocks.setRows(java.util.stream.IntStream.range(0, dv.blocks().size() + 1).boxed().toList());
        blocks.render(g, ui, blocksRect(e));
        int by = e.y() + BLOCKS_TOP + (dv.blocks().size() + 1) * BLOCK_ROW;
        if (selected.isEmpty()) return;

        by += 24;
        Map<UUID, String> names = names();
        List<String> on = new ArrayList<>();
        for (UUID id : t.members()) on.add(names.getOrDefault(id, "?"));
        Page.wrapped(g, font, on.isEmpty() ? Component.translatable("concord.screen.timetables.nobody")
                : Component.translatable("concord.screen.timetables.members", String.join(", ", on)), e.x(), by, e.w(), GREY);
    }

    /**
     * A day as a strip of 24 hours, cw wide each, from y: blocks in their kinds' colours (dimmed
     * outside their windows), meal marks above, and if asked now under it and hour labels below.
     * With tips, hovering an hour names its block and span. Returns the y under it.
     */
    static int strip(GuiGraphics g, UiContext ui, TimetablesView v, DayView t, int x, int y, int cw, boolean tips, boolean now, boolean labels) {
        for (int h = 0; h < 24; h++) {
            int colour = 0xFF303030;
            BlockView at = null;
            for (BlockView bl : t.blocks()) {
                if (!Timetables.covers(bl.block().mask(), h)) continue;
                at = bl;
                colour = COLOURS.getOrDefault(bl.kind(), GREY);
                if (!Timetables.covers(v.effective(bl), h)) colour = dim(colour); // outside its window: doesn't count
            }
            if (h == Math.floorMod(t.meal(), 24)) {
                at = t.mealBlock();
                colour = COLOURS.get(Timetables.MEAL);
            }
            g.fill(x + h * cw, y, x + (h + 1) * cw - 1, y + STRIP_H, colour);
            if (tips && at != null) {
                ui.tooltipIf(new Rect(x + h * cw, y, cw, STRIP_H), List.of(Component.translatable("concord.screen.timetables.tip.block",
                        Component.translatable("concord.timetable.kind." + at.kind()), String.format("%02d:00", at.start()),
                        String.format("%02d:00", at.end() % 24))));
            }
        }
        for (AdminSnapshotPayload.MealView m : t.meals()) {
            int mx = x + m.hour() * cw;
            g.fill(mx - 1, y - 4, mx + 2, y - 1, GREEN);
            ui.tooltipIf(new Rect(mx - 2, y - 5, 5, 5), List.of(Component.translatable("concord.screen.timetables.meal",
                    String.format("%02d:00", m.hour()), Component.translatable("concord.screen.timetables.meal." + m.kind()))));
        }
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (now && level != null) {
            int nx = x + (int) Math.round(Timetables.hours(level.getDayTime()) * cw);
            g.fill(nx - 1, y + STRIP_H + 1, nx + 2, y + STRIP_H + 4, RED);
        }
        if (!labels) return y + STRIP_H;
        for (int h = 0; h < 24; h += 6) g.drawString(ui.font(), String.format("%02d", h), x + h * cw, y + STRIP_H + 5, DIM);
        return y + STRIP_H + 14;
    }

    /** A colour at a third of its brightness. */
    private static int dim(int c) {
        return 0xFF000000 | ((c >> 16 & 0xFF) / 3) << 16 | ((c >> 8 & 0xFF) / 3) << 8 | (c & 0xFF) / 3;
    }

    private Rect blocksRect(Rect e) {
        return new Rect(e.x(), e.y() + BLOCKS_TOP, Math.min(e.w(), BLOCKS_W), blocks.height());
    }

    private BlockView block(int i) {
        DayView t = dayView();
        return i >= t.blocks().size() ? t.mealBlock() : t.blocks().get(i);
    }

    /** The last row is the meal hour: it can be moved, not removed or resized. */
    private boolean isMeal(int i) {
        return i >= dayView().blocks().size();
    }

    private static Cell swatch(BlockView b) {
        int colour = COLOURS.getOrDefault(b.kind(), GREY);
        return (g, ui, r, align) -> g.fill(r.x(), r.y() + 1, r.x() + 3, r.bottom() - 2, colour);
    }

    /** The kind: a menu (plain for the meal). */
    private Cell kindCell(int i) {
        BlockView b = block(i);
        String kind = Component.translatable("concord.timetable.kind." + b.kind()).getString();
        if (isMeal(i)) return Cell.text(kind, AMBER);
        List<Component> opts = Timetables.KINDS.stream().map(k -> (Component) Component.translatable("concord.timetable.kind." + k)).toList();
        return Cell.dropdown(kind, WHITE, opts, Timetables.KINDS.indexOf(b.kind()), k -> send(selected, "kind:" + Timetables.KINDS.get(k), i, ""));
    }

    /** A block's start or end hour: a stepper (the meal's end is plain). */
    private Cell hourCell(int i, String which) {
        BlockView b = block(i);
        String value = String.format("%02d", which.equals("start") ? b.start() : b.end());
        if (isMeal(i)) {
            if (which.equals("end")) return Cell.text(value, GREY);
            return Cell.stepper(value, WHITE, (dir, big) -> send(selected, dir < 0 ? "meal-" : "meal+", i, ""));
        }
        return Cell.stepper(value, WHITE, (dir, big) -> send(selected, which + (dir < 0 ? "-" : "+"), i, ""));
    }

    /** When a block's work can happen, and how much of it counts. */
    private static List<Component> windowTip(TimetablesView v, BlockView b) {
        List<Component> out = new ArrayList<>();
        int all = Timetables.hours(b.block().mask()), counted = Timetables.hours(v.effective(b));
        if (b.kind().equals(Timetables.JOB)) {
            out.add(Component.translatable("concord.screen.timetables.tip.job"));
        } else {
            out.add(Component.translatable("concord.screen.timetables.tip.window." + b.kind(), span(v.window(b.kind()))));
        }
        if (counted < all) out.add(Component.translatable("concord.screen.timetables.tip.counted", counted, all).withColor(AMBER));
        return out;
    }

    /** A window mask as "06–18" (the first run of hours). */
    private static String span(int mask) {
        int start = -1;
        for (int h = 0; h < 24; h++) if (Timetables.covers(mask, h) && !Timetables.covers(mask, h + 23)) start = h;
        if (start < 0) return mask == 0 ? "–" : Component.translatable("concord.screen.timetables.any_hour").getString();
        int end = start;
        while (Timetables.covers(mask, end)) end = (end + 1) % 24;
        return String.format("%02d–%02d", start, end == 0 ? 24 : end);
    }

    private void row(GuiGraphics g, UiContext ui, Rect a, int lw, int y, String name, int in, boolean selected, int colour) {
        if (selected) g.fill(a.x() - 2, y - 2, a.x() + lw, y + ROW - 2, 0x40FFFFFF);
        Page.text(g, ui.font(), name, a.x() + in, y, lw - 12 - in, selected ? GOLD : colour);
    }

    /** "Copy to": every day, or one of the others. */
    private void copyTo(UiContext ui) {
        List<Integer> days = new ArrayList<>();
        List<Component> labels = new ArrayList<>();
        labels.add(Component.translatable("concord.screen.timetables.copy.all"));
        for (int d = 0; d < Timetables.DAYS; d++) {
            if (d == day) continue;
            days.add(d);
            labels.add(Component.translatable("concord.day." + d));
        }
        String all = "0123456";
        ui.popup(new dev.concord.client.ui.Popup(copyLink.x(), copyLink.bottom() + 2, labels, -1,
                i -> send(selected, "copy", 0, i == 0 ? all : String.valueOf(days.get(i - 1)))));
    }

    private Map<UUID, String> names() {
        Map<UUID, String> out = new HashMap<>();
        for (var s : data.get().settlements()) for (var v : s.villagers()) out.put(v.id(), v.name());
        return out;
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        if (button == 0 && split.press(new Rect(a.x(), a.y() - 2, a.w(), a.h() + 2), x, y)) {
            if (!split.dragging()) ui.rebuild();
            return true;
        }
        TimetableView t = current();
        if (t != null && copyLink != null && copyLink.contains(x, y)) {
            copyTo(ui);
            return true;
        }
        Rect e = editor(a);
        int d = (int) Math.floor((y - (e.y() + WEEK_TOP - 4)) / DAY_ROW);
        if (t != null && x >= e.x() - 2 && x < e.right() && d >= 0 && d < Timetables.DAYS) {
            if (d != day) {
                day = d;
                ui.rebuild();
            }
            return true;
        }
        if (t != null && blocks.click(ui, blocksRect(e), x, y, button)) return true;
        if (x < a.x() - 2 || x >= a.x() + listW(a)) return false;
        int i = (int) Math.floor((y - a.y() + 2) / ROW);
        List<Entry> list = entries();
        if (i < 0 || i >= list.size() || list.get(i).of() == null) return false;
        String pick = list.get(i).of().name();
        if (!pick.equals(selected)) {
            selected = pick;
            naming = null;
            deleteArmed = 0;
            ui.rebuild();
        }
        return true;
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        return current() != null && blocks.scroll(blocksRect(editor(a)), x, y, amount);
    }

    @Override
    public void focus(String focus) {
        if (focus != null) Optional.of(focus).filter(f -> entries().stream().anyMatch(e -> e.of() != null && e.of().name().equals(f)))
                .ifPresent(f -> selected = f);
    }

    @Override
    public boolean drag(UiContext ui, Rect a, double x, double y) {
        return split.drag(new Rect(a.x(), a.y() - 2, a.w(), a.h() + 2), x);
    }

    @Override
    public boolean release(UiContext ui, Rect a) {
        if (!split.release()) return false;
        ui.rebuild();
        return true;
    }
}
