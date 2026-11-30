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
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** One settlement's numbers: people, loyalty, food, beds, stockpiles; and disbanding. */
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
            ui.add(Button.builder(label, b -> Minecraft.getInstance().setScreen(new DisbandScreen(parent, data.get(), s)))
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
        if (n > 0) {
            double l = s.averageLoyalty();
            y = row(g, ui, left, vx, y, "loyalty", Component.literal(Math.round(l) + " (").append(band(l)).append(")"), bandColour(l));
        }
        y = row(g, ui, left, vx, y, "food", food(s, data.get().mealsPerDay()), WHITE);
        y += 6;
        int beds = s.beds().total();
        y = row(g, ui, left, vx, y, "house_beds", Component.literal(String.valueOf(s.beds().proper())), WHITE);
        y = row(g, ui, left, vx, y, "makeshift_beds", Component.literal(String.valueOf(s.beds().makeshift())), WHITE);
        Component bedsValue = Component.literal(beds + " / " + n);
        List<Component> bedTip = new ArrayList<>();
        for (VillagerView v : s.villagers()) {
            if (v.housing() <= 0) bedTip.add(Component.translatable("concord.screen.admin.tip.no_bed", v.name()).withColor(RED));
            else if (v.housing() < 1) bedTip.add(Component.translatable("concord.screen.admin.tip.makeshift", v.name()).withColor(AMBER));
        }
        ui.tooltipIf(new Rect(vx, y - 1, font.width(bedsValue), 10), bedTip);
        y = row(g, ui, left, vx, y, "beds_needed", bedsValue, beds < n ? RED : GREEN);
        if (s.beds().overcrowded() > 0) {
            y = row(g, ui, left, vx, y, "overcrowded", Component.literal(String.valueOf(s.beds().overcrowded())), AMBER);
        }
        y += 6;
        row(g, ui, left, vx, y, "stockpiles", Component.literal(String.valueOf(s.stockpiles())), WHITE);
    }

    private static int row(GuiGraphics g, UiContext ui, int x, int vx, int y, String key, Component value, int colour) {
        g.drawString(ui.font(), Component.translatable("concord.screen.admin.row." + key), x, y, GREY);
        g.drawString(ui.font(), value, vx, y, colour);
        return y + ROW;
    }
}
