package dev.concord.client.admin;

import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.Progress;
import dev.concord.network.AdminSnapshotPayload.ResearchView;
import dev.concord.network.AdminSnapshotPayload.TechView;
import dev.concord.network.ResearchActionPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** The colony's research: each open tech with its share and samples, then what's done and what's locked. */
public final class ResearchPage implements Page {
    private static final int TECH_ROW = 38;
    private final Supplier<AdminSnapshotPayload> data;

    public ResearchPage(Supplier<AdminSnapshotPayload> data) {
        this.data = data;
    }

    static List<TechView> techs(AdminSnapshotPayload s, int state) {
        return s.research().techs().stream().filter(t -> t.state() == state).toList();
    }

    static String techName(String id) {
        return Component.translatable("concord.tech." + id).getString();
    }

    /** Where the day's research points come from. */
    static List<Component> rateTip(ResearchView r) {
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable("concord.screen.research.tip.base", fmt(r.base())));
        for (String sc : r.scholars()) {
            String[] p = sc.split("\\|");
            double prod = p.length > 3 ? Double.parseDouble(p[3]) : 1;
            out.add(Math.abs(prod - 1) < 0.005
                    ? Component.translatable("concord.screen.research.tip.scholar", p[0], Component.translatable("concord.skill." + p[1]), p[2])
                    : Component.translatable("concord.screen.research.tip.scholar_productivity", p[0],
                    Component.translatable("concord.skill." + p[1]), p[2], String.format(java.util.Locale.ROOT, "%.2f", prod)));
        }
        if (r.desks() > r.scholars().size()) {
            out.add(Component.translatable("concord.screen.research.tip.empty_desks", r.desks() - r.scholars().size()).withColor(GREY));
        }
        return out;
    }

    static List<Component> techTip(TechView t) {
        Progress p = t.progress();
        List<Component> out = new ArrayList<>();
        out.add(Component.literal(techName(t.id())).withColor(GOLD));
        out.add(Component.translatable("concord.screen.research.tip.points", fmt(p.done()), fmt(p.cost())));
        out.add(Component.translatable("concord.screen.research.tip.daily", fmt(p.perDay()), p.share()));
        if (t.samples().taken()) out.add(Component.translatable("concord.screen.research.tip.boosted").withColor(GREEN));
        return out;
    }

    /** Real time left at the current rate (a Minecraft day is 20 minutes), or "" if it isn't moving. */
    static String eta(Progress p) {
        if (p.perDay() <= 0) return "";
        double minutes = (p.cost() - p.done()) / p.perDay() * 20;
        if (minutes < 1) return "<1 min";
        if (minutes < 90) return "~" + Math.round(minutes) + " min";
        return "~" + fmt(minutes / 60) + " h";
    }

    /** A progress bar from x to x + w, with the time left right-aligned after it. */
    static void bar(GuiGraphics g, UiContext ui, Progress p, int x, int y, int w) {
        String e = eta(p);
        int bw = w - (e.isEmpty() ? 0 : ui.font().width(e) + 6);
        int fill = (int) Math.round(bw * Math.min(1, p.done() / p.cost()));
        g.fill(x, y + 1, x + bw, y + 8, 0xFF303030);
        g.fill(x, y + 1, x + fill, y + 8, 0xFF60A0E0);
        g.drawString(ui.font(), e, x + w - ui.font().width(e), y, GREY);
    }

    @Override
    public String widgetKey() {
        StringBuilder b = new StringBuilder();
        for (TechView t : data.get().research().techs()) {
            b.append(t.id()).append(t.state()).append(t.progress().share()).append(t.samples().use()).append(t.samples().taken()).append(';');
        }
        return b.toString();
    }

    @Override
    public void init(UiContext ui, Rect a) {
        int y = a.y() + 26;
        for (TechView t : techs(data.get(), 1)) {
            int right = a.right();
            ui.add(dev.concord.client.ui.FlatButton.of(Component.literal("-"), b -> act(t.id(), "less")).bounds(right - 150, y + 12, 16, 16).build())
                    .active = t.progress().share() > 0;
            ui.add(dev.concord.client.ui.FlatButton.of(Component.literal("+"), b -> act(t.id(), "more")).bounds(right - 108, y + 12, 16, 16).build())
                    .active = t.progress().share() < 10;
            Button samples = ui.add(dev.concord.client.ui.FlatButton.of(Component.translatable(t.samples().taken() ? "concord.screen.research.samples_taken"
                            : t.samples().use() ? "concord.screen.research.samples_on" : "concord.screen.research.samples_off"),
                    b -> act(t.id(), "samples")).bounds(right - 86, y + 12, 86, 16).build());
            samples.active = !t.samples().taken();
            y += TECH_ROW;
        }
    }

    private static void act(String tech, String action) {
        PacketDistributor.sendToServer(new ResearchActionPayload(tech, action));
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        var font = ui.font();
        ResearchView r = data.get().research();
        int left = a.x(), w = a.w(), y = a.y();
        Component rate = Component.translatable("concord.screen.research.rate", fmt(r.perDay()));
        g.drawString(font, rate, left, y, WHITE);
        ui.tooltipIf(new Rect(left, y - 1, font.width(rate), 10), rateTip(r));
        if (r.pool() > 0.05) {
            Component pool = Component.translatable("concord.screen.research.pool", fmt(r.pool()));
            g.drawString(font, pool, left + w - font.width(pool), y, AMBER);
        }
        y += 26;
        List<TechView> open = techs(data.get(), 1);
        int shares = open.stream().mapToInt(t -> t.progress().share()).sum();
        if (open.isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.research.nothing_open"), left, y, GREY);
            y += ROW + 6;
        }
        for (TechView t : open) {
            Progress p = t.progress();
            g.drawString(font, techName(t.id()), left, y, GOLD);
            String pts = fmt(p.done()) + " / " + fmt(p.cost());
            g.drawString(font, pts, left + 150 - font.width(pts), y, GREY);
            bar(g, ui, p, left + 156, y, w - 156);
            ui.tooltipIf(new Rect(left, y - 1, w, 10), techTip(t));
            int pct = shares == 0 ? 0 : Math.round(100f * p.share() / shares);
            g.drawString(font, Component.translatable("concord.screen.research.share", p.share(), pct), left, y + 16, WHITE);
            String share = String.valueOf(p.share());
            g.drawString(font, share, left + w - 121 - font.width(share) / 2, y + 16, WHITE);
            g.drawString(font, Component.translatable("concord.screen.research.samples", t.samples().text()), left + 8, y + 27,
                    t.samples().available() || t.samples().taken() ? GREY : 0xFFB07070);
            y += TECH_ROW;
        }
        y += 4;
        List<TechView> done = techs(data.get(), 0);
        if (!done.isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.research.done",
                    String.join(", ", done.stream().map(t -> techName(t.id())).toList())), left, y, GREEN);
            y += ROW;
        }
        for (TechView t : techs(data.get(), 2)) {
            List<String> needs = new ArrayList<>();
            for (String id : t.requires().split(",")) if (!id.isEmpty()) needs.add(techName(id));
            g.drawString(font, Component.translatable("concord.screen.research.locked", techName(t.id()), String.join(", ", needs)), left, y, DIM);
            y += ROW;
        }
    }
}
