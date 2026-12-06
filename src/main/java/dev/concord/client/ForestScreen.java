package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.ForestPayload;
import dev.concord.network.ForestViewPayload;
import dev.concord.network.ForestViewPayload.Stands;
import dev.concord.network.ForestViewPayload.Tree;
import dev.concord.network.StaffView.Worker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * A forester's lodge (the approved mock-up): its trees (each species' share of the stands, in steps,
 * and whether it's coppiced or felled; conifers are fell only), its foresters, how it shares out what
 * it cuts once Logistics is researched, and its stands by species (saplings, stools growing back,
 * and what's ready to cut; hover for the rest). Scrolls; refreshes every second.
 */
public class ForestScreen extends KitScreen {
    private static final int WIDTH = 360, TOP = 28, HEADING = 14, GAP = 8;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070, RED = 0xFFFF6060, LINK = 0xFFA0C8FF;

    private ForestViewPayload view;
    private int scroll;
    private int ticks;
    private final Folds sections = Folds.closed();
    private final TitleEdit nameEdit = new TitleEdit(140);
    private final DistributionList distribution = new DistributionList(() -> view.pos(), () -> view.sharing(), "concord.screen.forest.share.self");

    private final Table<Tree> trees = new Table<Tree>(Tree::sapling)
            .unselectable()
            .column(Table.Column.<Tree>cells(Component.translatable("concord.screen.forest.col.species"), 0,
                    t -> Cell.item(stack(t.sapling()), species(t.sapling()), t.percent() > 0 ? WHITE : GREY)))
            .column(Table.Column.<Tree>cells(Component.translatable("concord.screen.forest.col.share"), 64,
                    t -> Cell.stepper(t.percent() + "%", WHITE, (dir, big) -> send("share", t.sapling(), dir))).centre())
            .column(Table.Column.<Tree>cells(Component.translatable("concord.screen.forest.col.cut"), 90,
                    t -> !t.coppices() ? Cell.text(label("concord.screen.forest.fell_only"), DIM)
                            : Cell.link(label(t.coppiced() ? "concord.screen.forest.coppice" : "concord.screen.forest.fell"), LINK,
                            () -> send("coppice", t.sapling(), 0)))
                    .tip(t -> List.of(Component.translatable(!t.coppices() ? "concord.screen.forest.tip.fell_only"
                            : t.coppiced() ? "concord.screen.forest.tip.coppice" : "concord.screen.forest.tip.fell").withColor(GREY))));

    private final Table<Worker> workers = new Table<Worker>(Worker::name)
            .unselectable()
            .empty(Component.translatable("concord.screen.farm.no_workers"))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.admin.col.name"), 0, Worker::name))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.farm.col.skill"), 80,
                    w -> Component.translatable("concord.skill." + w.skill()).getString()).colour(w -> GREY))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.farm.col.doing"), 124,
                    w -> Component.translatable(w.status()).getString())
                    .colour(w -> WorkerStatus.colour(w.status()))
                    .tip(w -> FarmScreen.carryingTip(w.hands())));

    private final Table<Stands> stands = new Table<Stands>(Stands::sapling)
            .unselectable()
            .column(Table.Column.<Stands>cells(Component.translatable("concord.screen.forest.col.species"), 0,
                    s -> s.sapling().isEmpty() ? Cell.text(label("concord.screen.forest.empty"), GREY)
                            : Cell.item(stack(s.sapling()), species(s.sapling()), WHITE)))
            .column(new Table.Column<Stands>(Component.translatable("concord.screen.forest.col.stands"), 50, s -> String.valueOf(s.stands())).right())
            .column(new Table.Column<Stands>(Component.translatable("concord.screen.forest.col.saplings"), 56, s -> count(s, s.saplings()))
                    .colour(s -> GREY).right())
            .column(new Table.Column<Stands>(Component.translatable("concord.screen.forest.col.growing"), 56, s -> count(s, s.growing()))
                    .colour(s -> GREY).right()
                    .headerTip(List.of(Component.translatable("concord.screen.forest.tip.growing").withColor(GREY))))
            .column(new Table.Column<Stands>(Component.translatable("concord.screen.forest.col.ready"), 50, s -> count(s, s.ready()))
                    .colour(s -> s.ready() > 0 ? WHITE : GREY).right()
                    .tip(s -> s.sapling().isEmpty() ? List.of() : List.of(Component.translatable("concord.screen.forest.tip.ready").withColor(GREY))));

    public ForestScreen(ForestViewPayload view) {
        super(Component.translatable("block.concord.forester_lodge"));
        this.view = view;
        sections.set("trees", true);
        sections.set("workers", true);
        sections.set("stands", true);
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(ForestViewPayload view) {
        this.view = view;
    }

    private static ItemStack stack(String id) {
        ResourceLocation at = ResourceLocation.tryParse(id);
        return at == null || !BuiltInRegistries.ITEM.containsKey(at) ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(at));
    }

    /** "Oak", from the sapling's id. */
    private static String species(String sapling) {
        String path = sapling.substring(sapling.indexOf(':') + 1).replace("_sapling", "");
        return Component.translatable("concord.species." + path).getString();
    }

    private static String count(Stands s, int n) {
        return s.sapling().isEmpty() ? "" : String.valueOf(n);
    }

    private static String label(String key) {
        return Component.translatable(key).getString();
    }

    private void send(String action, String sapling, int step) {
        PacketDistributor.sendToServer(new ForestPayload(view.pos(), action, sapling, step));
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("forest", view.pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed("forest", view.pos());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private int bottom() {
        return height - 40;
    }

    private int standCount() {
        int n = 0;
        for (Stands s : view.body().stands()) n += s.stands();
        return n;
    }

    private String workersLabel() {
        return Component.translatable("concord.screen.forest.workers", view.body().staff().workers().size(), view.body().staff().wanted()).getString();
    }

    private String standsLabel() {
        return Component.translatable("concord.screen.forest.stands", standCount()).getString();
    }

    private record Layout(int problemY, int treesY, Rect trees, int workersY, Rect workers, int shareY, Rect share, int standsY, Rect stands,
                          int height) {
    }

    /** Where everything goes at the current scroll (the same for drawing and clicks). */
    private Layout layout() {
        int left = left(), y = TOP - scroll, start = y;
        int problemY = y;
        if (!view.problem().key().isEmpty()) y += HEADING + 4;
        int ty = y;
        y += HEADING;
        Rect t = new Rect(left, y, WIDTH, sections.isOpen("trees") ? trees.height() : 0);
        y += t.h() + GAP;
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
        int sy = y;
        y += HEADING;
        Rect s = new Rect(left, y, WIDTH, sections.isOpen("stands") && !view.body().stands().isEmpty() ? stands.height() : 0);
        y += s.h() + GAP;
        return new Layout(problemY, ty, t, wy, w, dy, d, sy, s, y - start);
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

    @Override
    protected void draw(GuiGraphics g) {
        int left = left();
        Component title = ClientState.title(view.name(), "concord.screen.forest.title", view.settlement());
        nameEdit.render(g, font, title, width / 2 - font.width(title) / 2, 10, GOLD, mouseX(), mouseY());
        trees.setRows(view.body().trees());
        workers.setRows(view.body().staff().workers());
        stands.setRows(view.body().stands());
        distribution.setRows();
        Layout l = layout();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, l.height() - (bottom() - TOP))));
        l = layout();
        g.enableScissor(left - 4, TOP - 2, left + WIDTH + 4, bottom());
        if (!view.problem().key().isEmpty()) {
            g.drawString(font, Component.translatable("concord.screen.forest.problem." + view.problem().key()), left, l.problemY(), RED);
        }
        heading(g, l.treesY(), "trees", label("concord.screen.forest.trees"));
        if (sections.isOpen("trees")) trees.render(g, this, l.trees());
        heading(g, l.workersY(), "workers", workersLabel());
        if (sections.isOpen("workers")) workers.render(g, this, l.workers());
        if (view.sharing().shown()) {
            heading(g, l.shareY(), "sharing", label("concord.screen.farm.distribution"));
            if (sections.isOpen("sharing")) distribution.render(g, this, l.share());
        }
        heading(g, l.standsY(), "stands", standsLabel());
        if (headingRect(l.standsY(), sections.label("stands", standsLabel())).contains(mouseX(), mouseY()) && view.problem().unreachable() > 0) {
            tooltip(List.of(Component.translatable("concord.screen.forest.tip.unreachable", view.problem().unreachable()).withColor(GREY)));
        }
        if (sections.isOpen("stands") && !view.body().stands().isEmpty()) stands.render(g, this, l.stands());
        g.disableScissor();
        distribution.renderEdit(g, mouseX(), mouseY());

        int shown = bottom() - TOP;
        if (l.height() > shown) { // scroll bar
            int bar = Math.max(10, shown * shown / l.height());
            int by = TOP + (shown - bar) * scroll / Math.max(1, l.height() - shown);
            g.fill(left + WIDTH + 6, by, left + WIDTH + 8, by + bar, 0xFF808080);
        }
    }

    /** A section's heading, "▸ Trees": click it to fold or unfold. */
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

    @Override
    protected boolean pressed(double x, double y, int button) {
        if (distribution.editClick(font, x, y)) return true;
        if (button == 0 && nameEdit.click(font, x, y, view.name(), Component.translatable("concord.structure.lodge"), ClientState.NAME_MAX,
                n -> ClientState.renameStructure(view.pos(), n))) return true;
        if (y < TOP - 2 || y >= bottom()) return false;
        Layout l = layout();
        if (button == 0) {
            if (toggled(l.treesY(), "trees", label("concord.screen.forest.trees"), x, y)) return true;
            if (toggled(l.workersY(), "workers", workersLabel(), x, y)) return true;
            if (view.sharing().shown() && toggled(l.shareY(), "sharing", label("concord.screen.farm.distribution"), x, y)) return true;
            if (toggled(l.standsY(), "stands", standsLabel(), x, y)) return true;
        }
        return (sections.isOpen("trees") && trees.click(this, l.trees(), x, y, button))
                || (sections.isOpen("workers") && workers.click(this, l.workers(), x, y, button))
                || (view.sharing().shown() && sections.isOpen("sharing") && distribution.click(this, l.share(), x, y, button))
                || (sections.isOpen("stands") && !view.body().stands().isEmpty() && stands.click(this, l.stands(), x, y, button));
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        if (hasShiftDown()) {
            Layout l = layout();
            return (sections.isOpen("workers") && workers.scroll(l.workers(), x, y, amount))
                    || (view.sharing().shown() && sections.isOpen("sharing") && distribution.scroll(l.share(), x, y, amount));
        }
        TitleEdit.stop();
        scroll = Math.max(0, scroll - (int) Math.round(amount * 24));
        return true;
    }
}
