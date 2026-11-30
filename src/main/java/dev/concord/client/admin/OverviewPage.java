package dev.concord.client.admin;

import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.ResearchView;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.AdminSnapshotPayload.TechView;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** The colony at a glance: research, then each settlement with its problems, each linking to where it's fixed. */
public final class OverviewPage implements Page {
    private final Supplier<AdminSnapshotPayload> data;
    private final Links links = new Links();

    public OverviewPage(Supplier<AdminSnapshotPayload> data) {
        this.data = data;
    }

    private record Alert(Component text, String page) {
    }

    static List<Alert> alerts(SettlementView s, int mealsPerDay) {
        List<Alert> out = new ArrayList<>();
        if (!s.summary().enclosed()) out.add(new Alert(Component.translatable("concord.screen.admin.broken"), "buildings"));
        if (!s.villagers().isEmpty()) {
            if (s.stockpiles() == 0) out.add(new Alert(Component.translatable("concord.screen.admin.alert.no_stockpile"), "buildings"));
            else if (days(s, mealsPerDay) < 1) out.add(new Alert(Component.translatable("concord.screen.admin.alert.food"), "summary"));
            long stranded = s.villagers().stream().filter(v -> v.body().stranded()).count();
            if (stranded > 0) out.add(new Alert(Component.translatable("concord.screen.admin.alert.stranded", stranded), "people"));
            if (s.beds().total() < s.villagers().size()) {
                out.add(new Alert(Component.translatable("concord.screen.admin.alert.beds", s.villagers().size() - s.beds().total()), "summary"));
            }
        }
        if (s.shortBy() > 0) out.add(new Alert(Component.translatable("concord.screen.admin.alert.short", s.shortBy()), "jobs"));
        return out;
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        links.clear();
        var font = ui.font();
        AdminSnapshotPayload snap = data.get();
        int left = a.x(), y = a.y();
        g.drawString(font, Component.translatable("concord.screen.admin.colony", snap.colonyName()), left, y, GOLD);
        y += ROW + 6;
        ResearchView r = snap.research();
        Component rate = Component.translatable("concord.screen.admin.research_rate", fmt(r.perDay()));
        links.draw(g, ui, rate, left, y, WHITE, research(), null);
        ui.tooltipIf(new Rect(left, y - 1, font.width(rate), 10), ResearchPage.rateTip(r));
        y += ROW;
        List<TechView> open = ResearchPage.techs(snap, 1).stream().filter(t -> t.progress().share() > 0).toList();
        if (ResearchPage.techs(snap, 1).isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.research.nothing_open"), left + 10, y, GREY);
            y += ROW;
        } else if (open.isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.admin.research_idle", fmt(r.pool())), left + 10, y, AMBER);
            y += ROW;
        }
        for (TechView t : open) {
            g.drawString(font, ResearchPage.techName(t.id()), left + 10, y, WHITE);
            ResearchPage.bar(g, ui, t.progress(), left + 110, y, Math.min(260, a.w() - 110));
            ui.tooltipIf(new Rect(left + 10, y - 1, a.w() - 10, 10), ResearchPage.techTip(t));
            y += ROW;
        }
        y += 10;
        for (SettlementView s : snap.settlements()) {
            UUID id = s.summary().id();
            links.draw(g, ui, Component.literal(name(s)), left, y, WHITE, page(id, "summary"), null);
            g.drawString(font, Component.translatable("concord.screen.admin.population", s.villagers().size()), left + 120, y, GREY);
            if (!s.villagers().isEmpty()) {
                double loyalty = s.averageLoyalty();
                g.drawString(font, band(loyalty), left + 200, y, bandColour(loyalty));
            }
            g.drawString(font, food(s, snap.mealsPerDay()), left + 270, y, GREY);
            y += ROW;
            for (Alert alert : alerts(s, snap.mealsPerDay())) {
                links.draw(g, ui, alert.text(), left + 10, y, RED, page(id, alert.page()), null);
                y += ROW;
            }
            y += 4;
            if (y > a.bottom() - ROW) break;
        }
    }

    @Override
    public boolean click(UiContext ui, Rect area, double x, double y, int button) {
        return button == 0 && links.click(ui, x, y);
    }
}
