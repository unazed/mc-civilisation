package dev.concord.client.admin;

import dev.concord.client.ui.Page;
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
 * one on the right as a 24-hour strip and its blocks, each with its kind (click to cycle) and
 * start and end steppers. New and Rename take a name in place of the title; Delete needs a
 * second click within 4 s.
 */
public final class TimetablesPage implements Page {
    private static final int LIST_W = 120, BLOCK_ROW = 18, STRIP_H = 10;
    private static final long CONFIRM_MS = 4000;
    private static final Map<String, Integer> COLOURS = Map.of(
            Timetables.JOB, 0xFF7E9CC0, Timetables.FARM, 0xFF5DCAA5, Timetables.STUDY, 0xFFAFA9EC);

    private final Supplier<AdminSnapshotPayload> data;
    /** The selected timetable's name; "" is the standard day. */
    private String selected;
    /** "new", "rename" or null. */
    private String naming;
    private String draft = "";
    private long deleteArmed;
    /** Select this once the server has it (after New or Rename). */
    private String pending;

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
        return b.toString();
    }

    private Rect editor(Rect a) {
        return a.rightOf(LIST_W + 14, 0);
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
        int y = e.y() + 44;
        for (int i = 0; i < t.blocks().size(); i++) {
            final int index = i;
            BlockView bl = t.blocks().get(i);
            ui.add(Button.builder(Component.translatable("concord.timetable.kind." + bl.kind()), b -> send(selected, "kind", index, ""))
                    .bounds(e.x() + 6, y, 44, 16).build());
            stepper(ui, e.x() + 58, y, index, "start");
            stepper(ui, e.x() + 118, y, index, "end");
            ui.add(Button.builder(Component.literal("×"), b -> send(selected, "remove", index, "")).bounds(e.x() + 178, y, 16, 16).build());
            y += BLOCK_ROW;
        }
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

    /** [-] value [+] for a block's start or end; the value is drawn in render. */
    private void stepper(UiContext ui, int x, int y, int index, String which) {
        ui.add(Button.builder(Component.literal("-"), b -> send(selected, which + "-", index, "")).bounds(x, y, 14, 16).build());
        ui.add(Button.builder(Component.literal("+"), b -> send(selected, which + "+", index, "")).bounds(x + 38, y, 14, 16).build());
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

        // The list.
        int y = a.y();
        row(g, ui, a, y, Component.translatable("concord.screen.timetables.standard").getString(), selected.isEmpty(), DIM);
        for (TimetableView t : v.list()) {
            y += ROW;
            row(g, ui, a, y, t.name(), t.name().equals(selected), WHITE);
        }

        // The selected timetable.
        Rect e = editor(a);
        TimetableView t = current();
        if (t == null) return;
        var font = ui.font();
        if (naming == null) {
            g.drawString(font, selected.isEmpty() ? Component.translatable("concord.screen.timetables.standard").getString() : t.name(), e.x(), e.y(), GOLD);
        }
        int hours = Timetables.hours(t.mask());
        double over = hours - v.dayHours();
        Component total = over > 0
                ? Component.translatable("concord.screen.timetables.over", hours, fmt(over))
                : Component.translatable("concord.screen.timetables.hours", hours);
        if (naming == null) g.drawString(font, total, e.right() - font.width(total), e.y(), over > 0 ? AMBER : GREY);

        int sy = e.y() + 16, cw = Math.max(1, e.w() / 24);
        for (int h = 0; h < 24; h++) {
            int colour = 0xFF303030;
            for (BlockView bl : t.blocks()) if (Timetables.covers(bl.block().mask(), h)) colour = COLOURS.getOrDefault(bl.kind(), GREY);
            g.fill(e.x() + h * cw, sy, e.x() + (h + 1) * cw - 1, sy + STRIP_H, colour);
        }
        for (int h = 0; h < 24; h += 6) g.drawString(font, String.format("%02d", h), e.x() + h * cw, sy + STRIP_H + 2, DIM);

        int by = e.y() + 44;
        for (BlockView bl : t.blocks()) {
            int colour = COLOURS.getOrDefault(bl.kind(), GREY);
            g.fill(e.x(), by + 2, e.x() + 3, by + 14, colour);
            if (selected.isEmpty()) {
                g.drawString(font, Component.translatable("concord.timetable.kind." + bl.kind()).getString() + "  "
                        + Timetables.span(bl.block()), e.x() + 8, by + 4, WHITE);
            } else {
                centred(g, ui, String.format("%02d", bl.start()), e.x() + 72, by + 4);
                centred(g, ui, String.format("%02d", bl.end()), e.x() + 132, by + 4);
            }
            by += BLOCK_ROW;
        }
        if (selected.isEmpty()) return;

        by += 24;
        Map<UUID, String> names = names();
        List<String> on = new ArrayList<>();
        for (UUID id : t.members()) on.add(names.getOrDefault(id, "?"));
        Page.wrapped(g, font, on.isEmpty() ? Component.translatable("concord.screen.timetables.nobody")
                : Component.translatable("concord.screen.timetables.members", String.join(", ", on)), e.x(), by, e.w(), GREY);
    }

    private static void centred(GuiGraphics g, UiContext ui, String s, int cx, int y) {
        g.drawString(ui.font(), s, cx + 12 - ui.font().width(s) / 2, y, WHITE);
    }

    private void row(GuiGraphics g, UiContext ui, Rect a, int y, String name, boolean selected, int colour) {
        if (selected) g.fill(a.x() - 2, y - 2, a.x() + LIST_W, y + ROW - 2, 0x40FFFFFF);
        Page.text(g, ui.font(), name, a.x(), y, LIST_W - 4, selected ? GOLD : colour);
    }

    private Map<UUID, String> names() {
        Map<UUID, String> out = new HashMap<>();
        for (var s : data.get().settlements()) for (var v : s.villagers()) out.put(v.id(), v.name());
        return out;
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        if (x < a.x() - 2 || x >= a.x() + LIST_W) return false;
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
    public void focus(String focus) {
        if (focus != null) Optional.of(focus).filter(f -> f.isEmpty() || view().list().stream().anyMatch(t -> t.name().equals(f)))
                .ifPresent(f -> selected = f);
    }
}
