package dev.concord.client.admin;

import dev.concord.client.ui.Page;
import dev.concord.client.ui.Popup;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.AdminSnapshotPayload.VillagerView;
import dev.concord.network.AdminSnapshotPayload.WorkplaceView;
import dev.concord.network.JobActionPayload;
import dev.concord.sim.Loyalty;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** A settlement's villagers as a table; the selected one's details, pin and assignment on the right. */
public final class PeoplePage implements Page {
    private static final int DETAIL = 180;
    /** Table | details: drag to resize. */
    private final dev.concord.client.ui.Split split = new dev.concord.client.ui.Split("admin:people", dev.concord.client.ui.Split.Keep.RIGHT, DETAIL, 120, 150, 10);
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private final Table<VillagerView> table;
    private final Links links = new Links();

    public PeoplePage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
        table = new Table<VillagerView>(VillagerView::id)
                .empty(Component.translatable("concord.screen.admin.no_villagers"))
                .column(new Table.Column<VillagerView>(Component.translatable("concord.screen.admin.col.name"), 0, VillagerView::name)
                        .sort(Comparator.comparing(VillagerView::name)))
                .column(new Table.Column<VillagerView>(Component.translatable("concord.screen.admin.col.loyalty"), 50,
                        v -> String.valueOf(Math.round(v.loyalty())))
                        .colour(v -> bandColour(v.loyalty())).sort(Comparator.comparingDouble(VillagerView::loyalty)).right())
                .column(new Table.Column<VillagerView>(Component.translatable("concord.screen.admin.col.job"), 0, this::job)
                        .colour(v -> v.body().job().isEmpty() ? AMBER : GREY).sort(Comparator.comparing(v -> job(v))))
                .column(new Table.Column<VillagerView>(Component.empty(), 12, v -> v.body().pinned() ? "•" : "")
                        .colour(v -> GOLD).tip(v -> v.body().pinned() ? List.of(Component.translatable("concord.screen.admin.pinned")) : null))
                .onSelect(v -> {
                });
    }

    /** The settlement being drawn, for naming workplaces. */
    private SettlementView current;
    /** Where the selected villager's timetable is drawn (click for the picker), or null. */
    private Rect timetableLink;
    private UUID timetableOf;

    private String job(VillagerView v) {
        if (v.body().job().isEmpty()) return "-";
        if (current != null) {
            for (WorkplaceView w : current.jobs()) if (w.pos().equals(v.body().workplace())) return workplace(w);
        }
        return v.body().job();
    }

    /** The selected villager, from the latest data (the table's rows only update when drawn). */
    private VillagerView selected() {
        Object key = table.selectedKey();
        if (key == null) return null;
        return settlement(data, id).flatMap(s -> s.villagers().stream().filter(v -> v.id().equals(key)).findFirst()).orElse(null);
    }

    @Override
    public void focus(String focus) {
        table.select(UUID.fromString(focus));
    }

    @Override
    public String widgetKey() {
        VillagerView v = selected();
        return v == null ? "" : v.id() + v.body().job() + v.body().pinned();
    }

    @Override
    public void init(UiContext ui, Rect a) {
        VillagerView v = selected();
        SettlementView s = settlement(data, id).orElse(null);
        if (v == null || s == null) return;
        Rect d = split.right(a);
        int y = a.bottom() - 20;
        Button pin = ui.add(Button.builder(Component.translatable(v.body().pinned() ? "concord.screen.admin.unpin" : "concord.screen.admin.pin"),
                b -> send(BlockPos.ZERO, v.id(), v.body().pinned() ? "unpin" : "pin")).bounds(d.x(), y, 70, 20).build());
        pin.active = !v.body().job().isEmpty();
        Button assign = ui.add(Button.builder(Component.translatable("concord.screen.admin.assign"), b -> {
            List<WorkplaceView> jobs = s.jobs();
            List<Component> names = jobs.stream().map(w -> (Component) Component.literal(workplace(w) + "  " + w.workers().size() + "/" + w.allowed())).toList();
            int current = -1;
            for (int i = 0; i < jobs.size(); i++) if (jobs.get(i).pos().equals(v.body().workplace()) && !v.body().job().isEmpty()) current = i;
            ui.popup(new Popup(b.getX(), b.getY() + 20, names, current, i -> send(jobs.get(i).pos(), v.id(), "assign")));
        }).bounds(d.x() + 74, y, 90, 20).build());
        assign.active = !s.jobs().isEmpty();
    }

    private void send(BlockPos pos, UUID villager, String action) {
        PacketDistributor.sendToServer(new JobActionPayload(id, pos, villager, action));
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        links.clear();
        timetableLink = null;
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        current = s;
        g.drawString(ui.font(), name(s), a.x(), a.y(), GOLD);
        Rect body = a.below(ROW + 6, 0);
        table.setRows(s.villagers());
        table.render(g, ui, split.left(body));
        split.render(g, body, ui.mouseX(), ui.mouseY());
        VillagerView v = selected();
        Rect d = split.right(body);
        if (v == null) {
            if (!s.villagers().isEmpty()) Page.wrapped(g, ui.font(), Component.translatable("concord.screen.admin.pick_villager"), d.x(), d.y() + 2, d.w(), GREY);
            return;
        }
        detail(g, ui, v, d);
    }

    private void detail(GuiGraphics g, UiContext ui, VillagerView v, Rect d) {
        var font = ui.font();
        int x = d.x(), y = d.y() + 2;
        g.drawString(font, v.name(), x, y, GOLD);
        y += ROW;
        double l = v.loyalty();
        g.drawString(font, Component.translatable("concord.screen.admin.loyalty", Math.round(l), band(l)), x, y, bandColour(l));
        y += ROW + 4;
        y = factor(g, ui, x, y, "food", v.food(), Loyalty.FOOD);
        y = factor(g, ui, x, y, "housing", v.housing(), Loyalty.HOUSING);
        int payY = y;
        y = factor(g, ui, x, y, "pay", v.pay(), Loyalty.PAY);
        var pay = v.factors().pay();
        ui.tooltipIf(new Rect(x, payY - 1, 160, 10), pay.going() <= 0 && pay.meals() <= 0 && pay.basket() <= 0
                ? List.of(Component.translatable("concord.screen.admin.tip.pay_none"))
                : List.of(Component.translatable("concord.screen.admin.tip.pay_going", fmt2(pay.going())),
                        Component.translatable("concord.screen.admin.tip.pay_got", fmt2(pay.meals() + pay.basket()),
                                fmt2(pay.meals()), fmt2(pay.basket())).withColor(GREY)));
        y = factor(g, ui, x, y, "work", v.output().work(), Loyalty.WORK);
        y += 4;
        y = productivity(g, ui, x, y, v);
        g.drawString(font, Component.translatable("concord.screen.admin.meals"), x, y, WHITE);
        int bx = x + 70;
        if (v.meals().isEmpty()) g.drawString(font, Component.translatable("concord.screen.admin.no_meals"), bx, y, GREY);
        for (double m : v.meals()) {
            int h = (int) Math.round(Math.min(1, m) * 8);
            g.fill(bx, y + 8 - h, bx + 5, y + 8, m >= 1 ? GREEN : m > 0 ? AMBER : RED);
            g.fill(bx, y + 8, bx + 5, y + 9, 0xFF606060);
            bx += 7;
        }
        y += ROW + 4;
        g.drawString(font, Component.translatable("concord.screen.admin.tenure", v.tenureTicks() / 24000), x, y, GREY);
        y += ROW;
        Component traits = Component.translatable("concord.screen.admin.traits", Math.round(v.who().foresight() * 100),
                Math.round(v.who().optimism() * 100));
        g.drawString(font, traits, x, y, GREY);
        ui.tooltipIf(new Rect(x, y - 1, font.width(traits), 10), List.of(Component.translatable("concord.screen.admin.tip.foresight"),
                Component.translatable("concord.screen.admin.tip.optimism")));
        y += ROW;
        if (v.who().expecting()) {
            g.drawString(font, Component.translatable("concord.screen.admin.due", SummaryPage.dueDays(v)), x, y, GREEN);
            y += ROW;
        }
        g.drawString(font, Component.translatable(v.body().embodied() ? "concord.screen.admin.embodied" : "concord.screen.admin.simulated"), x, y, GREY);
        y += ROW;
        if (v.body().job().isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.admin.unemployed"), x, y, AMBER);
        } else {
            links.draw(g, ui, Component.translatable("concord.screen.admin.job", v.body().job()), x, y, LINK,
                    page(id, "jobs"), String.valueOf(v.body().workplace().asLong()));
        }
        AdminSnapshotPayload.TimetablesView tt = data.get().timetables();
        if (tt.unlocked()) {
            y += ROW;
            String name = tt.of(v.id()).name();
            String shown = (name.isEmpty() ? Component.translatable("concord.screen.timetables.standard").getString() : name) + " ▾";
            g.drawString(font, Component.translatable("concord.screen.admin.timetable"), x, y, WHITE);
            g.drawString(font, shown, x + 70, y, LINK);
            timetableLink = new Rect(x + 70, y - 1, font.width(shown), 10);
            timetableOf = v.id();
        }
        if (v.body().stranded()) {
            y += ROW + 4;
            BlockPos at = v.body().strandedAt();
            for (FormattedCharSequence line : font.split(Component.translatable("concord.screen.admin.stranded",
                    at.getX() + " " + at.getY() + " " + at.getZ(), Math.max(1, Math.round(v.body().strandedSeconds() / 60.0))), d.w())) {
                g.drawString(font, line, x, y, AMBER);
                y += 10;
            }
        }
    }

    /** "Productivity ×1.10", hover for its parts. */
    private static int productivity(GuiGraphics g, UiContext ui, int x, int y, VillagerView v) {
        AdminSnapshotPayload.Output o = v.output();
        double p = o.productivity();
        Component label = Component.translatable("concord.screen.admin.productivity");
        String value = "×" + String.format(java.util.Locale.ROOT, "%.2f", p);
        g.drawString(ui.font(), label, x, y, WHITE);
        g.drawString(ui.font(), value, x + 70, y, p >= 1 ? GREEN : p >= 0.8 ? AMBER : RED);
        List<Component> tip = new java.util.ArrayList<>();
        tip.add(Component.translatable("concord.screen.admin.tip.productivity_loyalty", band(v.loyalty()),
                String.format(java.util.Locale.ROOT, "%.2f", o.loyaltyPart())));
        tip.add(Component.translatable("concord.screen.admin.tip.productivity_fatigue",
                String.format(java.util.Locale.ROOT, "%.2f", o.fatiguePart()), fmt(o.fatigue())));
        if (o.strainDays() > 0) tip.add(Component.translatable("concord.screen.admin.tip.strain", o.strainDays()).withColor(AMBER));
        tip.add(Component.translatable("concord.screen.admin.tip.hours_today", fmt(o.hoursToday())).withColor(GREY));
        ui.tooltipIf(new Rect(x, y - 1, 70 + ui.font().width(value), 10), tip);
        return y + ROW + 4;
    }

    private static String fmt2(double v) {
        return v < 1 && v > 0 ? String.format(java.util.Locale.ROOT, "%.2f", v) : fmt(v);
    }

    private static int factor(GuiGraphics g, UiContext ui, int x, int y, String key, double value, double weight) {
        g.drawString(ui.font(), Component.translatable("concord.screen.admin.factor." + key), x, y, WHITE);
        g.drawString(ui.font(), Math.round(value * 100) + "%", x + 70, y, value >= 1 ? GREEN : value > 0 ? AMBER : RED);
        g.drawString(ui.font(), "+" + fmt(value * weight) + " / " + fmt(weight), x + 110, y, GREY);
        return y + ROW;
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        if (links.click(ui, x, y)) return true;
        if (timetableLink != null && timetableLink.contains(x, y)) {
            AdminSnapshotPayload.TimetablesView tt = data.get().timetables();
            List<String> names = new java.util.ArrayList<>();
            names.add("");
            tt.list().forEach(t -> names.add(t.name()));
            List<Component> labels = names.stream().map(n -> n.isEmpty()
                    ? Component.translatable("concord.screen.timetables.standard") : (Component) Component.literal(n)).toList();
            UUID villager = timetableOf;
            ui.popup(new Popup(timetableLink.x(), timetableLink.bottom() + 2, labels, names.indexOf(tt.of(villager).name()),
                    i -> PacketDistributor.sendToServer(new dev.concord.network.TimetableActionPayload(names.get(i), "assign", 0, "", villager))));
            return true;
        }
        Rect body = a.below(ROW + 6, 0);
        if (button == 0 && split.press(body, x, y)) {
            if (!split.dragging()) ui.rebuild();
            return true;
        }
        String before = widgetKey();
        boolean used = table.click(ui, split.left(body), x, y, button);
        if (!before.equals(widgetKey())) ui.rebuild();
        return used;
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        Rect body = a.below(ROW + 6, 0);
        return table.scroll(split.left(body), x, y, amount);
    }

    @Override
    public boolean drag(UiContext ui, Rect a, double x, double y) {
        return split.drag(a.below(ROW + 6, 0), x);
    }

    @Override
    public boolean release(UiContext ui, Rect a) {
        if (!split.release()) return false;
        ui.rebuild();
        return true;
    }
}
