package dev.concord.client.admin;

import dev.concord.client.ClientState;
import dev.concord.client.FarmScreen;
import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Popup;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.Tabs;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.AdminSnapshotPayload.VillagerView;
import dev.concord.network.AdminSnapshotPayload.WorkplaceView;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.JobActionPayload;
import dev.concord.sim.Loyalty;
import dev.concord.sim.Techs;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** A settlement's villagers as a table; the selected one's details on the right, in tabs: Summary, Work (with pin and assignment), Life. */
public final class PeoplePage implements Page {
    private static final int DETAIL = 180;
    /** Table | details: drag to resize. */
    private final dev.concord.client.ui.Split split = new dev.concord.client.ui.Split("admin:people", dev.concord.client.ui.Split.Keep.LEFT, DETAIL, 120, 150, 10).share(0.25);
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    /** With a purse column once the colony can strike coins. */
    private Table<VillagerView> table;
    private boolean purses;
    private final Links links = new Links();
    /** The selected villager's name on Summary: click to rename them. */
    private final dev.concord.client.ui.TitleEdit nameEdit = new dev.concord.client.ui.TitleEdit(140);
    private static final int SUMMARY = 0, WORK = 1, LIFE = 2;
    private final Tabs tabs = new Tabs("admin:villager", List.of(Component.translatable("concord.screen.admin.tab.summary"),
            Component.translatable("concord.screen.admin.tab.work"), Component.translatable("concord.screen.admin.tab.life")));

    public PeoplePage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
        purses = coined();
        table = table();
    }

    private boolean coined() {
        return settlement(data, id).map(s -> s.stats().currency().on()).orElse(false);
    }

    private Table<VillagerView> table() {
        Table<VillagerView> t = new Table<VillagerView>(VillagerView::id)
                .empty(Component.translatable("concord.screen.admin.no_villagers"))
                .column(new Table.Column<VillagerView>(Component.translatable("concord.screen.admin.col.name"), 0, VillagerView::name)
                        .sort(Comparator.comparing(VillagerView::name)))
                .column(Table.Column.<VillagerView>cells(Component.translatable("concord.screen.admin.col.mood"), 0,
                                v -> Cell.bars(moodBars(v.loyalty()), 5, bandColour(v.loyalty())))
                        .sort(Comparator.comparingDouble(VillagerView::loyalty)).centre()
                        .tip(v -> List.of(Component.translatable("concord.screen.admin.tip.mood", Math.round(v.loyalty()), band(v.loyalty())))))
                .column(new Table.Column<VillagerView>(Component.translatable("concord.screen.admin.col.job"), 0, this::job)
                        .colour(v -> v.body().job().isEmpty() ? AMBER : GREY).sort(Comparator.comparing(v -> job(v))))
                .column(new Table.Column<VillagerView>(Component.translatable("concord.screen.admin.col.status"), 0, PeoplePage::status)
                        .colour(PeoplePage::statusColour).sort(Comparator.comparing(PeoplePage::status)));
        if (purses) t.column(Table.Column.<VillagerView>cells(Component.translatable("concord.screen.admin.purse"), 50, v -> dev.concord.client.ui.Cell.after(
                        String.valueOf(v.factors().pay().purse()), coin(), v.factors().pay().purse() > 0 ? WHITE : GREY))
                .sort(Comparator.comparingInt(v -> v.factors().pay().purse())).right());
        return t.column(new Table.Column<VillagerView>(Component.empty(), 12, v -> v.body().pinned() ? "•" : "")
                        .colour(v -> GOLD).tip(v -> v.body().pinned() ? List.of(Component.translatable("concord.screen.admin.pinned")) : null))
                .onSelect(v -> {
                });
    }

    private static net.minecraft.world.item.ItemStack coin() {
        return dev.concord.client.ClientState.goodIcon(dev.concord.client.MarketScreen.COIN);
    }

    /** Opens the Summary tab for whoever's picked next (a villager clicked in the world). */
    public static void showSummary() {
        Tabs.open("admin:villager", SUMMARY);
    }

    /** What they're doing right now: at work their job's own word for it (harvesting, milling), else asleep, off duty and so on. */
    private static String status(VillagerView v) {
        String s = v.work().status();
        if (s.equals("working")) {
            if (v.work().farm().isPresent() && !v.work().farm().get().status().equals("off_duty")) {
                return Component.translatable("concord.farmer." + v.work().farm().get().status()).getString();
            }
            if (v.work().job().isPresent() && !v.work().job().get().status().endsWith("off_duty")) {
                return Component.translatable(v.work().job().get().status()).getString();
            }
        }
        return Component.translatable("concord.status." + s).getString();
    }

    private static int statusColour(VillagerView v) {
        return switch (v.work().status()) {
            case "stranded", "idle" -> AMBER;
            case "working" -> WHITE;
            default -> GREY;
        };
    }

    /** The settlement being drawn, for naming workplaces. */
    private SettlementView current;
    /** Where the selected villager's timetable is drawn (click for the picker), or null. */
    private Rect timetableLink;
    private UUID timetableOf;

    /** The kind of place they work: Farm, Desk, or none. */
    private String job(VillagerView v) {
        if (v.body().job().isEmpty()) return Component.translatable("concord.screen.admin.job_kind.none").getString();
        if (current != null) {
            for (WorkplaceView w : current.jobs()) {
                if (w.pos().equals(v.body().workplace())) return Component.translatable("concord.screen.admin.job_kind." + w.kind()).getString();
            }
        }
        return v.body().job();
    }

    /** The name of the week their job keeps, or "" without a job. */
    private String jobWeek(UUID villager) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return "";
        for (VillagerView v : s.villagers()) if (v.id().equals(villager)) for (WorkplaceView w : s.jobs()) {
            if (v.body().job().isEmpty() || !w.pos().equals(v.body().workplace())) continue;
            for (dev.concord.sim.Professions.Profession p : dev.concord.sim.Professions.ALL) {
                if (p.workplace().equals(w.kind())) return dev.concord.sim.Timetables.Week.JOBS + p.id();
            }
        }
        return "";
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
        return v == null ? "" : v.id() + v.body().job() + v.body().pinned() + tabs.open();
    }

    @Override
    public void init(UiContext ui, Rect a) {
        VillagerView v = selected();
        SettlementView s = settlement(data, id).orElse(null);
        if (v == null || s == null || tabs.open() != WORK) return;
        Rect d = split.right(a);
        int y = a.bottom() - 20;
        Button pin = ui.add(dev.concord.client.ui.FlatButton.of(Component.translatable(v.body().pinned() ? "concord.screen.admin.unpin" : "concord.screen.admin.pin"),
                b -> send(BlockPos.ZERO, v.id(), v.body().pinned() ? "unpin" : "pin")).bounds(d.x(), y, 70, 20).build());
        pin.active = !v.body().job().isEmpty();
        Button assign = ui.add(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.admin.assign"), b -> {
            List<WorkplaceView> jobs = s.jobs();
            List<Component> names = jobs.stream().map(w -> (Component) Component.literal(workplace(w) + "  " + Math.round(w.days() * 10) / 10.0 + "/" + w.allowed())).toList();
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
        if (purses != coined()) {
            Object was = table.selectedKey();
            purses = !purses;
            table = table();
            if (was != null) table.select(was);
        }
        table.setRows(s.villagers());
        table.render(g, ui, split.left(body));
        split.render(g, body, ui.mouseX(), ui.mouseY());
        VillagerView v = selected();
        Rect d = split.right(body);
        if (v == null) {
            if (!s.villagers().isEmpty()) Page.wrapped(g, ui.font(), Component.translatable("concord.screen.admin.pick_villager"), d.x(), d.y() + 2, d.w(), GREY);
            return;
        }
        Rect in = tabs.render(g, ui, d);
        switch (tabs.open()) {
            case WORK -> work(g, ui, v, in);
            case LIFE -> life(g, ui, v, in);
            default -> summary(g, ui, v, in);
        }
    }

    private void summary(GuiGraphics g, UiContext ui, VillagerView v, Rect d) {
        var font = ui.font();
        int x = d.x(), y = d.y() + 2;
        nameEdit.render(g, font, Component.literal(v.name()), x, y, GOLD, ui.mouseX(), ui.mouseY());
        y += ROW;
        double l = v.loyalty();
        g.drawString(font, Component.translatable("concord.screen.admin.loyalty", Math.round(l), band(l)), x, y, bandColour(l));
        y += ROW + 4;
        y = factor(g, ui, x, y, "food", v.food(), Loyalty.FOOD);
        y = factor(g, ui, x, y, "housing", v.housing(), Loyalty.HOUSING);
        int payY = y;
        y = factor(g, ui, x, y, "finances", v.finances(), Loyalty.FINANCES);
        var pay = v.factors().pay();
        List<Component> payTip = new java.util.ArrayList<>();
        boolean unpaid = pay.going() <= 0 && pay.meals() <= 0 && pay.basket() <= 0;
        payTip.add(unpaid ? Component.translatable("concord.screen.admin.tip.pay_none")
                : Component.translatable("concord.screen.admin.tip.pay_recent", Math.round(pay.recent() * 100)));
        payTip.add(Component.translatable("concord.screen.admin.tip.savings", fmt(pay.holdings().savings())));
        if (!unpaid) {
            payTip.add(Component.translatable("concord.screen.admin.tip.pay_going", fmt2(pay.going())).withColor(GREY));
            payTip.add(Component.translatable("concord.screen.admin.tip.pay_got", fmt2(pay.meals() + pay.basket()),
                    fmt2(pay.meals()), fmt2(pay.basket())).withColor(GREY));
        }
        ui.tooltipIf(new Rect(x, payY - 1, 160, 10), payTip);
        int workY = y;
        y = factor(g, ui, x, y, "work", v.output().work(), Loyalty.WORK);
        List<Component> workTip = new java.util.ArrayList<>();
        var strain = v.output().strain();
        if (strain.days() > 0) workTip.add(Component.translatable("concord.screen.admin.tip.strain", strain.days()).withColor(AMBER));
        if (strain.night() > 0) workTip.add(Component.translatable("concord.screen.admin.tip.night_work",
                Math.round(strain.night() * 100)).withColor(AMBER));
        ui.tooltipIf(new Rect(x, workY - 1, 160, 10), workTip);
        y = factor(g, ui, x, y, "water", v.water(), Loyalty.WATER);
        y += 4;
        y = productivity(g, ui, x, y, v);
        if (purses || pay.purse() > 0) {
            g.drawString(font, Component.translatable("concord.screen.admin.purse"), x, y, WHITE);
            String coins = String.valueOf(pay.purse());
            g.drawString(font, coins, x + 70, y, WHITE);
            dev.concord.client.ui.Icon.draw(g, coin(), x + 72 + font.width(coins), y - 1, dev.concord.client.ui.Icon.SIZE);
            y += ROW;
            g.drawString(font, Component.translatable("concord.screen.admin.pantry"), x, y, WHITE);
            g.drawString(font, Component.translatable("concord.screen.admin.pantry.days", fmt(pay.pantry())), x + 70, y, pay.pantry() > 0 ? WHITE : GREY);
            y += ROW + 4;
        }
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
        g.drawString(font, Component.translatable(v.body().embodied() ? "concord.screen.admin.embodied" : "concord.screen.admin.simulated"), x, y, GREY);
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

    /** Their job and what they're doing there, their skills, today's work, and their timetable. */
    private void work(GuiGraphics g, UiContext ui, VillagerView v, Rect d) {
        var font = ui.font();
        int x = d.x(), y = d.y() + 2;
        if (v.body().job().isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.admin.unemployed"), x, y, AMBER);
        } else {
            // Cut to the panel's width; hover for the whole of it.
            Component whole = Component.translatable("concord.screen.admin.job", v.body().job());
            Component shown = whole;
            if (font.width(whole) > d.w() - 4) {
                String cut = font.plainSubstrByWidth(whole.getString(), Math.max(0, d.w() - 4 - font.width("…"))) + "…";
                shown = Component.literal(cut);
                ui.tooltipIf(new Rect(x, y - 1, d.w() - 4, 10), List.of(whole));
            }
            links.draw(g, ui, shown, x, y, LINK, page(id, "jobs"), String.valueOf(v.body().workplace().asLong()));
        }
        y += ROW;
        if (v.work().farm().isPresent()) {
            FarmViewPayload.Worker w = v.work().farm().get();
            g.drawString(font, Component.translatable("concord.farmer." + w.status()), x, y, FarmScreen.statusColour(w));
            y += ROW + 4;
            Component fields = Component.literal(FarmScreen.patch(w));
            if (w.patch().plots().isEmpty()) g.drawString(font, fields, x, y, AMBER);
            else links.act(g, ui, fields, x, y, LINK, () -> ClientState.highlight(w.patch().plots(), false));
            ui.tooltipIf(new Rect(x, y - 1, font.width(fields), 10), FarmScreen.patchTip(w));
            y += ROW;
            Component load = Component.translatable("concord.screen.admin.load", Math.round(w.load()), Math.round(w.capacity()));
            g.drawString(font, load, x, y, w.load() > w.capacity() + 0.5 ? AMBER : GREY);
            ui.tooltipIf(new Rect(x, y - 1, font.width(load), 10), List.of(FarmScreen.carryTip(w.carry())));
            y += ROW;
            List<Component> carrying = FarmScreen.carryingTip(w);
            if (carrying != null) {
                g.drawString(font, carrying.get(0).copy().withColor(GREY), x, y, GREY);
                ui.tooltipIf(new Rect(x, y - 1, font.width(carrying.get(0)), 10), carrying.subList(1, carrying.size()));
                y += ROW;
            }
        }
        if (v.work().job().isPresent()) {
            dev.concord.network.StaffView.Worker w = v.work().job().get();
            g.drawString(font, Component.translatable(w.status()), x, y,
                    dev.concord.client.WorkerStatus.colour(w.status()));
            y += ROW;
            List<Component> carrying = FarmScreen.carryingTip(w.hands());
            if (carrying != null) {
                g.drawString(font, carrying.get(0).copy().withColor(GREY), x, y, GREY);
                ui.tooltipIf(new Rect(x, y - 1, font.width(carrying.get(0)), 10), carrying.subList(1, carrying.size()));
                y += ROW;
            }
        }
        if (v.work().walk().isPresent()) {
            y = walking(g, ui, x, y, v.id(), v.work().walk().get());
        }
        y += 4;
        // Only what they've any skill in: every work there is would run long.
        for (AdminSnapshotPayload.Skill skill : v.work().worked()) y = skill(g, ui, x, y, skill.work(), skill.ticks());
        if (!v.work().worked().isEmpty()) y += 4;
        AdminSnapshotPayload.Output o = v.output();
        g.drawString(font, Component.translatable("concord.screen.admin.today", fmt(o.hoursToday()), fmt(o.fatigue())), x, y, GREY);
        y += ROW + 4;
        AdminSnapshotPayload.TimetablesView tt = data.get().timetables();
        AdminSnapshotPayload.TimetableView t = tt.of(v.id());
        String name = TimetablesPage.name(t.name()).getString();
        g.drawString(font, Component.translatable("concord.screen.admin.timetable"), x, y, WHITE);
        if (tt.unlocked()) {
            String shown = name + " ▾";
            g.drawString(font, shown, x + 70, y, LINK);
            timetableLink = new Rect(x + 70, y - 1, font.width(shown), 10);
            timetableOf = v.id();
        } else {
            g.drawString(font, name, x + 70, y, GREY);
        }
        y += ROW + 6;
        TimetablesPage.strip(g, ui, tt, t.day(tt.today()), x, y, Math.max(1, Math.min(8, d.w() / 24)), true, true, true);
    }

    /** "Walking  1.4 h a day" (amber when it takes over a tenth of the shift): hover for the legs, click to see them walked in the world. */
    private int walking(GuiGraphics g, UiContext ui, int x, int y, UUID villager, AdminSnapshotPayload.WalkView w) {
        var font = ui.font();
        Component value = Component.translatable("concord.screen.admin.walking_day", fmt((w.inWork() + w.outside()) / 1000.0));
        g.drawString(font, Component.translatable("concord.screen.admin.walking"), x, y, WHITE);
        boolean heavy = w.shift() > 0 && w.inWork() > 0.1 * w.shift();
        links.act(g, ui, value, x + 70, y, heavy ? AMBER : LINK,
                () -> ClientState.showWalk(java.util.Optional.of(villager), BlockPos.ZERO, BlockPos.ZERO));
        List<Component> tip = new ArrayList<>();
        tip.add(Component.translatable("concord.screen.admin.tip.walk_split", fmt(w.inWork() / 1000.0), fmt(w.outside() / 1000.0)).withColor(GOLD));
        String[] keys = {"home_hall", "hall_work"};
        for (int i = 0; i < 2; i++) {
            double b = w.legs().get(i);
            if (b > 0) tip.add(Component.translatable("concord.screen.admin.tip.walk_" + keys[i], Math.round(b)));
        }
        double toHall = w.legs().get(2);
        if (toHall > 0) {
            tip.add(Component.translatable("concord.screen.admin.tip.walk_meal", Math.round(2 * toHall)).withColor(w.overrun() > 0 ? AMBER : WHITE));
        }
        double stock = w.legs().get(3);
        if (stock > 0) tip.add(Component.translatable("concord.screen.admin.tip.walk_haul", Math.round(stock)));
        tip.add(Component.translatable("concord.screen.admin.tip.walk_noise", String.format(java.util.Locale.ROOT, "%.2f", w.multiplier()),
                String.format(java.util.Locale.ROOT, "%.2f", w.mean()), String.format(java.util.Locale.ROOT, "%.2f", w.sd())).withColor(GREY));
        ui.tooltipIf(new Rect(x + 70, y - 1, font.width(value), 10), tip);
        return y + ROW;
    }

    /** "Farmer  novice", and progress to the next level while there is one. */
    private static int skill(GuiGraphics g, UiContext ui, int x, int y, String profession, long worked) {
        var font = ui.font();
        Techs.Skill level = Techs.skill(worked);
        // A machine's own work is named for the machine.
        net.minecraft.resources.ResourceLocation machine = dev.concord.sim.Works.machines(profession) ? net.minecraft.resources.ResourceLocation.tryParse(profession) : null;
        Component name = machine == null ? Component.translatable("concord.work." + profession)
                : net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(machine).getName();
        ui.text(g, name, x, y, 66, WHITE);
        g.drawString(font, Component.translatable("concord.skill." + level.name().toLowerCase(java.util.Locale.ROOT)), x + 70, y, GREY);
        if (level == Techs.Skill.NOVICE) {
            int bx = x + 112, bw = 40;
            double share = Math.min(1, worked / (double) Techs.APPRENTICE_TICKS);
            g.fill(bx, y + 2, bx + bw, y + 6, 0xFF3A3A3A);
            g.fill(bx, y + 2, bx + (int) Math.round(bw * share), y + 6, LINK);
            ui.tooltipIf(new Rect(bx, y - 1, bw, 10), List.of(Component.translatable("concord.screen.admin.tip.to_apprentice",
                    fmt(worked / 24000.0), fmt(Techs.APPRENTICE_TICKS / 24000.0))));
        }
        return y + ROW;
    }

    /** Traits, births, family, bed and time here. */
    private void life(GuiGraphics g, UiContext ui, VillagerView v, Rect d) {
        var font = ui.font();
        int x = d.x(), y = d.y() + 2;
        AdminSnapshotPayload.Who who = v.who();
        Component traits = Component.translatable("concord.screen.admin.traits", Math.round(who.foresight() * 100),
                Math.round(who.optimism() * 100));
        g.drawString(font, traits, x, y, GREY);
        ui.tooltipIf(new Rect(x, y - 1, font.width(traits), 10), List.of(Component.translatable("concord.screen.admin.tip.foresight"),
                Component.translatable("concord.screen.admin.tip.optimism")));
        y += ROW + 4;
        if (who.expecting()) {
            g.drawString(font, Component.translatable("concord.screen.admin.due", SummaryPage.dueDays(v)), x, y, GREEN);
            y += ROW + 4;
        } else if (who.resting()) {
            String days = fmt(who.restIn() / 24000.0);
            g.drawString(font, Component.translatable(who.kin().maturing() ? "concord.screen.admin.coming_of_age" : "concord.screen.admin.resting", days),
                    x, y, GREY);
            y += ROW + 4;
        }
        AdminSnapshotPayload.Kin kin = who.kin();
        if (kin.lifespan() > 0) {
            g.drawString(font, Component.translatable("concord.screen.admin.age"), x, y, WHITE);
            String age = Component.translatable("concord.screen.admin.days", fmt(kin.age() / 24000.0)).getString();
            boolean old = kin.lifespan() - kin.age() < 3 * 24000L; // their last few days
            g.drawString(font, age, x + 70, y, old ? AMBER : GREY);
            ui.tooltipIf(new Rect(x + 70, y - 1, font.width(age), 10),
                    List.of(Component.translatable("concord.screen.admin.tip.lifespan", Math.round(kin.lifespan() / 24000.0))));
            y += ROW;
        }
        if (!kin.parents().isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.admin.parents"), x, y, WHITE);
            List<UUID> ids = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (AdminSnapshotPayload.Parent p : kin.parents()) {
                ids.add(p.id());
                names.add(p.name());
            }
            y = people(g, ui, x, y, d, ids, names);
        }
        if (!kin.children().isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.admin.children"), x, y, WHITE);
            List<UUID> ids = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (UUID c : kin.children()) {
                String n = nameOf(c);
                if (n == null) continue;
                ids.add(c);
                names.add(n);
            }
            y = people(g, ui, x, y, d, ids, names);
        }
        y += 4;
        AdminSnapshotPayload.Home home = v.factors().home();
        g.drawString(font, Component.translatable("concord.screen.admin.bed"), x, y, WHITE);
        if (!home.has()) {
            g.drawString(font, Component.translatable("concord.screen.admin.bed.none"), x + 70, y, RED);
        } else {
            boolean house = home.house();
            Component bed = Component.translatable(house ? "concord.screen.admin.bed.house" : "concord.screen.admin.bed.makeshift");
            links.act(g, ui, bed, x + 70, y, house ? LINK : AMBER, () -> ClientState.highlight(List.of(home.bed()), false));
            BlockPos b = home.bed();
            ui.tooltipIf(new Rect(x + 70, y - 1, font.width(bed), 10), List.of(Component.literal(b.getX() + " " + b.getY() + " " + b.getZ())));
        }
        y += ROW;
        g.drawString(font, Component.translatable("concord.screen.admin.tenure", v.tenureTicks() / 24000), x, y, GREY);
    }

    /** Names after a label, comma-separated and wrapping at the panel's edge, each a link while they're alive. The next row's y. */
    private int people(GuiGraphics g, UiContext ui, int x, int y, Rect d, List<UUID> ids, List<String> names) {
        var font = ui.font();
        int cx = x + 70;
        for (int i = 0; i < ids.size(); i++) {
            String text = names.get(i) + (i < ids.size() - 1 ? "," : "");
            if (cx > x + 70 && cx + font.width(text) > d.right()) {
                cx = x + 70;
                y += 10;
            }
            person(g, ui, cx, y, ids.get(i), text);
            cx += font.width(text + " ");
        }
        return y + ROW;
    }

    /** A villager's name: a link to them while they're alive, grey otherwise. */
    private void person(GuiGraphics g, UiContext ui, int x, int y, UUID who, String name) {
        UUID where = settlementOf(who);
        if (where == null) g.drawString(ui.font(), name, x, y, GREY);
        else links.draw(g, ui, Component.literal(name), x, y, LINK, page(where, "people"), who.toString());
    }

    private UUID settlementOf(UUID villager) {
        for (SettlementView s : data.get().settlements()) {
            for (VillagerView v : s.villagers()) if (v.id().equals(villager)) return s.summary().id();
        }
        return null;
    }

    private String nameOf(UUID villager) {
        for (SettlementView s : data.get().settlements()) {
            for (VillagerView v : s.villagers()) if (v.id().equals(villager)) return v.name();
        }
        return null;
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
        VillagerView chosen = selected();
        if (button == 0 && chosen != null && tabs.open() == SUMMARY && nameEdit.click(ui.font(), x, y, chosen.name(),
                Component.literal(chosen.name()), dev.concord.client.ClientState.NAME_MAX, n -> {
                    if (!n.isEmpty()) PacketDistributor.sendToServer(dev.concord.network.RenamePayload.villager(chosen.id(), n));
                })) return true;
        if (links.click(ui, x, y)) return true;
        if (selected() != null && tabs.click(ui, split.right(a.below(ROW + 6, 0)), x, y)) {
            ui.rebuild();
            return true;
        }
        if (timetableLink != null && timetableLink.contains(x, y)) {
            AdminSnapshotPayload.TimetablesView tt = data.get().timetables();
            List<String> names = new java.util.ArrayList<>();
            // Theirs by default: their job's hours, or everyone's without a job.
            names.add(tt.jobs().stream().map(AdminSnapshotPayload.TimetableView::name).filter(n -> n.equals(jobWeek(timetableOf))).findFirst().orElse(""));
            tt.list().forEach(t -> names.add(t.name()));
            List<Component> labels = names.stream().map(TimetablesPage::name).toList();
            UUID villager = timetableOf;
            ui.popup(new Popup(timetableLink.x(), timetableLink.bottom() + 2, labels, names.indexOf(tt.of(villager).name()),
                    i -> PacketDistributor.sendToServer(new dev.concord.network.TimetableActionPayload(i == 0 ? "" : names.get(i), "assign", 0, 0, "", villager))));
            return true;
        }
        Rect body = a.below(ROW + 6, 0);
        if (button == 0 && split.press(body, x, y)) {
            if (!split.dragging()) ui.rebuild();
            return true;
        }
        if (button == 1) { // right-click a name: the menu closes and their body glows for a while
            VillagerView v = table.rowAt(split.left(body), x, y);
            if (v == null) return false;
            if (v.body().embodied()) {
                ClientState.locate(v.id());
            }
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
