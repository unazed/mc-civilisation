package dev.concord.client;

import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.AdminSnapshotPayload.VillagerView;
import dev.concord.network.SetPolicyPayload;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Policies;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Locale;

/**
 * The administration menu. Tabs: Overview (every settlement at a glance, with alerts),
 * Settlement (one settlement's numbers and its villagers), Policies (one settlement's rules),
 * and Map (opens the claim map).
 */
public class AdminScreen extends Screen {
    private enum Tab { OVERVIEW, SETTLEMENT, POLICIES, RESEARCH }
    /** Height of one available tech's block on the research tab. */
    private static final int TECH_ROW = 38;

    private static final int MAX_WIDTH = 460;
    /** The settlement tab's left column (numbers and villager list); details sit right of the divider. */
    private static final int COLUMN = 200;
    private static final int ROW = 12;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060, GREEN = 0xFF80E080;
    /** How long the "apply to all" button waits for its confirming second click. */
    private static final long CONFIRM_MS = 4000;

    private AdminSnapshotPayload snapshot;
    private Tab tab = Tab.OVERVIEW;
    private int selected;
    private int villager = -1;
    /** Settlement tab: the villager list instead of the summary. */
    private boolean villagersPage;
    /** Where settlement-tab content starts, under the picker and the page buttons. */
    private static final int CONTENT_TOP = 94;
    private long confirmUntil;

    public AdminScreen(AdminSnapshotPayload snapshot) {
        super(Component.translatable("concord.screen.admin.title"));
        this.snapshot = snapshot;
    }

    /** New data from the server: keep the tab and selection; rebuild the widgets only if they'd change. */
    public void update(AdminSnapshotPayload snapshot) {
        boolean same = widgetKey(snapshot).equals(widgetKey(this.snapshot));
        this.snapshot = snapshot;
        if (!same) rebuildWidgets();
    }

    /** Everything the buttons depend on: settlements (names, capital, villager counts, policies) and research. */
    private static String widgetKey(AdminSnapshotPayload s) {
        StringBuilder b = new StringBuilder();
        for (SettlementView v : s.settlements()) {
            b.append(v.summary().id()).append(v.summary().capital()).append(v.villagers().size()).append(v.policies()).append(';');
        }
        for (AdminSnapshotPayload.TechView t : s.research().techs()) {
            b.append(t.id()).append(t.state()).append(t.progress().share()).append(t.samples().use()).append(t.samples().taken()).append(';');
        }
        return b.toString();
    }

    private int ticks;
    /** The tooltip to draw this frame, if the mouse is over something that has one. */
    private List<Component> tip;
    private int mx, my;

    @Override
    public void removed() {
        ClientState.closed("admin", net.minecraft.core.BlockPos.ZERO);
    }

    private void tipIf(int x, int y, int w, List<Component> lines) {
        if (mx >= x && mx < x + w && my >= y - 1 && my < y + 9) tip = lines;
    }

    private int panelWidth() {
        return Math.min(MAX_WIDTH, width - 24);
    }

    private int left() {
        return width / 2 - panelWidth() / 2;
    }

    private SettlementView current() {
        List<SettlementView> list = snapshot.settlements();
        if (list.isEmpty()) return null;
        selected = Math.floorMod(selected, list.size());
        return list.get(selected);
    }

    @Override
    protected void init() {
        int left = left();
        int tw = (panelWidth() - 16) / 5;
        tabButton(Tab.OVERVIEW, "concord.screen.admin.tab.overview", left, tw);
        tabButton(Tab.SETTLEMENT, "concord.screen.admin.tab.settlement", left + (tw + 4), tw);
        tabButton(Tab.POLICIES, "concord.screen.admin.tab.policies", left + (tw + 4) * 2, tw);
        tabButton(Tab.RESEARCH, "concord.screen.admin.tab.research", left + (tw + 4) * 3, tw);
        addRenderableWidget(Button.builder(Component.translatable("concord.screen.admin.tab.map"), b -> {
            onClose();
            ConcordClient.openMap();
        }).bounds(left + (tw + 4) * 4, 10, tw, 20).build());

        int bw = 96, by = height - 28;
        addRenderableWidget(Button.builder(Component.translatable("concord.screen.admin.borders"), b -> {
            onClose();
            ConcordClient.toggleBorders();
        }).bounds(width / 2 - bw - 4, by, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 + 4, by, bw, 20).build());

        if (tab == Tab.RESEARCH) {
            researchWidgets();
            return;
        }
        SettlementView s = current();
        if (s == null || tab == Tab.OVERVIEW) return;

        // Settlement picker.
        boolean several = snapshot.settlements().size() > 1;
        Button prevBtn = Button.builder(Component.literal("<"), b -> pick(-1)).bounds(left, 36, 20, 20).build();
        Button nextBtn = Button.builder(Component.literal(">"), b -> pick(1)).bounds(left + panelWidth() - 20, 36, 20, 20).build();
        prevBtn.active = several;
        nextBtn.active = several;
        addRenderableWidget(prevBtn);
        addRenderableWidget(nextBtn);

        if (tab == Tab.SETTLEMENT) {
            Button summary = Button.builder(Component.translatable("concord.screen.admin.page.summary"), b -> page(false))
                    .bounds(left, 66, 90, 18).build();
            Button people = Button.builder(Component.translatable("concord.screen.admin.page.villagers", s.villagers().size()), b -> page(true))
                    .bounds(left + 94, 66, 90, 18).build();
            summary.active = villagersPage;
            people.active = !villagersPage;
            addRenderableWidget(summary);
            addRenderableWidget(people);
            if (!villagersPage) {
                // Opens a screen that confirms and asks where the villagers go.
                Component label = Component.translatable(s.summary().capital() ? "concord.screen.admin.disband_colony" : "concord.screen.admin.disband");
                addRenderableWidget(Button.builder(label, b -> minecraft.setScreen(new DisbandScreen(this, snapshot, s)))
                        .bounds(left, height - 58, COLUMN, 20).build());
            }
        }

        if (tab == Tab.POLICIES) {
            int y = 66;
            for (Policies.Policy p : Policies.ALL) {
                String chosen = s.policy(p.id());
                addRenderableWidget(Button.builder(Component.translatable("concord.policy." + p.id() + "." + chosen), b -> {
                    int i = p.options().indexOf(chosen);
                    String next = p.options().get((i + 1) % p.options().size());
                    PacketDistributor.sendToServer(new SetPolicyPayload(s.summary().id(), p.id(), next, false));
                }).bounds(left + panelWidth() - 150, y, 150, 20).build());
                y += 44;
            }
            boolean confirming = System.currentTimeMillis() < confirmUntil;
            Component label = confirming
                    ? Component.translatable("concord.screen.admin.apply_all_confirm", snapshot.settlements().size()).withStyle(ChatFormatting.RED)
                    : Component.translatable("concord.screen.admin.apply_all");
            Button apply = Button.builder(label, b -> {
                if (System.currentTimeMillis() < confirmUntil) {
                    confirmUntil = 0;
                    PacketDistributor.sendToServer(new SetPolicyPayload(s.summary().id(), "", "", true));
                } else {
                    confirmUntil = System.currentTimeMillis() + CONFIRM_MS;
                    rebuildWidgets();
                }
            }).bounds(left, y + 4, panelWidth(), 20).build();
            apply.active = snapshot.settlements().size() > 1;
            addRenderableWidget(apply);
        }
    }

    private void tabButton(Tab t, String key, int x, int w) {
        Button b = Button.builder(Component.translatable(key), btn -> {
            tab = t;
            villager = -1;
            rebuildWidgets();
        }).bounds(x, 10, w, 20).build();
        b.active = tab != t;
        addRenderableWidget(b);
    }

    private void page(boolean villagers) {
        villagersPage = villagers;
        rebuildWidgets();
    }

    private void pick(int step) {
        selected += step;
        villager = -1;
        confirmUntil = 0;
        rebuildWidgets();
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("admin", net.minecraft.core.BlockPos.ZERO);
        // Let the confirm prompt lapse back to the normal button.
        long now = System.currentTimeMillis();
        if (confirmUntil != 0 && now >= confirmUntil) {
            confirmUntil = 0;
            rebuildWidgets();
        }
    }

    // ---- drawing ----

    /** The usual blurred world, plus a dark panel behind the content so text stays readable. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = left();
        g.fill(left - 10, 4, left + panelWidth() + 10, height - 4, 0xC0101010);
        g.renderOutline(left - 10, 4, panelWidth() + 20, height - 8, 0xFF3A3A3A);
        if (tab != Tab.OVERVIEW && tab != Tab.RESEARCH) {
            g.fill(left - 10, 61, left + panelWidth() + 10, 62, 0xFF3A3A3A); // under the settlement picker
        }
        if (tab == Tab.SETTLEMENT && current() != null && villagersPage) {
            g.fill(left + COLUMN + 6, CONTENT_TOP - 4, left + COLUMN + 7, height - 34, 0xFF3A3A3A); // column divider
        }
        g.fill(left - 10, height - 34, left + panelWidth() + 10, height - 33, 0xFF3A3A3A); // above the bottom buttons
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (!snapshot.hasColony()) {
            g.drawCenteredString(font, Component.translatable("concord.screen.admin.no_colony"), width / 2, 60, GREY);
            return;
        }
        tip = null;
        mx = mouseX;
        my = mouseY;
        switch (tab) {
            case OVERVIEW -> overview(g);
            case SETTLEMENT -> settlement(g, mouseX, mouseY);
            case POLICIES -> policies(g);
            case RESEARCH -> research(g);
        }
        if (tip != null) g.renderComponentTooltip(font, tip, mouseX, mouseY);
    }

    /** Where the day's research points come from. */
    private List<Component> rateTip() {
        AdminSnapshotPayload.ResearchView r = snapshot.research();
        List<Component> out = new java.util.ArrayList<>();
        out.add(Component.translatable("concord.screen.research.tip.base", fmt(r.base())));
        for (String sc : r.scholars()) {
            String[] p = sc.split("\\|");
            out.add(Component.translatable("concord.screen.research.tip.scholar", p[0],
                    Component.translatable("concord.skill." + p[1]), p[2]));
        }
        if (r.desks() > r.scholars().size()) {
            out.add(Component.translatable("concord.screen.research.tip.empty_desks", r.desks() - r.scholars().size()).withColor(GREY));
        }
        return out;
    }

    /** A tech's numbers: points, its share, what that comes to a day, and the samples boost. */
    private List<Component> techTip(AdminSnapshotPayload.TechView t) {
        AdminSnapshotPayload.Progress p = t.progress();
        List<Component> out = new java.util.ArrayList<>();
        out.add(Component.literal(techName(t.id())).withColor(GOLD));
        out.add(Component.translatable("concord.screen.research.tip.points", fmt(p.done()), fmt(p.cost())));
        out.add(Component.translatable("concord.screen.research.tip.daily", fmt(p.perDay()), p.share()));
        if (t.samples().taken()) out.add(Component.translatable("concord.screen.research.tip.boosted").withColor(GREEN));
        return out;
    }

    /** Real time left at the current rate (a Minecraft day is 20 minutes), or "" if it isn't moving. */
    private static String eta(AdminSnapshotPayload.Progress p) {
        if (p.perDay() <= 0) return "";
        double minutes = (p.cost() - p.done()) / p.perDay() * 20;
        if (minutes < 1) return "<1 min";
        if (minutes < 90) return "~" + Math.round(minutes) + " min";
        return "~" + fmt(minutes / 60) + " h";
    }

    /** One tech as a name, a bar, points and time left. */
    private void techBar(GuiGraphics g, AdminSnapshotPayload.TechView t, int x, int y, int w) {
        AdminSnapshotPayload.Progress p = t.progress();
        g.drawString(font, techName(t.id()), x, y, WHITE);
        int bx = x + 100, bw = Math.max(40, w - 100 - 130), fill = (int) Math.round(bw * Math.min(1, p.done() / p.cost()));
        g.fill(bx, y + 1, bx + bw, y + 8, 0xFF303030);
        g.fill(bx, y + 1, bx + fill, y + 8, 0xFF60A0E0);
        String pts = fmt(p.done()) + " / " + fmt(p.cost());
        g.drawString(font, pts, bx + bw + 6, y, GREY);
        String e = eta(p);
        g.drawString(font, e, x + w - font.width(e), y, GREY);
        tipIf(x, y, w, techTip(t));
    }

    // ---- research ----

    private List<AdminSnapshotPayload.TechView> techs(int state) {
        return snapshot.research().techs().stream().filter(t -> t.state() == state).toList();
    }

    /** Share -/+ and the samples toggle for each available tech. */
    private void researchWidgets() {
        int left = left(), y = 66;
        for (AdminSnapshotPayload.TechView t : techs(1)) {
            int right = left + panelWidth();
            addRenderableWidget(Button.builder(Component.literal("-"), b -> act(t.id(), "less"))
                    .bounds(right - 150, y + 12, 16, 16).build()).active = t.progress().share() > 0;
            addRenderableWidget(Button.builder(Component.literal("+"), b -> act(t.id(), "more"))
                    .bounds(right - 108, y + 12, 16, 16).build()).active = t.progress().share() < 10;
            Button samples = Button.builder(Component.translatable(t.samples().taken() ? "concord.screen.research.samples_taken"
                            : t.samples().use() ? "concord.screen.research.samples_on" : "concord.screen.research.samples_off"),
                    b -> act(t.id(), "samples")).bounds(right - 86, y + 12, 86, 16).build();
            samples.active = !t.samples().taken();
            addRenderableWidget(samples);
            y += TECH_ROW;
        }
    }

    private void act(String tech, String action) {
        PacketDistributor.sendToServer(new dev.concord.network.ResearchActionPayload(tech, action));
    }

    private static String techName(String id) {
        return Component.translatable("concord.tech." + id).getString();
    }

    private void research(GuiGraphics g) {
        AdminSnapshotPayload.ResearchView r = snapshot.research();
        int left = left(), w = panelWidth(), y = 40;
        Component rate = Component.translatable("concord.screen.research.rate", fmt(r.perDay()));
        g.drawString(font, rate, left, y, WHITE);
        tipIf(left, y, font.width(rate), rateTip());
        if (r.pool() > 0.05) {
            Component pool = Component.translatable("concord.screen.research.pool", fmt(r.pool()));
            g.drawString(font, pool, left + w - font.width(pool), y, 0xFFE0C060);
        }
        y = 66;
        List<AdminSnapshotPayload.TechView> open = techs(1);
        int shares = open.stream().mapToInt(t -> t.progress().share()).sum();
        if (open.isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.research.nothing_open"), left, y, GREY);
            y += ROW + 6;
        }
        for (AdminSnapshotPayload.TechView t : open) {
            AdminSnapshotPayload.Progress p = t.progress();
            g.drawString(font, techName(t.id()), left, y, GOLD);
            String pts = fmt(p.done()) + " / " + fmt(p.cost());
            g.drawString(font, pts, left + 150 - font.width(pts), y, GREY);
            // Progress bar, with time left at the end.
            String e = eta(p);
            int bx = left + 156, bw = w - 156 - (e.isEmpty() ? 0 : font.width(e) + 6), fill = (int) Math.round(bw * Math.min(1, p.done() / p.cost()));
            g.fill(bx, y + 1, bx + bw, y + 8, 0xFF303030);
            g.fill(bx, y + 1, bx + fill, y + 8, 0xFF60A0E0);
            g.drawString(font, e, left + w - font.width(e), y, GREY);
            tipIf(left, y, w, techTip(t));
            // Share and what it gets.
            int pct = shares == 0 ? 0 : Math.round(100f * p.share() / shares);
            g.drawString(font, Component.translatable("concord.screen.research.share", p.share(), pct), left, y + 16, WHITE);
            String share = String.valueOf(p.share());
            g.drawString(font, share, left + w - 121 - font.width(share) / 2, y + 16, WHITE);
            g.drawString(font, Component.translatable("concord.screen.research.samples", t.samples().text()), left + 8, y + 27,
                    t.samples().available() || t.samples().taken() ? GREY : 0xFFB07070);
            y += TECH_ROW;
        }
        y += 4;
        List<AdminSnapshotPayload.TechView> done = techs(0);
        if (!done.isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.research.done",
                    String.join(", ", done.stream().map(t -> techName(t.id())).toList())), left, y, GREEN);
            y += ROW;
        }
        for (AdminSnapshotPayload.TechView t : techs(2)) {
            List<String> needs = new java.util.ArrayList<>();
            for (String id : t.requires().split(",")) if (!id.isEmpty()) needs.add(techName(id));
            g.drawString(font, Component.translatable("concord.screen.research.locked", techName(t.id()), String.join(", ", needs)), left, y, 0xFF707070);
            y += ROW;
        }
    }

    private void overview(GuiGraphics g) {
        int left = left(), y = 40;
        g.drawString(font, Component.translatable("concord.screen.admin.colony", snapshot.colonyName()), left, y, GOLD);
        y += ROW + 6;
        // Research at a glance: the rate, then each tech getting points.
        AdminSnapshotPayload.ResearchView r = snapshot.research();
        Component rate = Component.translatable("concord.screen.admin.research_rate", fmt(r.perDay()));
        g.drawString(font, rate, left, y, WHITE);
        tipIf(left, y, font.width(rate), rateTip());
        y += ROW;
        List<AdminSnapshotPayload.TechView> open = techs(1).stream().filter(t -> t.progress().share() > 0).toList();
        if (techs(1).isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.research.nothing_open"), left + 10, y, GREY);
            y += ROW;
        } else if (open.isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.admin.research_idle", fmt(r.pool())), left + 10, y, 0xFFE0C060);
            y += ROW;
        }
        for (AdminSnapshotPayload.TechView t : open) {
            techBar(g, t, left + 10, y, panelWidth() - 10);
            y += ROW;
        }
        y += 8;
        for (SettlementView s : snapshot.settlements()) {
            String name = s.summary().name() + (s.summary().capital() ? " ★" : "");
            g.drawString(font, name, left, y, WHITE);
            g.drawString(font, Component.translatable("concord.screen.admin.population", s.villagers().size()), left + 120, y, GREY);
            if (!s.villagers().isEmpty()) {
                double loyalty = s.averageLoyalty();
                g.drawString(font, bandText(loyalty), left + 200, y, bandColour(loyalty));
            }
            g.drawString(font, foodText(s), left + 270, y, GREY);
            y += ROW;
            for (Component alert : alerts(s)) {
                g.drawString(font, alert, left + 10, y, RED);
                y += ROW;
            }
            y += 4;
            if (y > height - 50) break;
        }
    }

    private List<Component> alerts(SettlementView s) {
        java.util.ArrayList<Component> out = new java.util.ArrayList<>();
        if (!s.summary().enclosed()) out.add(Component.translatable("concord.screen.admin.broken"));
        if (!s.villagers().isEmpty()) {
            if (s.stockpiles() == 0) out.add(Component.translatable("concord.screen.admin.alert.no_stockpile"));
            else if (days(s) < 1) out.add(Component.translatable("concord.screen.admin.alert.food"));
            long stranded = s.villagers().stream().filter(v -> v.body().stranded()).count();
            if (stranded > 0) out.add(Component.translatable("concord.screen.admin.alert.stranded", stranded));
            if (s.beds().total() < s.villagers().size()) {
                out.add(Component.translatable("concord.screen.admin.alert.beds", s.villagers().size() - s.beds().total()));
            }
        }
        return out;
    }

    private double days(SettlementView s) {
        int n = s.villagers().size();
        return n == 0 ? Double.POSITIVE_INFINITY : s.food() / (n * (double) snapshot.mealsPerDay());
    }

    private Component foodText(SettlementView s) {
        double d = days(s);
        return Double.isInfinite(d)
                ? Component.translatable("concord.screen.admin.food_meals", fmt(s.food()))
                : Component.translatable("concord.screen.admin.food_days", fmt(d));
    }

    private void header(GuiGraphics g, SettlementView s) {
        String name = s.summary().name() + (s.summary().capital() ? " ★" : "");
        g.drawCenteredString(font, name, width / 2, 42, GOLD);
    }

    private void settlement(GuiGraphics g, int mouseX, int mouseY) {
        SettlementView s = current();
        if (s == null) return;
        header(g, s);
        if (villagersPage) {
            villagerList(g, s, mouseX, mouseY);
        } else {
            summary(g, s);
        }
    }

    /** Label on the left, value in a second column, one fact per row. */
    private void summary(GuiGraphics g, SettlementView s) {
        int left = left(), y = CONTENT_TOP, vx = left + 130;
        int n = s.villagers().size();
        y = row(g, left, vx, y, "population", Component.literal(String.valueOf(n)), WHITE);
        if (n > 0) {
            double l = s.averageLoyalty();
            y = row(g, left, vx, y, "loyalty", Component.literal(Math.round(l) + " (").append(bandText(l)).append(")"), bandColour(l));
        }
        y = row(g, left, vx, y, "food", foodText(s), WHITE);
        y += 6;
        int beds = s.beds().total();
        y = row(g, left, vx, y, "house_beds", Component.literal(String.valueOf(s.beds().proper())), WHITE);
        y = row(g, left, vx, y, "makeshift_beds", Component.literal(String.valueOf(s.beds().makeshift())), WHITE);
        Component bedsValue = Component.literal(beds + " / " + n);
        List<Component> bedTip = new java.util.ArrayList<>();
        for (VillagerView v : s.villagers()) {
            if (v.housing() <= 0) bedTip.add(Component.translatable("concord.screen.admin.tip.no_bed", v.name()).withColor(RED));
            else if (v.housing() < 1) bedTip.add(Component.translatable("concord.screen.admin.tip.makeshift", v.name()).withColor(0xFFE0C060));
        }
        if (!bedTip.isEmpty()) tipIf(vx, y, font.width(bedsValue), bedTip);
        y = row(g, left, vx, y, "beds_needed", bedsValue, beds < n ? RED : GREEN);
        if (s.beds().overcrowded() > 0) {
            y = row(g, left, vx, y, "overcrowded", Component.literal(String.valueOf(s.beds().overcrowded())), 0xFFE0C060);
        }
        y += 6;
        row(g, left, vx, y, "stockpiles", Component.literal(String.valueOf(s.stockpiles())), WHITE);
    }

    private int row(GuiGraphics g, int x, int vx, int y, String key, Component value, int colour) {
        g.drawString(font, Component.translatable("concord.screen.admin.row." + key), x, y, GREY);
        g.drawString(font, value, vx, y, colour);
        return y + ROW;
    }

    private void villagerList(GuiGraphics g, SettlementView s, int mouseX, int mouseY) {
        int left = left(), n = s.villagers().size();
        for (int i = 0; i < n; i++) {
            VillagerView v = s.villagers().get(i);
            int ry = CONTENT_TOP + i * ROW;
            if (ry > height - 48) break; // stop above the bottom buttons
            boolean hover = mouseX >= left && mouseX < left + COLUMN && mouseY >= ry - 1 && mouseY < ry + ROW - 1;
            if (i == villager || hover) g.fill(left - 2, ry - 2, left + COLUMN, ry + ROW - 2, i == villager ? 0x60FFFFFF : 0x30FFFFFF);
            g.drawString(font, v.name(), left, ry, WHITE);
            String score = String.valueOf(Math.round(v.loyalty()));
            g.drawString(font, score, left + COLUMN - 4 - font.width(score), ry, bandColour(v.loyalty()));
        }
        if (villager >= 0 && villager < n) {
            villagerDetail(g, s.villagers().get(villager), left + COLUMN + 16, CONTENT_TOP);
        } else if (n > 0) {
            g.drawString(font, Component.translatable("concord.screen.admin.pick_villager"), left + COLUMN + 16, CONTENT_TOP, GREY);
        } else {
            g.drawString(font, Component.translatable("concord.screen.admin.no_villagers"), left, CONTENT_TOP, GREY);
        }
    }

    private void villagerDetail(GuiGraphics g, VillagerView v, int x, int y) {
        g.drawString(font, v.name(), x, y, GOLD);
        y += ROW;
        double l = v.loyalty();
        g.drawString(font, Component.translatable("concord.screen.admin.loyalty", Math.round(l), bandText(l)), x, y, bandColour(l));
        y += ROW + 4;
        y = factor(g, x, y, "food", v.food(), Loyalty.FOOD);
        y = factor(g, x, y, "housing", v.housing(), Loyalty.HOUSING);
        y = factor(g, x, y, "work", v.body().work(), Loyalty.WORK);
        for (String pending : new String[]{"pay", "amenities"}) {
            g.drawString(font, Component.translatable("concord.screen.admin.factor." + pending), x, y, GREY);
            g.drawString(font, Component.translatable("concord.screen.admin.factor.pending"), x + 70, y, 0xFF707070);
            y += ROW;
        }
        y += 4;
        g.drawString(font, Component.translatable("concord.screen.admin.meals"), x, y, WHITE);
        // Recent meals as little bars, oldest on the left.
        int bx = x + 70;
        if (v.meals().isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.admin.no_meals"), bx, y, GREY);
        }
        for (double m : v.meals()) {
            int h = (int) Math.round(m * 8);
            g.fill(bx, y + 8 - h, bx + 5, y + 8, m >= 1 ? 0xFF80E080 : m > 0 ? 0xFFE0C060 : 0xFFFF6060);
            g.fill(bx, y + 8, bx + 5, y + 9, 0xFF606060);
            bx += 7;
        }
        y += ROW + 4;
        long days = v.tenureTicks() / 24000;
        g.drawString(font, Component.translatable("concord.screen.admin.tenure", days), x, y, GREY);
        y += ROW;
        g.drawString(font, Component.translatable(v.body().embodied() ? "concord.screen.admin.embodied" : "concord.screen.admin.simulated"), x, y, GREY);
        y += ROW;
        g.drawString(font, v.body().job().isEmpty() ? Component.translatable("concord.screen.admin.unemployed")
                : Component.translatable("concord.screen.admin.job", v.body().job()), x, y, v.body().job().isEmpty() ? 0xFFE0C060 : GREY);
        if (v.body().stranded()) {
            y += ROW + 4;
            BlockPos at = v.body().strandedAt();
            for (FormattedCharSequence line : font.split(Component.translatable("concord.screen.admin.stranded",
                    at.getX() + " " + at.getY() + " " + at.getZ(), Math.max(1, Math.round(v.body().strandedSeconds() / 60.0))), panelWidth() - COLUMN - 16)) {
                g.drawString(font, line, x, y, 0xFFE0C060);
                y += 10;
            }
        }
    }

    private int factor(GuiGraphics g, int x, int y, String key, double value, double weight) {
        g.drawString(font, Component.translatable("concord.screen.admin.factor." + key), x, y, WHITE);
        int col = value >= 1 ? GREEN : value > 0 ? 0xFFE0C060 : RED;
        g.drawString(font, Math.round(value * 100) + "%", x + 70, y, col);
        g.drawString(font, "+" + fmt(value * weight) + " / " + fmt(weight), x + 110, y, GREY);
        return y + ROW;
    }

    private void policies(GuiGraphics g) {
        SettlementView s = current();
        if (s == null) return;
        header(g, s);
        int left = left(), y = 66;
        for (Policies.Policy p : Policies.ALL) {
            String chosen = s.policy(p.id());
            g.drawString(font, Component.translatable("concord.policy." + p.id()), left, y + 6, WHITE);
            List<FormattedCharSequence> desc = font.split(
                    Component.translatable("concord.policy." + p.id() + "." + chosen + ".desc"), panelWidth());
            int dy = y + 24;
            for (FormattedCharSequence line : desc) {
                g.drawString(font, line, left, dy, GREY);
                dy += 10;
            }
            y += 44;
        }
        g.drawString(font, Component.translatable("concord.screen.admin.policies_note"), left, y + 30, GREY);
    }

    private static Component bandText(double loyalty) {
        return Component.translatable("concord.loyalty." + Loyalty.band(loyalty).name().toLowerCase(Locale.ROOT));
    }

    private static int bandColour(double loyalty) {
        return switch (Loyalty.band(loyalty)) {
            case THRIVING -> 0xFF60E0E0;
            case CONTENT -> GREEN;
            case UNSETTLED -> 0xFFE0C060;
            case RESTLESS -> RED;
        };
    }

    private static String fmt(double v) {
        return v >= 10 || v == Math.floor(v) ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        SettlementView s = current();
        if (tab != Tab.SETTLEMENT || !villagersPage || s == null || button != 0) return false;
        int left = left();
        int listTop = CONTENT_TOP;
        if (mouseX >= left && mouseX < left + COLUMN && mouseY >= listTop - 1) {
            int i = (int) ((mouseY - listTop + 1) / ROW);
            if (i < s.villagers().size()) {
                villager = i == villager ? -1 : i;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
