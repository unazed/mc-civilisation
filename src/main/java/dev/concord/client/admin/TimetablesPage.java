package dev.concord.client.admin;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.BlockView;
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
 * The colony's timetables: a list on the left (the standard day first, read-only), the selected
 * one on the right as a 24-hour strip (hours outside a block's window dimmed, now marked by a red
 * dot) and its blocks as a form table: kind (a dropdown), start and end (steppers), remove. New and Rename take a name in place of the title; Delete
 * needs a second click within 4 s.
 */
public final class TimetablesPage implements Page {
    private static final int LIST_W = 120, BLOCK_ROW = 14, STRIP_H = 10, BLOCKS_W = 186;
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
            .column(Table.Column.<Integer>cells(Component.empty(), 16, i -> selected.isEmpty() || isMeal(i) ? Cell.text("", 0)
                    : Cell.link("×", RED, () -> send(selected, "remove", i, ""))).centre());

    public TimetablesPage(Supplier<AdminSnapshotPayload> data) {
        this.data = data;
        List<TimetableView> list = view().list();
        selected = list.isEmpty() ? "" : list.get(0).name();
    }

    private TimetablesView view() {
        return data.get().timetables();
    }

    private TimetableView current() {
        TimetablesView v = view();
        if (selected.isEmpty()) return v.standard();
        return v.list().stream().filter(t -> t.name().equals(selected)).findFirst().orElse(null);
    }

    private boolean armed() {
        return deleteArmed > 0 && Util.getMillis() - deleteArmed < CONFIRM_MS;
    }

    private void send(String timetable, String action, int index, String value) {
        PacketDistributor.sendToServer(new TimetableActionPayload(timetable, action, index, value, new UUID(0, 0)));
    }

    private boolean nameOk(String name) {
        String n = name.strip();
        return !n.isEmpty() && view().list().stream().noneMatch(t -> t.name().equals(n));
    }

    @Override
    public String widgetKey() {
        StringBuilder b = new StringBuilder(selected).append('|').append(naming).append('|').append(armed()).append('|');
        for (TimetableView t : view().list()) b.append(t.name()).append(',');
        TimetableView t = current();
        if (t != null) for (BlockView bl : t.blocks()) b.append(bl.kind()).append(';');
        if (t != null) b.append("meal").append(t.meal());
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
        int listBottom = a.y() + (view().list().size() + 1) * ROW;
        ui.add(Button.builder(Component.translatable("concord.screen.timetables.new"), b -> {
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
            ui.add(Button.builder(Component.translatable("concord.screen.timetables.save"), b -> {
                if (!nameOk(draft)) return;
                String n = draft.strip();
                if (naming.equals("new")) send("", "new", 0, n);
                else send(selected, "rename", 0, n);
                pending = n;
                naming = null;
                ui.rebuild();
            }).bounds(e.right() - 100, e.y() - 4, 48, 16).build());
            ui.add(Button.builder(Component.translatable("concord.screen.timetables.cancel"), b -> {
                naming = null;
                ui.rebuild();
            }).bounds(e.right() - 48, e.y() - 4, 48, 16).build());
        }

        TimetableView t = current();
        if (t == null || selected.isEmpty()) return;
        int y = e.y() + 44 + (t.blocks().size() + 1) * BLOCK_ROW;
        ui.add(Button.builder(Component.translatable("concord.screen.timetables.add_block"), b -> send(selected, "add_block", 0, ""))
                .bounds(e.x(), y + 2, 60, 16).build());

        int by = a.bottom() - 20;
        ui.add(Button.builder(Component.translatable("concord.screen.timetables.rename"), b -> {
            naming = "rename";
            draft = selected;
            ui.rebuild();
        }).bounds(e.x(), by, 70, 20).build());
        ui.add(Button.builder(Component.translatable(armed() ? "concord.screen.timetables.sure" : "concord.screen.timetables.delete"), b -> {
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
        row(g, ui, a, lw, y, Component.translatable("concord.screen.timetables.standard").getString(), selected.isEmpty(), DIM);
        for (TimetableView t : v.list()) {
            y += ROW;
            row(g, ui, a, lw, y, t.name(), t.name().equals(selected), WHITE);
        }

        // The selected timetable.
        Rect e = editor(a);
        TimetableView t = current();
        if (t == null) return;
        var font = ui.font();
        if (naming == null) {
            g.drawString(font, selected.isEmpty() ? Component.translatable("concord.screen.timetables.standard").getString() : t.name(), e.x(), e.y(), GOLD);
        }
        int hours = v.hours(t);
        double over = hours - v.dayHours();
        Component total = over > 0
                ? Component.translatable("concord.screen.timetables.over", hours, fmt(over))
                : Component.translatable("concord.screen.timetables.hours", hours);
        if (naming == null) g.drawString(font, total, e.right() - font.width(total), e.y(), over > 0 ? AMBER : GREY);

        strip(g, ui, v, t, e.x(), e.y() + 16, Math.max(1, e.w() / 24), false);

        blocks.setRows(java.util.stream.IntStream.range(0, t.blocks().size() + 1).boxed().toList());
        blocks.render(g, ui, blocksRect(e));
        int by = e.y() + 44 + (t.blocks().size() + 1) * BLOCK_ROW;
        if (selected.isEmpty()) return;

        by += 24;
        Map<UUID, String> names = names();
        List<String> on = new ArrayList<>();
        for (UUID id : t.members()) on.add(names.getOrDefault(id, "?"));
        Page.wrapped(g, font, on.isEmpty() ? Component.translatable("concord.screen.timetables.nobody")
                : Component.translatable("concord.screen.timetables.members", String.join(", ", on)), e.x(), by, e.w(), GREY);
    }

    /** A colour at a third of its brightness. */
    /**
     * A day as a strip of 24 hours, cw wide each, from y: blocks in their kinds' colours (dimmed
     * outside their windows), meal marks above, now under it, hour labels below. With tips,
     * hovering an hour names its block and span. Returns the y under it.
     */
    static int strip(GuiGraphics g, UiContext ui, TimetablesView v, TimetableView t, int x, int y, int cw, boolean tips) {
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
        if (level != null) {
            int nx = x + (int) Math.round(Timetables.hours(level.getDayTime()) * cw);
            g.fill(nx - 1, y + STRIP_H + 1, nx + 2, y + STRIP_H + 4, RED);
        }
        for (int h = 0; h < 24; h += 6) g.drawString(ui.font(), String.format("%02d", h), x + h * cw, y + STRIP_H + 5, DIM);
        return y + STRIP_H + 14;
    }

    private static int dim(int c) {
        return 0xFF000000 | ((c >> 16 & 0xFF) / 3) << 16 | ((c >> 8 & 0xFF) / 3) << 8 | (c & 0xFF) / 3;
    }

    private Rect blocksRect(Rect e) {
        return new Rect(e.x(), e.y() + 44, Math.min(e.w(), BLOCKS_W), blocks.height());
    }

    private BlockView block(int i) {
        TimetableView t = current();
        if (t == null) return new BlockView(Timetables.JOB, 0, 1);
        return i >= t.blocks().size() ? t.mealBlock() : t.blocks().get(i);
    }

    /** The last row is the meal hour: it can be moved, not removed or resized. */
    private boolean isMeal(int i) {
        TimetableView t = current();
        return t != null && i >= t.blocks().size();
    }

    private static Cell swatch(BlockView b) {
        int colour = COLOURS.getOrDefault(b.kind(), GREY);
        return (g, ui, r, align) -> g.fill(r.x(), r.y() + 1, r.x() + 3, r.bottom() - 2, colour);
    }

    /** The kind: a menu for your own timetables, plain for the standard day. */
    private Cell kindCell(int i) {
        BlockView b = block(i);
        String kind = Component.translatable("concord.timetable.kind." + b.kind()).getString();
        if (isMeal(i)) return Cell.text(kind, AMBER);
        if (selected.isEmpty()) return Cell.text(kind, WHITE);
        List<Component> opts = Timetables.KINDS.stream().map(k -> (Component) Component.translatable("concord.timetable.kind." + k)).toList();
        return Cell.dropdown(kind, WHITE, opts, Timetables.KINDS.indexOf(b.kind()), k -> send(selected, "kind:" + Timetables.KINDS.get(k), i, ""));
    }

    /** A block's start or end hour: a stepper for your own timetables, plain for the standard day. */
    private Cell hourCell(int i, String which) {
        BlockView b = block(i);
        String value = String.format("%02d", which.equals("start") ? b.start() : b.end());
        if (isMeal(i)) {
            if (selected.isEmpty() || which.equals("end")) return Cell.text(value, GREY);
            return Cell.stepper(value, WHITE, (dir, big) -> send(selected, dir < 0 ? "meal-" : "meal+", i, ""));
        }
        if (selected.isEmpty()) return Cell.text(value, WHITE);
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

    private void row(GuiGraphics g, UiContext ui, Rect a, int lw, int y, String name, boolean selected, int colour) {
        if (selected) g.fill(a.x() - 2, y - 2, a.x() + lw, y + ROW - 2, 0x40FFFFFF);
        Page.text(g, ui.font(), name, a.x(), y, lw - 4, selected ? GOLD : colour);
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
        if (t != null && blocks.click(ui, blocksRect(editor(a)), x, y, button)) return true;
        if (x < a.x() - 2 || x >= a.x() + listW(a)) return false;
        int i = (int) Math.floor((y - a.y() + 2) / ROW);
        List<TimetableView> list = view().list();
        if (i < 0 || i > list.size()) return false;
        String pick = i == 0 ? "" : list.get(i - 1).name();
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
        if (focus != null) Optional.of(focus).filter(f -> f.isEmpty() || view().list().stream().anyMatch(t -> t.name().equals(f)))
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
