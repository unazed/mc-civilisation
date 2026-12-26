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

/**
 * The colony at a glance: the date and its people, research, each settlement with its food as a
 * bar and its problems (each linking to where it's fixed), then what's happened lately.
 */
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
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level != null) {
            Component date = date(level.getDayTime(), true);
            g.drawString(font, date, a.right() - font.width(date), y, GREY);
        }
        y += ROW;
        int people = 0, expecting = 0;
        for (SettlementView s : snap.settlements()) {
            people += s.villagers().size();
            for (var v : s.villagers()) if (v.who().expecting()) expecting++;
        }
        g.drawString(font, expecting > 0 ? Component.translatable("concord.screen.admin.people_expecting", people, expecting)
                : Component.translatable("concord.screen.admin.population", people), left, y, GREY);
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
            double cover = days(s, snap.mealsPerDay());
            int fx = left + 270;
            if (!s.villagers().isEmpty() && !Double.isInfinite(cover)) {
                // Days of food as a bar: a week fills it.
                g.fill(fx, y + 1, fx + COVER_W, y + 7, 0xFF303030);
                g.fill(fx, y + 1, fx + (int) Math.round(COVER_W * Math.min(1, cover / COVER_DAYS)), y + 7, cover < 1 ? RED : cover < 3 ? AMBER : GREEN);
                fx += COVER_W + 6;
            }
            g.drawString(font, food(s, snap.mealsPerDay()), fx, y, GREY);
            y += ROW;
            for (Alert alert : alerts(s, snap.mealsPerDay())) {
                links.draw(g, ui, alert.text(), left + 10, y, RED, page(id, alert.page()), null);
                y += ROW;
            }
            y += 4;
            if (y > a.bottom() - ROW) break;
        }

        // What's happened lately, newest first, as far as there's room.
        List<AdminSnapshotPayload.EventView> events = snap.colony().events();
        y += 6;
        if (events.isEmpty() || y > a.bottom() - 2 * ROW) return;
        g.drawString(font, Component.translatable("concord.screen.admin.recent"), left, y, WHITE);
        y += ROW;
        // The dates' column is as wide as the widest of them ("12 Early Autumn y1").
        int dateW = DATE_W;
        for (AdminSnapshotPayload.EventView e : events) dateW = Math.max(dateW, font.width(date(e.time(), false)) + 8);
        for (int i = events.size() - 1; i >= 0 && y <= a.bottom() - ROW + 2; i--) {
            AdminSnapshotPayload.EventView e = events.get(i);
            g.drawString(font, date(e.time(), false), left + 10, y, DIM);
            Page.text(g, font, text(e).getString(), left + 10 + dateW, y, a.w() - 10 - dateW, GREY);
            y += ROW;
        }
    }

    private static final int COVER_W = 50, COVER_DAYS = 7, DATE_W = 58;

    /** "Monday 9 March, year 1", or short: "9 Mar y1" (a season's name whole: "9 Early Spring y1"). */
    static Component date(long dayTime, boolean full) {
        net.minecraft.client.multiplayer.ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
        dev.concord.sim.Calendar.Date d = level == null ? dev.concord.sim.Calendar.of(dayTime) : dev.concord.compat.Seasons.date(level, dayTime);
        if (full) {
            return Component.translatable("concord.screen.admin.date", Component.translatable("concord.day." + d.weekday()), d.day(),
                    Component.translatable(dev.concord.compat.Seasons.monthKey(d.month())), d.year());
        }
        String month = Component.translatable(dev.concord.compat.Seasons.monthKey(d.month())).getString();
        return Component.translatable("concord.screen.admin.date_short", d.day(),
                dev.concord.compat.Seasons.present() ? month : month.substring(0, Math.min(3, month.length())), d.year());
    }

    /** An event in words: a tech's id becomes its name, the rest are names as they were. */
    private static Component text(AdminSnapshotPayload.EventView e) {
        Object[] args = e.kind().equals("researched") && !e.args().isEmpty()
                ? new Object[]{ResearchPage.techName(e.args().get(0))} : e.args().toArray();
        return Component.translatable("concord.event." + e.kind(), args);
    }

    @Override
    public boolean click(UiContext ui, Rect area, double x, double y, int button) {
        return button == 0 && links.click(ui, x, y);
    }
}
