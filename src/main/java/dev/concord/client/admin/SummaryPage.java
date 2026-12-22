package dev.concord.client.admin;

import dev.concord.client.DisbandScreen;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.AdminSnapshotPayload.VillagerView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** One settlement's numbers: people, births, loyalty, food, beds, stockpiles; and disbanding. */
public final class SummaryPage implements Page {
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private final Screen parent;

    public SummaryPage(Supplier<AdminSnapshotPayload> data, UUID id, Screen parent) {
        this.data = data;
        this.id = id;
        this.parent = parent;
    }

    @Override
    public String widgetKey() {
        return settlement(data, id).map(s -> String.valueOf(s.summary().capital())).orElse("");
    }

    @Override
    public void init(UiContext ui, Rect a) {
        settlement(data, id).ifPresent(s -> {
            Component label = Component.translatable(s.summary().capital() ? "concord.screen.admin.disband_colony" : "concord.screen.admin.disband");
            ui.add(dev.concord.client.ui.FlatButton.of(label, b -> Minecraft.getInstance().setScreen(new DisbandScreen(parent, data.get(), s)))
                    .bounds(a.x(), a.bottom() - 20, 200, 20).build());
        });
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        var font = ui.font();
        int left = a.x(), y = a.y(), vx = left + 130;
        g.drawString(font, name(s), left, y, GOLD);
        y += ROW + 8;
        int n = s.villagers().size();
        y = row(g, ui, left, vx, y, "population", Component.literal(String.valueOf(n)), WHITE);
        List<VillagerView> expecting = s.villagers().stream().filter(v -> v.who().expecting())
                .sorted(Comparator.comparingLong(v -> v.who().dueIn())).toList();
        if (!expecting.isEmpty()) {
            Component value = Component.translatable("concord.screen.admin.expecting", expecting.size(), dueDays(expecting.get(0)));
            List<Component> tip = new ArrayList<>();
            for (VillagerView v : expecting) tip.add(Component.translatable("concord.screen.admin.tip.expecting", v.name(), dueDays(v)));
            ui.tooltipIf(new Rect(vx, y - 1, font.width(value), 10), tip);
            y = row(g, ui, left, vx, y, "expecting", value, WHITE);
        }
        if (n > 0) {
            double l = s.averageLoyalty();
            y = row(g, ui, left, vx, y, "loyalty", Component.literal(Math.round(l) + " (").append(band(l)).append(")"), bandColour(l));
        }
        int perDay = data.get().mealsPerDay();
        y = row(g, ui, left, vx, y, "food", food(s, perDay), WHITE);
        // Fresh water at the Hall's tanks, and how long it lasts at 20 L a villager a day.
        double water = s.stats().water();
        Component watered = water < 0 ? Component.translatable("concord.screen.admin.water.none")
                : n == 0 ? Component.translatable("concord.screen.admin.water.litres", Math.round(water))
                : Component.translatable("concord.screen.admin.water.days", Math.round(water), fmt(dev.concord.sim.Thirst.days(water, n)));
        y = row(g, ui, left, vx, y, "water", watered, water < 0 || n > 0 && dev.concord.sim.Thirst.days(water, n) < 0.5 ? AMBER : WHITE);
        y = births(g, ui, left, vx, y, s, days(s, perDay));
        y += 6;
        int beds = s.beds().total();
        y = row(g, ui, left, vx, y, "house_beds", Component.literal(String.valueOf(s.beds().proper())), WHITE);
        y = row(g, ui, left, vx, y, "makeshift_beds", Component.literal(String.valueOf(s.beds().makeshift())), WHITE);
        Component bedsValue = Component.literal(beds + " / " + n);
        if (!expecting.isEmpty()) bedsValue = bedsValue.copy().append(" ")
                .append(Component.translatable("concord.screen.admin.expected", expecting.size()));
        List<Component> bedTip = new ArrayList<>();
        for (VillagerView v : s.villagers()) {
            if (v.housing() <= 0) bedTip.add(Component.translatable("concord.screen.admin.tip.no_bed", v.name()).withColor(RED));
            else if (!v.factors().home().house()) bedTip.add(Component.translatable("concord.screen.admin.tip.makeshift", v.name()).withColor(AMBER));
        }
        ui.tooltipIf(new Rect(vx, y - 1, font.width(bedsValue), 10), bedTip);
        y = row(g, ui, left, vx, y, "beds_needed", bedsValue, beds < n ? RED : beds < n + expecting.size() ? AMBER : GREEN);
        if (s.beds().overcrowded() > 0) {
            y = row(g, ui, left, vx, y, "overcrowded", Component.literal(String.valueOf(s.beds().overcrowded())), AMBER);
        }
        y += 6;
        row(g, ui, left, vx, y, "stockpiles", Component.literal(String.valueOf(s.stockpiles())), WHITE);
    }

    /** "Births: allowed", or what's holding them back; hover for the food and the streak. */
    private static int births(GuiGraphics g, UiContext ui, int x, int vx, int y, SettlementView s, double cover) {
        AdminSnapshotPayload.BirthsView b = s.stats().births();
        if (!b.enabled()) return row(g, ui, x, vx, y, "births", Component.translatable("concord.screen.admin.births.off"), GREY);
        Component value;
        boolean ok = false;
        if (s.villagers().size() < 2) {
            value = Component.translatable("concord.screen.admin.births.people");
        } else if (cover < b.coverDays()) {
            value = Component.translatable("concord.screen.admin.births.food", fmt(cover), fmt(b.coverDays()));
        } else if (b.streak() < b.streakDays()) {
            value = Component.translatable("concord.screen.admin.births.streak", b.streak(), b.streakDays());
        } else {
            value = Component.translatable("concord.screen.admin.births.allowed");
            ok = true;
        }
        if (!Double.isInfinite(cover)) {
            ui.tooltipIf(new Rect(vx, y - 1, ui.font().width(value), 10), List.of(Component.translatable(
                    b.streak() == 1 ? "concord.screen.admin.tip.births_one" : "concord.screen.admin.tip.births",
                    fmt(cover), b.streak(), fmt(b.coverDays()), b.streakDays())));
        }
        return row(g, ui, x, vx, y, "births", value, ok ? GREEN : AMBER);
    }

    static String dueDays(VillagerView v) {
        return fmt(v.who().dueIn() / 24000.0);
    }

    private static int row(GuiGraphics g, UiContext ui, int x, int vx, int y, String key, Component value, int colour) {
        g.drawString(ui.font(), Component.translatable("concord.screen.admin.row." + key), x, y, GREY);
        g.drawString(ui.font(), value, vx, y, colour);
        return y + ROW;
    }
}
