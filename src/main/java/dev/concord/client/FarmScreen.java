package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.Tree;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.FarmViewPayload.Crop;
import dev.concord.network.FarmViewPayload.Field;
import dev.concord.sim.Timetables;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * A farm: its crop mix (target per crop as a stepper), its farmers (skill, patch, load against
 * capacity, what they're doing), how it shares out each good it grows once Logistics is
 * researched (a list of rules in order: where to, and how much), then its fields, folded by default (each a summary; unfolded,
 * its crops: how many are ripe and when the rest will be). Click a farmer or a field to outline
 * it in the world (a field's unreachable plots in red, if any). Scrolls; refreshes every second.
 */
public class FarmScreen extends KitScreen {
    private static final int WIDTH = 360, TOP = 28, HEADING = 14, GAP = 8;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070, RED = 0xFFFF6060,
            GREEN = 0xFF80E080, YELLOW = 0xFFE0C060;
    private static final String SELF = dev.concord.sim.logistics.Distribution.SELF;
    private static final List<String> KINDS = List.of("MAX", "REST", "AMOUNT", "SHARE");

    private FarmViewPayload view;
    private Button show;
    private int scroll;
    private int ticks;
    private final Folds folds = Folds.closed();
    /** The crop mix and workers sections, folded until opened. */
    private final Folds sections = Folds.closed();
    /** The farm's name in the title: click to rename it. */
    private final dev.concord.client.ui.TitleEdit nameEdit = new dev.concord.client.ui.TitleEdit(140);

    private final Table<FarmViewPayload.CropRow> mix = new Table<FarmViewPayload.CropRow>(FarmViewPayload.CropRow::id)
            .unselectable()
            .column(new Table.Column<FarmViewPayload.CropRow>(Component.translatable("concord.screen.farm.col.crop"), 0,
                    FarmViewPayload.CropRow::name).colour(c -> c.target() > 0 ? WHITE : GREY))
            .column(Table.Column.<FarmViewPayload.CropRow>cells(Component.translatable("concord.screen.farm.col.target"), 64,
                    c -> Cell.stepper(c.target() + "%", c.target() > 0 ? WHITE : GREY, (dir, big) -> mix(c.id(), dir))).centre())
            .column(new Table.Column<FarmViewPayload.CropRow>(Component.translatable("concord.screen.farm.col.now"), 50, c -> c.now() + "%")
                    .colour(c -> Math.abs(c.now() - c.target()) > 10 ? YELLOW : GREY).right())
            .column(new Table.Column<FarmViewPayload.CropRow>(Component.translatable("concord.screen.farm.col.seeds"), 50,
                    c -> String.valueOf(c.seeds() + c.carried()))
                    .colour(c -> c.seeds() + c.carried() == 0 && c.target() > 0 ? RED : GREY).right()
                    .tip(c -> c.carried() == 0 ? null : List.of(Component.translatable("concord.stock.split", c.seeds(), c.carried()))));

    /** A row of the Distribution table: a good's heading (index -1), one of its rules, or its "+ destination" (index past the last rule). */
    private record Line(FarmViewPayload.Good good, int index) {
        boolean heading() {
            return index < 0;
        }

        boolean adder() {
            return index >= good.rules().size();
        }

        FarmViewPayload.Rule rule() {
            return good.rules().get(index);
        }
    }

    /** A rule's typed amount: a text box over its cell. */
    private final dev.concord.client.ui.TitleEdit amountEdit = new dev.concord.client.ui.TitleEdit(48);

    private final Table<Line> sharing = new Table<Line>(l -> l.good().id() + "#" + l.index())
            .unselectable()
            .column(Table.Column.<Line>cells(Component.translatable("concord.screen.farm.col.to"), 0, this::toCell))
            .column(Table.Column.<Line>cells(Component.translatable("concord.screen.farm.col.amount"), 84, this::amountCell)
                    .tip(l -> l.heading() && l.good().leaves() ? List.of(Component.translatable("concord.screen.farm.share.tip.no_rest")) : null))
            .column(Table.Column.<Line>cells(Component.empty(), 14, l -> moveCell(l, -1)).centre())
            .column(Table.Column.<Line>cells(Component.empty(), 14, l -> moveCell(l, 1)).centre())
            .column(Table.Column.<Line>cells(Component.empty(), 14,
                    l -> l.heading() || l.adder() ? Cell.text("", WHITE) : Cell.link("×", Cell.LINK, () -> rule(l, "remove", ""))).centre());

    private final Table<FarmViewPayload.Worker> workers = new Table<FarmViewPayload.Worker>(FarmViewPayload.Worker::name)
            .empty(Component.translatable("concord.screen.farm.no_workers"))
            .column(new Table.Column<FarmViewPayload.Worker>(Component.translatable("concord.screen.admin.col.name"), 70,
                    FarmViewPayload.Worker::name).tip(FarmScreen::patchTip))
            .column(new Table.Column<FarmViewPayload.Worker>(Component.translatable("concord.screen.farm.col.skill"), 70,
                    w -> Component.translatable("concord.skill." + w.skill()).getString()).colour(w -> GREY).headerTip(skillTip()))
            .column(new Table.Column<FarmViewPayload.Worker>(Component.translatable("concord.screen.farm.col.patch"), 0, FarmScreen::patch)
                    .colour(w -> w.patch().fields().isEmpty() ? YELLOW : WHITE).tip(FarmScreen::patchTip))
            .column(new Table.Column<FarmViewPayload.Worker>(Component.translatable("concord.screen.farm.col.load"), 60,
                    w -> Math.round(w.load()) + " / " + Math.round(w.capacity())).colour(w -> GREY).right()
                    .tip(w -> List.of(carryTip(w.carry())))
                    .headerTip(List.of(Component.translatable("concord.screen.farm.tip.col_load"),
                            Component.translatable("concord.screen.farm.tip.col_load_how").withColor(GREY))))
            .column(new Table.Column<FarmViewPayload.Worker>(Component.translatable("concord.screen.farm.col.doing"), 70,
                    w -> Component.translatable("concord.farmer." + w.status()).getString()).colour(FarmScreen::statusColour)
                    .tip(FarmScreen::carryingTip)
                    .headerTip(List.of(Component.translatable("concord.screen.farm.tip.col_doing"),
                            Component.translatable("concord.screen.farm.tip.off_duty").withColor(GREY),
                            Component.translatable("concord.screen.farm.tip.off_duty_load").withColor(GREY))))
            .onSelect(w -> {
                if (w == null || w.patch().plots().isEmpty()) return;
                ClientState.highlight(w.patch().plots(), false);
                onClose();
            });

    private final Table<Tree.Row<Integer, Crop>> fields = new Table<Tree.Row<Integer, Crop>>(Tree.Row::key)
            .headerless()
            .empty(Component.translatable("concord.screen.farm.no_fields"))
            .column(Table.Column.<Tree.Row<Integer, Crop>>cells(Component.empty(), 0, this::nameCell)
                    .tip(r -> r.isGroup() ? null : List.of(Component.translatable("concord.screen.farm.yield", r.child().yield()))))
            .column(new Table.Column<Tree.Row<Integer, Crop>>(Component.empty(), 0, this::info).right()
                    .colour(r -> r.isGroup() && problems(field(r)) ? RED : GREY).tip(r -> r.isGroup() ? fieldTip(field(r)) : null))
            .column(new Table.Column<Tree.Row<Integer, Crop>>(Component.empty(), 0, this::ripe).right()
                    .tip(r -> r.isGroup() ? null : stagesTip(r.child())))
            .column(new Table.Column<Tree.Row<Integer, Crop>>(Component.empty(), 0, this::next).right()
                    .colour(r -> !fits(r) ? RED : soonest(r) < 0 ? YELLOW : GREY)
                    .tip(this::nextTip))
            .onSelect(r -> {
                if (r == null) return;
                Field f = field(r);
                // Show it (its unreachable plots, if any), then step out of the way so it can be seen.
                ClientState.highlight(f.unreachable().isEmpty() ? f.plots() : f.unreachable(), !f.unreachable().isEmpty());
                onClose();
            });

    public FarmScreen(FarmViewPayload view) {
        super(Component.translatable("block.concord.farm"));
        this.view = view;
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(FarmViewPayload view) {
        this.view = view;
        if (show != null) show.active = !unreachable().isEmpty();
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("farm", view.pos());
    }

    @Override
    public void removed() {
        dev.concord.client.ui.TitleEdit.stop();
        ClientState.closed("farm", view.pos());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private int bottom() {
        return height - 40;
    }

    private List<BlockPos> unreachable() {
        List<BlockPos> out = new ArrayList<>();
        for (Field f : view.fields()) out.addAll(f.unreachable());
        return out;
    }

    private void mix(String crop, int step) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.FarmMixPayload(view.pos(), crop, step));
    }

    // ---- distribution ----

    private void rule(Line l, String action, String arg) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                new dev.concord.network.RulePayload(view.pos(), l.good().id(), Math.max(0, l.index()), action, arg));
    }

    private static String goodName(String id) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id)).getDescription().getString();
    }

    /** A destination's name: the farm itself, a stockpile's own name, or "Stockpile x z". */
    private String placeName(String id) {
        if (id.equals(SELF)) return Component.translatable("concord.screen.farm.share.self").getString();
        for (FarmViewPayload.Dest d : view.sharing().places()) {
            if (!d.id().equals(id)) continue;
            if (!d.name().isEmpty()) return d.name();
            BlockPos at = BlockPos.of(Long.parseLong(id));
            return Component.translatable("block.concord.stockpile").getString() + " " + at.getX() + " " + at.getZ();
        }
        return Component.translatable("concord.screen.farm.share.gone").getString();
    }

    /** Destinations a good's list doesn't send to yet, and keep (may be null) as well. */
    private List<FarmViewPayload.Dest> free(FarmViewPayload.Good good, String keep) {
        List<FarmViewPayload.Dest> out = new ArrayList<>();
        for (FarmViewPayload.Dest d : view.sharing().places()) {
            if (d.id().equals(keep) || good.rules().stream().noneMatch(r -> r.to().equals(d.id()))) out.add(d);
        }
        return out;
    }

    private List<Component> names(List<FarmViewPayload.Dest> places) {
        List<Component> out = new ArrayList<>();
        for (FarmViewPayload.Dest d : places) out.add(Component.literal(placeName(d.id())));
        return out;
    }

    private Cell toCell(Line l) {
        if (l.heading()) return Cell.text(goodName(l.good().id()), GOLD);
        if (l.adder()) {
            List<FarmViewPayload.Dest> options = free(l.good(), null);
            String label = Component.translatable("concord.screen.farm.share.add").getString();
            return new Cell() {
                public void render(GuiGraphics g, dev.concord.client.ui.UiContext ui, Rect r, Align align) {
                    Cell.draw(g, ui, r, align, label, Cell.LINK);
                }

                public int width(net.minecraft.client.gui.Font font) {
                    return font.width(label) + 6;
                }

                public boolean interactive() {
                    return true;
                }

                public void click(dev.concord.client.ui.UiContext ui, Rect r, double mx, int button) {
                    ui.popup(new dev.concord.client.ui.Popup(r.x(), r.bottom(), names(options), -1, i -> rule(l, "add", options.get(i).id())));
                }
            };
        }
        String to = l.rule().to();
        List<FarmViewPayload.Dest> options = free(l.good(), to);
        int current = -1;
        for (int i = 0; i < options.size(); i++) if (options.get(i).id().equals(to)) current = i;
        Cell pick = Cell.dropdown(placeName(to), current < 0 ? RED : WHITE, names(options), current, i -> rule(l, "to", options.get(i).id()));
        String n = String.valueOf(l.index() + 1);
        return new Cell() { // the rule's place in the order, then where it sends to
            private Rect inner(Rect r) {
                return r.rightOf(12, 0);
            }

            public void render(GuiGraphics g, dev.concord.client.ui.UiContext ui, Rect r, Align align) {
                g.drawString(ui.font(), n, r.x() + 2, r.y() + (r.h() - 8) / 2, GREY);
                pick.render(g, ui, inner(r), align);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return 12 + pick.width(font);
            }

            public String full() {
                return pick.full();
            }

            public boolean interactive() {
                return true;
            }

            public void click(dev.concord.client.ui.UiContext ui, Rect r, double mx, int button) {
                pick.click(ui, inner(r), mx, button);
            }
        };
    }

    /** "max ▾", "rest ▾", "16 a day ▾", "50% ▾": the ▾ switches kind, a number is typed over by clicking it. */
    private Cell amountCell(Line l) {
        if (l.heading()) {
            return Cell.text(l.good().leaves() ? Component.translatable("concord.screen.farm.share.no_rest").getString() : "", YELLOW);
        }
        if (l.adder()) return Cell.text("", WHITE);
        FarmViewPayload.Rule rule = l.rule();
        boolean typed = rule.kind().equals("AMOUNT") || rule.kind().equals("SHARE");
        String number = rule.kind().equals("SHARE") ? String.valueOf(Math.round(rule.value() * 100)) : String.valueOf((long) rule.value());
        String value = switch (rule.kind()) {
            case "AMOUNT" -> Component.translatable("concord.screen.farm.share.a_day", number).getString();
            case "SHARE" -> number + "%";
            case "REST" -> Component.translatable("concord.screen.farm.share.rest").getString();
            default -> Component.translatable("concord.screen.farm.share.max").getString();
        };
        List<Component> kinds = new ArrayList<>();
        for (String k : KINDS) kinds.add(Component.translatable("concord.screen.farm.share.kind." + k.toLowerCase(Locale.ROOT)));
        return new Cell() {
            public void render(GuiGraphics g, dev.concord.client.ui.UiContext ui, Rect r, Align align) {
                Cell.draw(g, ui, r, align, value + " ▾", WHITE);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return font.width(value + " ▾") + 6;
            }

            public boolean interactive() {
                return true;
            }

            public void click(dev.concord.client.ui.UiContext ui, Rect r, double mx, int button) {
                if (typed && mx < r.x() + 2 + ui.font().width(value)) {
                    amountEdit.open(ui.font(), r, number, 7, text -> {
                        try {
                            double v = Double.parseDouble(text.replace("%", "").strip());
                            rule(l, "value", String.valueOf(rule.kind().equals("SHARE") ? v / 100 : v));
                        } catch (NumberFormatException e) {
                            // not a number: the rule stays as it was
                        }
                    });
                    return;
                }
                ui.popup(new dev.concord.client.ui.Popup(r.x(), r.bottom(), kinds, KINDS.indexOf(rule.kind()), i -> rule(l, "kind", KINDS.get(i))));
            }
        };
    }

    /** ▲ or ▼ for a rule that can move that way. */
    private Cell moveCell(Line l, int dir) {
        if (l.heading() || l.adder()) return Cell.text("", WHITE);
        boolean can = dir < 0 ? l.index() > 0 : l.index() < l.good().rules().size() - 1;
        String arrow = dir < 0 ? "▲" : "▼";
        return can ? Cell.link(arrow, Cell.LINK, () -> rule(l, dir < 0 ? "up" : "down", "")) : Cell.text(arrow, 0xFF404040);
    }

    private List<Line> lines() {
        List<Line> out = new ArrayList<>();
        for (FarmViewPayload.Good good : view.sharing().goods()) {
            out.add(new Line(good, -1));
            for (int i = 0; i < good.rules().size(); i++) out.add(new Line(good, i));
            if (!free(good, null).isEmpty()) out.add(new Line(good, good.rules().size()));
        }
        return out;
    }

    // ---- workers ----

    public static String patch(FarmViewPayload.Worker w) {
        List<String> fs = new ArrayList<>();
        for (String f : w.patch().fields()) {
            fs.add(f.endsWith("*") ? Component.translatable("concord.screen.farm.part", f.substring(0, f.length() - 1)).getString() : f);
        }
        if (fs.isEmpty()) return Component.translatable("concord.screen.farm.no_patch").getString();
        return Component.translatable(fs.size() == 1 ? "concord.screen.farm.patch_one" : "concord.screen.farm.patch_many", String.join(", ", fs)).getString();
    }

    public static List<Component> patchTip(FarmViewPayload.Worker w) {
        List<Component> tip = new ArrayList<>();
        tip.add(Component.translatable("concord.screen.farm.tip.plots", w.patch().plots().size()).withColor(GOLD));
        for (String c : w.patch().crops()) tip.add(Component.literal(c));
        return tip;
    }

    /** Each skill level and what it multiplies a farmer's day by. */
    private static List<Component> skillTip() {
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable("concord.screen.farm.tip.col_skill"));
        for (dev.concord.sim.Techs.Skill s : dev.concord.sim.Techs.Skill.values()) {
            out.add(Component.translatable("concord.screen.farm.tip.skill_level",
                    Component.translatable("concord.skill." + s.name().toLowerCase(Locale.ROOT)),
                    String.format(Locale.ROOT, "%.2f", s.multiplier)).withColor(GREY));
        }
        out.add(Component.translatable("concord.screen.farm.tip.skill_how", dev.concord.sim.Techs.APPRENTICE_TICKS / 24000).withColor(GREY));
        return out;
    }

    /** What a farmer has on them: "Carrying 20 / 64", then each item; null with empty hands. */
    public static List<Component> carryingTip(FarmViewPayload.Worker w) {
        FarmViewPayload.Hands hands = w.carry().hands();
        if (hands.held().isEmpty()) return null;
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable("concord.screen.admin.carrying", hands.count(), hands.limit()).withColor(GOLD));
        for (FarmViewPayload.Held h : hands.held()) out.add(Component.literal(h.count() + " " + goodName(h.item())));
        return out;
    }

    public static int statusColour(FarmViewPayload.Worker w) {
        String s = w.status();
        return s.equals("waiting") || s.equals("tending") ? GREY : s.equals("off_duty") || s.equals("away") ? DIM : GREEN;
    }

    /** "32 × 1.25 skill × 1.10 productivity = 44", leaving out parts that are 1. */
    public static Component carryTip(FarmViewPayload.Capacity c) {
        StringBuilder b = new StringBuilder(String.valueOf(Math.round(c.base())));
        part(b, c.skill(), "concord.screen.farm.tip.skill");
        part(b, c.dayShare(), "concord.screen.farm.tip.hours");
        part(b, c.productivity(), "concord.screen.farm.tip.productivity");
        b.append(" = ").append(Math.round(c.total()));
        return Component.literal(b.toString()).withColor(GREY);
    }

    private static void part(StringBuilder b, double v, String key) {
        if (Math.abs(v - 1) < 0.005) return;
        b.append(" × ").append(String.format(Locale.ROOT, "%.2f", v)).append(' ').append(Component.translatable(key).getString());
    }

    // ---- fields ----

    private Field field(Tree.Row<Integer, Crop> r) {
        return view.fields().get(r.group());
    }

    private Cell nameCell(Tree.Row<Integer, Crop> r) {
        if (r.isGroup()) {
            return Cell.expander(folds, r.groupKey(), Component.translatable("concord.screen.farm.field_name", r.group() + 1).getString(), GOLD);
        }
        return Cell.text("    " + r.child().name(), r.child().ticksToRipe() < 0 ? YELLOW : WHITE);
    }

    private static boolean problems(Field f) {
        return f.noSeeds() || !f.unreachable().isEmpty();
    }

    /** How many plots: a field's (red with a problem), a crop's. */
    private String info(Tree.Row<Integer, Crop> r) {
        if (!r.isGroup()) return "×" + r.child().plots();
        return Component.translatable("concord.screen.farm.plots", field(r).plots().size()).getString();
    }

    /** The rest of a field: problems, empty plots, who tends it. */
    private static List<Component> fieldTip(Field f) {
        List<Component> out = new ArrayList<>();
        if (!f.unreachable().isEmpty()) out.add(Component.translatable("concord.screen.farm.unreachable", f.unreachable().size()).withColor(RED));
        if (f.noSeeds()) out.add(Component.translatable("concord.screen.farm.no_seeds").withColor(RED));
        if (f.empty() > 0) out.add(Component.translatable("concord.screen.farm.empty", f.empty()));
        out.add(f.tenders().isEmpty() ? Component.translatable("concord.screen.farm.tip.untended").withColor(YELLOW)
                : Component.translatable("concord.screen.farm.tip.tenders", String.join(", ", f.tenders())));
        return out;
    }

    /** Whether the stockpiles would take this crop's harvest (a field: all of its crops'). */
    private boolean fits(Tree.Row<Integer, Crop> r) {
        if (!r.isGroup()) return r.child().fits();
        return field(r).crops().stream().allMatch(Crop::fits);
    }

    private List<Component> nextTip(Tree.Row<Integer, Crop> r) {
        List<Component> out = new ArrayList<>();
        List<Component> exact = exactTip(soonest(r));
        if (exact != null) out.addAll(exact);
        if (!fits(r)) out.add(Component.translatable("concord.screen.farm.no_room").withColor(RED));
        return out.isEmpty() ? null : out;
    }

    private String ripe(Tree.Row<Integer, Crop> r) {
        if (!r.isGroup()) return Component.translatable("concord.screen.farm.ripe", r.child().ripe(), r.child().plots()).getString();
        int n = field(r).crops().stream().mapToInt(Crop::ripe).sum();
        return Component.translatable("concord.screen.farm.ripe_count", n).getString();
    }

    /** Ticks until the next crop here ripens: 0 all ripe, -1 nothing can grow (too dark). */
    private int soonest(Tree.Row<Integer, Crop> r) {
        if (!r.isGroup()) return r.child().ticksToRipe();
        int best = Integer.MAX_VALUE;
        boolean dark = false;
        for (Crop c : field(r).crops()) {
            int t = c.ticksToRipe();
            if (t > 0) best = Math.min(best, t);
            if (t < 0) dark = true;
        }
        if (best != Integer.MAX_VALUE) return best;
        return dark ? -1 : 0;
    }

    private String next(Tree.Row<Integer, Crop> r) {
        if (r.isGroup() && field(r).crops().isEmpty()) return "";
        int t = soonest(r);
        return (t == 0 ? Component.translatable("concord.screen.farm.eta_ready")
                : t < 0 ? Component.translatable("concord.screen.farm.eta_dark")
                : Component.translatable("concord.screen.farm.eta", minutes(t))).getString();
    }

    private static String minutes(int ticks) {
        double m = ticks / 1200.0;
        return m < 1 ? "<1 min" : Math.round(m) + " min";
    }

    /** The estimate in full: real time, and the clock time it lands on. */
    private List<Component> exactTip(int ticks) {
        if (ticks <= 0 || minecraft == null || minecraft.level == null) return null;
        int s = ticks / 20;
        String real = s >= 60 ? (s / 60) + " min " + (s % 60) + " s" : s + " s";
        return List.of(Component.translatable("concord.screen.farm.tip.eta", real, Timetables.clock(minecraft.level.getDayTime() + ticks)));
    }

    /** Plots at each growth stage, ripe last. */
    private static List<Component> stagesTip(Crop c) {
        List<Integer> st = c.growth().stages();
        List<Component> out = new ArrayList<>();
        int max = st.size() - 1;
        for (int i = 0; i < max; i++) {
            if (st.get(i) > 0) out.add(Component.translatable("concord.screen.farm.tip.stage", i, max, st.get(i)));
        }
        out.add(Component.translatable("concord.screen.farm.tip.ripe", c.ripe()).withColor(GREEN));
        return out;
    }

    // ---- layout ----

    private record Layout(int problemY, int mixY, Rect mix, Rect workers, int workersY, Rect share, int shareY, Rect fields, int fieldsY,
                          int height) {
    }

    /** Where everything goes at the current scroll (the same for drawing and clicks). */
    private Layout layout() {
        int left = left(), y = TOP - scroll, start = y;
        int problemY = y;
        if (!view.problem().isEmpty()) y += HEADING + 4;
        int my = y;
        y += HEADING;
        Rect m = new Rect(left, y, WIDTH, sections.isOpen("crops") ? mix.height() : 0);
        y += m.h() + GAP;
        int wy = y;
        y += HEADING;
        Rect w = new Rect(left, y, WIDTH, sections.isOpen("workers") ? Math.max(workers.height(), Table.HEADER + Table.ROW) : 0);
        y += w.h() + GAP;
        int sy = y;
        Rect sh = new Rect(left, y, WIDTH, 0);
        if (view.sharing().shown()) {
            y += HEADING;
            sh = new Rect(left, y, WIDTH, sections.isOpen("sharing") ? sharing.height() : 0);
            y += sh.h() + GAP;
        }
        int fy = y;
        y += HEADING;
        Rect f = new Rect(left, y, WIDTH, Math.max(fields.height(), Table.ROW));
        y += f.h();
        return new Layout(problemY, my, m, w, wy, sh, sy, f, fy, y - start);
    }

    private void setRows() {
        mix.setRows(view.crops());
        workers.setRows(view.staff().workers());
        sharing.setRows(lines());
        fields.setRows(Tree.rows(IntStream.range(0, view.fields().size()).boxed().toList(), i -> i,
                i -> view.fields().get(i).crops(), folds));
    }

    @Override
    protected void init() {
        int by = height - 28;
        show = Button.builder(Component.translatable("concord.screen.farm.show_problems"), b -> {
            ClientState.highlight(unreachable(), true);
            onClose();
        }).bounds(width / 2 - 154, by, 150, 20).build();
        show.active = !unreachable().isEmpty();
        addRenderableWidget(show);
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 + 4, by, 150, 20).build());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = left();
        g.fill(left - 10, 4, left + WIDTH + 10, height - 4, 0xC0101010);
        g.renderOutline(left - 10, 4, WIDTH + 20, height - 8, 0xFF3A3A3A);
        g.fill(left - 10, TOP - 6, left + WIDTH + 10, TOP - 5, 0xFF3A3A3A);
        g.fill(left - 10, height - 34, left + WIDTH + 10, height - 33, 0xFF3A3A3A);
    }

    @Override
    protected void draw(GuiGraphics g) {
        int left = left();
        Component title = ClientState.title(view.name(), "concord.screen.farm.title", view.settlement());
        nameEdit.render(g, font, title, width / 2 - font.width(title) / 2, 10, GOLD, mouseX(), mouseY());
        setRows();
        Layout l = layout();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, l.height() - (bottom() - TOP))));
        l = layout();
        g.enableScissor(left - 4, TOP - 2, left + WIDTH + 4, bottom());
        if (!view.problem().isEmpty()) g.drawString(font, Component.translatable(view.problem()), left, l.problemY(), RED);
        heading(g, l.mixY(), "crops", Component.translatable("concord.screen.farm.crops").getString());
        if (sections.isOpen("crops")) mix.render(g, this, l.mix());

        FarmViewPayload.Staff staff = view.staff();
        heading(g, l.workersY(), "workers", Component.translatable("concord.screen.farm.workers", staff.workers().size(), staff.wanted()).getString());
        Component load = Component.translatable("concord.screen.farm.load", Math.round(staff.load()), Math.round(staff.capacity()));
        int lx = left + WIDTH - font.width(load);
        g.drawString(font, load, lx, l.workersY() + 2, staff.load() > staff.capacity() + 0.5 ? RED : GREY);
        tooltipIf(new Rect(lx, l.workersY(), font.width(load), 12), List.of(
                Component.translatable("concord.screen.farm.tip.load", Math.round(staff.load()), Math.round(staff.capacity())),
                Component.translatable("concord.screen.farm.tip.col_load_how").withColor(GREY)));
        if (sections.isOpen("workers")) workers.render(g, this, l.workers());

        if (view.sharing().shown()) {
            heading(g, l.shareY(), "sharing", Component.translatable("concord.screen.farm.distribution").getString());
            if (sections.isOpen("sharing")) sharing.render(g, this, l.share());
        }

        g.drawString(font, Component.translatable("concord.screen.farm.fields"), left, l.fieldsY() + 2, GOLD);
        fields.render(g, this, l.fields());
        g.disableScissor();
        amountEdit.renderOpen(g, mouseX(), mouseY());

        int shown = bottom() - TOP;
        if (l.height() > shown) { // scroll bar
            int bar = Math.max(10, shown * shown / l.height());
            int by = TOP + (shown - bar) * scroll / Math.max(1, l.height() - shown);
            g.fill(left + WIDTH + 6, by, left + WIDTH + 8, by + bar, 0xFF808080);
        }
    }

    /** A section's heading, "▸ Crops": click it to fold or unfold. */
    private void heading(GuiGraphics g, int y, String key, String text) {
        String s = sections.label(key, text);
        if (headingRect(y, s).contains(mouseX(), mouseY())) g.fill(left() - 2, y, left() + font.width(s) + 2, y + 12, 0x30FFFFFF);
        g.drawString(font, s, left(), y + 2, GOLD);
    }

    private Rect headingRect(int y, String label) {
        return new Rect(left() - 2, y, font.width(label) + 4, 12);
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        // An amount being typed: a click in its box goes to the box, one anywhere else drops it and carries on.
        if (amountEdit.editing() && amountEdit.click(font, x, y, "", Component.empty(), 0, v -> {
        })) return true;
        if (button == 0 && nameEdit.click(font, x, y, view.name(), Component.translatable("concord.structure.farm"), ClientState.NAME_MAX,
                n -> ClientState.renameStructure(view.pos(), n))) return true;
        if (y < TOP - 2 || y >= bottom() || button != 0) return false;
        Layout l = layout();
        if (view.sharing().shown()) {
            String d = sections.label("sharing", Component.translatable("concord.screen.farm.distribution").getString());
            if (headingRect(l.shareY(), d).contains(x, y)) {
                sections.toggle("sharing");
                return true;
            }
        }
        if (headingRect(l.mixY(), sections.label("crops", Component.translatable("concord.screen.farm.crops").getString())).contains(x, y)) {
            sections.toggle("crops");
            return true;
        }
        String w = Component.translatable("concord.screen.farm.workers", view.staff().workers().size(), view.staff().wanted()).getString();
        if (headingRect(l.workersY(), sections.label("workers", w)).contains(x, y)) {
            sections.toggle("workers");
            return true;
        }
        return (sections.isOpen("crops") && mix.click(this, l.mix(), x, y, button))
                || (sections.isOpen("workers") && workers.click(this, l.workers(), x, y, button))
                || (view.sharing().shown() && sections.isOpen("sharing") && sharing.click(this, l.share(), x, y, button))
                || fields.click(this, l.fields(), x, y, button);
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        if (hasShiftDown()) { // sideways, for a table too wide to fit
            Layout l = layout();
            return (sections.isOpen("crops") && mix.scroll(l.mix(), x, y, amount))
                    || (sections.isOpen("workers") && workers.scroll(l.workers(), x, y, amount))
                    || (view.sharing().shown() && sections.isOpen("sharing") && sharing.scroll(l.share(), x, y, amount))
                    || fields.scroll(l.fields(), x, y, amount);
        }
        dev.concord.client.ui.TitleEdit.stop(); // a box being typed in would be left behind
        scroll = Math.max(0, scroll - (int) Math.round(amount * 24));
        return true;
    }
}
