package dev.concord.client;

import dev.concord.Glyphs;
import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.BakehouseViewPayload.Worker;
import dev.concord.network.MinePayload;
import dev.concord.network.MineViewPayload;
import dev.concord.network.MineViewPayload.Row;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A mine: its chunk, its target in units a day and the crew that takes (click the number to type
 * another, right-click it for the default; hover for one novice's day and the target mineral by
 * mineral), the minerals its colony's survey found (each one's share of the work, in steps, and
 * what the crew brings up a day; the ones at trace folded away), its miners, and how it shares
 * out what it digs once Logistics is researched. Until it's been surveyed, it doesn't say what
 * it digs. Scrolls; refreshes every second.
 */
public class MineScreen extends KitScreen {
    private static final int WIDTH = 360, TOP = 28, HEADING = 14, GAP = 8, LINE = 12;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070, RED = 0xFFFF6060,
            AMBER = 0xFFE0C060, LINK = 0xFFA0C8FF;

    private MineViewPayload view;
    private int scroll;
    private int ticks;
    private final Folds sections = Folds.closed();
    private final TitleEdit nameEdit = new TitleEdit(140);
    private final TitleEdit targetEdit = new TitleEdit(56);
    private final DistributionList distribution = new DistributionList(() -> view.pos(), () -> view.sharing(), "concord.screen.mine.share.self");

    private final Table<Row> minerals = new Table<Row>(Row::id)
            .unselectable()
            .column(Table.Column.<Row>cells(Component.translatable("concord.screen.mine.col.mineral"), 0,
                    r -> Cell.rich(name(r), r.percent() > 0 ? WHITE : GREY)))
            .column(new Table.Column<Row>(Component.translatable("concord.screen.mine.col.reading"), 78,
                    r -> Component.translatable("concord.reading." + r.reading()).getString()).colour(r -> GREY))
            .column(Table.Column.<Row>cells(Component.translatable("concord.screen.mine.col.share"), 64,
                    r -> Cell.stepper(r.percent() + "%", view.plan().own() ? WHITE : GREY, (dir, big) -> share(r.id(), dir))).centre())
            .column(new Table.Column<Row>(Component.translatable("concord.screen.mine.col.day"), 50, r -> units(r.perDay()))
                    .colour(r -> GREY).right());

    private final Table<Worker> workers = new Table<Worker>(Worker::name)
            .unselectable()
            .empty(Component.translatable("concord.screen.farm.no_workers"))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.admin.col.name"), 0, Worker::name))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.farm.col.skill"), 80,
                    w -> Component.translatable("concord.skill." + w.skill()).getString()).colour(w -> GREY))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.farm.col.doing"), 124,
                    w -> Component.translatable(BakehouseScreen.statusKey(w.status())).getString())
                    .colour(w -> BakehouseScreen.statusColour(w.status()))
                    .tip(w -> FarmScreen.carryingTip(w.hands())));

    public MineScreen(MineViewPayload view) {
        super(Component.translatable("block.concord.mine"));
        this.view = view;
        sections.set("minerals", true);
        sections.set("workers", true);
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(MineViewPayload view) {
        this.view = view;
    }

    private static String itemName(String id) {
        ResourceLocation at = ResourceLocation.tryParse(id);
        return at == null || !BuiltInRegistries.ITEM.containsKey(at) ? id : BuiltInRegistries.ITEM.get(at).getDescription().getString();
    }

    private static Component name(Row r) {
        return Glyphs.name(itemName(r.id()), r.read());
    }

    /** "72", "3.4": units, a decimal only under ten. */
    private static String units(double v) {
        return v < 10 && v != Math.rint(v) ? String.format(Locale.ROOT, "%.1f", v) : String.valueOf(Math.round(v));
    }

    private void share(String mineral, int dir) {
        PacketDistributor.sendToServer(new MinePayload(view.pos(), "share", mineral, dir, ""));
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("mine", view.pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed("mine", view.pos());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private int bottom() {
        return height - 40;
    }

    private boolean surveyed() {
        return view.plan().surveyAge() >= 0;
    }

    /** The rows shown: every mineral above trace, and the trace ones when unfolded. */
    private List<Row> rows() {
        List<Row> out = new ArrayList<>();
        for (Row r : view.body().rows()) if (!r.reading().equals("trace") || sections.isOpen("trace")) out.add(r);
        return out;
    }

    private int traceCount() {
        int n = 0;
        for (Row r : view.body().rows()) if (r.reading().equals("trace")) n++;
        return n;
    }

    private record Layout(int problemY, int chunkY, int targetY, int mineralsY, Rect minerals, int traceY, int ageY, int workersY,
                          Rect workers, int shareY, Rect share, int height) {
    }

    /** Where everything goes at the current scroll (the same for drawing and clicks). */
    private Layout layout() {
        int left = left(), y = TOP - scroll, start = y;
        int problemY = y;
        if (!view.problem().key().isEmpty()) y += HEADING + 4;
        int cy = y;
        y += LINE + 2;
        int ty = y;
        y += LINE + GAP;
        int my = y, traceY = y, ageY = y;
        Rect m = new Rect(left, y, WIDTH, 0);
        if (surveyed()) {
            y += HEADING;
            if (sections.isOpen("minerals")) {
                m = new Rect(left, y, WIDTH, minerals.height());
                y += m.h();
                traceY = y;
                if (traceCount() > 0) y += LINE;
                ageY = y;
                y += LINE;
            }
            y += GAP;
        } else {
            y += LINE * 2 + GAP;
        }
        int wy = y;
        y += HEADING;
        Rect w = new Rect(left, y, WIDTH, sections.isOpen("workers") ? Math.max(workers.height(), Table.HEADER + Table.ROW) : 0);
        y += w.h() + GAP;
        int dy = y;
        Rect d = new Rect(left, y, WIDTH, 0);
        if (view.sharing().shown()) {
            y += HEADING;
            d = new Rect(left, y, WIDTH, sections.isOpen("sharing") ? distribution.height() : 0);
            y += d.h() + GAP;
        }
        return new Layout(problemY, cy, ty, my, m, traceY, ageY, wy, w, dy, d, y - start);
    }

    @Override
    protected void init() {
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 75, height - 28, 150, 20).build());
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

    private String workersLabel() {
        return Component.translatable("concord.screen.farm.workers", view.body().staff().workers().size(), view.body().staff().wanted()).getString();
    }

    private static String label(String key) {
        return Component.translatable(key).getString();
    }

    /** The target line's words either side of the number. */
    private String[] targetWords() {
        String all = Component.translatable("concord.screen.mine.target", "\u0000").getString();
        int cut = all.indexOf('\u0000');
        return cut < 0 ? new String[]{all, ""} : new String[]{all.substring(0, cut), all.substring(cut + 1)};
    }

    /** The target's number in its field: where it's drawn, so a click there types over it. */
    private Rect targetNumber(int y) {
        int x = left() + font.width(targetWords()[0]);
        return new Rect(x, y - 2, Math.max(28, font.width(units(view.plan().target().units())) + 8), 12);
    }

    private List<Component> targetTip() {
        MineViewPayload.Target t = view.plan().target();
        List<Component> out = new ArrayList<>();
        if (surveyed()) {
            out.add(Component.translatable("concord.screen.mine.target.tip.one", units(t.one())).withColor(GREY));
            for (Row r : view.body().rows()) {
                if (r.ofTarget() < 0.05) continue;
                // Built from empty: appended to the name itself, the number would take on its signs' font.
                out.add(Component.empty().append(name(r)).append(Component.literal("  " + units(r.ofTarget())).withColor(WHITE)));
            }
        }
        out.add(Component.translatable(t.set() ? "concord.screen.mine.target.tip.reset" : "concord.screen.mine.target.tip.default").withColor(DIM));
        return out;
    }

    private Component age() {
        long days = view.plan().surveyAge() / 24000L;
        return days <= 0 ? Component.translatable("concord.screen.mine.surveyed_now")
                : Component.translatable("concord.screen.mine.surveyed", Component.translatable("concord.screen.mine.days", days));
    }

    @Override
    protected void draw(GuiGraphics g) {
        int left = left();
        Component title = ClientState.title(view.name(), "concord.screen.mine.title", view.settlement());
        nameEdit.render(g, font, title, width / 2 - font.width(title) / 2, 10, GOLD, mouseX(), mouseY());
        minerals.setRows(rows());
        workers.setRows(view.body().staff().workers());
        distribution.setRows();
        Layout l = layout();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, l.height() - (bottom() - TOP))));
        l = layout();
        g.enableScissor(left - 4, TOP - 2, left + WIDTH + 4, bottom());
        if (!view.problem().key().isEmpty()) {
            g.drawString(font, Component.translatable(view.problem().key(), view.problem().blockedAt()), left, l.problemY(), RED);
        }
        g.drawString(font, Component.translatable("concord.screen.mine.chunk", view.plan().x(), view.plan().z()), left, l.chunkY(), GREY);
        MineViewPayload.Target t = view.plan().target();
        String[] words = targetWords();
        Rect number = targetNumber(l.targetY());
        boolean over = number.contains(mouseX(), mouseY());
        g.drawString(font, words[0], left, l.targetY(), WHITE);
        if (!targetEdit.editing()) {
            // A field, so it reads as something to type in: dark inside, outlined, brighter under the mouse.
            g.fill(number.x(), number.y(), number.right(), number.bottom(), 0xFF000000);
            g.renderOutline(number.x(), number.y(), number.w(), number.h(), over ? WHITE : 0xFF8A8A8A);
            String n = units(t.units());
            g.drawString(font, n, number.x() + 4, l.targetY(), t.set() ? WHITE : GREY);
        }
        int after = number.right() + 2;
        g.drawString(font, words[1], after, l.targetY(), WHITE);
        Component crew = Component.literal(" · ").append(Component.translatable("concord.screen.mine.crew", t.crew()));
        g.drawString(font, crew, after + font.width(words[1]), l.targetY(), GREY);
        if (new Rect(left, l.targetY() - 2, after + font.width(words[1]) + font.width(crew) - left, 12).contains(mouseX(), mouseY())) tooltip(targetTip());
        if (surveyed()) {
            heading(g, l.mineralsY(), "minerals", label("concord.screen.mine.minerals"));
            if (sections.isOpen("minerals")) {
                minerals.render(g, this, l.minerals());
                if (traceCount() > 0) {
                    String s = sections.label("trace", Component.translatable("concord.screen.mine.trace_more", traceCount()).getString());
                    boolean hover = new Rect(left, l.traceY(), font.width(s), LINE).contains(mouseX(), mouseY());
                    g.drawString(font, s, left, l.traceY() + 2, hover ? WHITE : GREY);
                }
                g.drawString(font, age(), left, l.ageY() + 2, DIM);
            }
        } else {
            dev.concord.client.ui.Page.wrapped(g, font, Component.translatable("concord.screen.mine.unsurveyed"), left, l.mineralsY(), WIDTH, AMBER);
        }
        heading(g, l.workersY(), "workers", workersLabel());
        if (sections.isOpen("workers")) workers.render(g, this, l.workers());
        if (view.sharing().shown()) {
            heading(g, l.shareY(), "sharing", label("concord.screen.farm.distribution"));
            if (sections.isOpen("sharing")) distribution.render(g, this, l.share());
        }
        g.disableScissor();
        distribution.renderEdit(g, mouseX(), mouseY());
        targetEdit.renderOpen(g, mouseX(), mouseY());

        int shown = bottom() - TOP;
        if (l.height() > shown) { // scroll bar
            int bar = Math.max(10, shown * shown / l.height());
            int by = TOP + (shown - bar) * scroll / Math.max(1, l.height() - shown);
            g.fill(left + WIDTH + 6, by, left + WIDTH + 8, by + bar, 0xFF808080);
        }
    }

    /** A section's heading, "▸ Workers": click it to fold or unfold. */
    private void heading(GuiGraphics g, int y, String key, String text) {
        String s = sections.label(key, text);
        if (headingRect(y, s).contains(mouseX(), mouseY())) g.fill(left() - 2, y, left() + font.width(s) + 2, y + 12, 0x30FFFFFF);
        g.drawString(font, s, left(), y + 2, GOLD);
    }

    private Rect headingRect(int y, String label) {
        return new Rect(left() - 2, y, font.width(label) + 4, 12);
    }

    private boolean toggled(int y, String key, String text, double x, double my) {
        if (!headingRect(y, sections.label(key, text)).contains(x, my)) return false;
        sections.toggle(key);
        return true;
    }

    private boolean typing(double x, double y) {
        return targetEdit.editing() && targetEdit.click(font, x, y, "", Component.empty(), 0, v -> {
        });
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        if (distribution.editClick(font, x, y) || typing(x, y)) return true;
        if (button == 0 && nameEdit.click(font, x, y, view.name(), Component.translatable("concord.structure.mine"), ClientState.NAME_MAX,
                n -> ClientState.renameStructure(view.pos(), n))) return true;
        if (y < TOP - 2 || y >= bottom()) return false;
        Layout l = layout();
        Rect number = targetNumber(l.targetY());
        if (number.contains(x, y)) {
            if (button == 1) {
                PacketDistributor.sendToServer(new MinePayload(view.pos(), "reset", "", 0, ""));
            } else if (button == 0) {
                targetEdit.open(font, number, units(view.plan().target().units()), 7,
                        text -> PacketDistributor.sendToServer(new MinePayload(view.pos(), "target", "", 0, text)));
            }
            return true;
        }
        if (button != 0) return false;
        if (surveyed() && toggled(l.mineralsY(), "minerals", label("concord.screen.mine.minerals"), x, y)) return true;
        if (surveyed() && sections.isOpen("minerals") && traceCount() > 0) {
            String s = sections.label("trace", Component.translatable("concord.screen.mine.trace_more", traceCount()).getString());
            if (new Rect(left(), l.traceY(), font.width(s), LINE).contains(x, y)) {
                sections.toggle("trace");
                return true;
            }
        }
        if (toggled(l.workersY(), "workers", workersLabel(), x, y)) return true;
        if (view.sharing().shown() && toggled(l.shareY(), "sharing", label("concord.screen.farm.distribution"), x, y)) return true;
        return (surveyed() && sections.isOpen("minerals") && minerals.click(this, l.minerals(), x, y, button))
                || (sections.isOpen("workers") && workers.click(this, l.workers(), x, y, button))
                || (view.sharing().shown() && sections.isOpen("sharing") && distribution.click(this, l.share(), x, y, button));
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        if (hasShiftDown()) {
            Layout l = layout();
            return (surveyed() && sections.isOpen("minerals") && minerals.scroll(l.minerals(), x, y, amount))
                    || (sections.isOpen("workers") && workers.scroll(l.workers(), x, y, amount))
                    || (view.sharing().shown() && sections.isOpen("sharing") && distribution.scroll(l.share(), x, y, amount));
        }
        TitleEdit.stop();
        scroll = Math.max(0, scroll - (int) Math.round(amount * 24));
        return true;
    }
}
