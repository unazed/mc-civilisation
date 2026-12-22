package dev.concord.client;

import dev.concord.Glyphs;
import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.StaffView.Worker;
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
public class MineScreen extends WorkedScreen {
    private static final int LINE = 12;

    private MineViewPayload view;
    /** Whether the trace minerals are listed too. */
    private boolean trace;
    private final TitleEdit targetEdit = new TitleEdit(56);

    private final Table<Row> minerals = new Table<Row>(Row::id)
            .unselectable()
            .column(Table.Column.<Row>cells(Component.translatable("concord.screen.mine.col.mineral"), 0,
                    r -> Cell.named(ClientState.goodIcon(r.id()), name(r), r.percent() > 0 ? WHITE : GREY, 0)))
            .column(new Table.Column<Row>(Component.translatable("concord.screen.mine.col.reading"), 78,
                    r -> Component.translatable("concord.reading." + r.reading()).getString()).colour(r -> GREY))
            .column(Table.Column.<Row>cells(Component.translatable("concord.screen.mine.col.share"), 64,
                    r -> Cell.stepper(r.percent() + "%", view.plan().own() ? WHITE : GREY, (dir, big) -> share(r.id(), dir))).centre())
            .column(new Table.Column<Row>(Component.translatable("concord.screen.mine.col.day"), 50, r -> units(r.perDay()))
                    .colour(r -> GREY).right());

    private final Table<Worker> workers = staffTable(true);
    private final Table<dev.concord.network.StaffView.Choice> tools = toolTable();

    public MineScreen(MineViewPayload view) {
        super(Component.translatable("block.concord.mine"));
        this.view = view;
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(MineViewPayload view) {
        this.view = view;
    }

    @Override
    protected String name() {
        return view.name();
    }

    @Override
    protected String settlement() {
        return view.settlement();
    }

    @Override
    protected String titleKey() {
        return "concord.screen.mine.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.mine";
    }

    @Override
    protected String refreshKey() {
        return "mine";
    }

    @Override
    protected Component problem() {
        return view.problem().key().isEmpty() ? null : Component.translatable(view.problem().key(), view.problem().blockedAt());
    }

    @Override
    protected List<Tab> own() {
        minerals.setRows(rows());
        List<Part> parts = new ArrayList<>();
        parts.add(line(() -> Component.translatable("concord.screen.mine.chunk", view.plan().x(), view.plan().z()), GREY));
        parts.add(drawn(() -> LINE, this::target, this::targetClick));
        if (surveyed()) {
            parts.add(table(minerals));
            if (traceCount() > 0) parts.add(drawn(() -> LINE, (g, r) -> {
                String s = traceLabel();
                boolean hover = new Rect(r.x(), r.y(), font.width(s), LINE).contains(mouseX(), mouseY());
                g.drawString(font, s, r.x(), r.y() + 2, hover ? WHITE : GREY);
            }, (r, x, y, button) -> {
                if (button != 0 || !new Rect(r.x(), r.y(), font.width(traceLabel()), LINE).contains(x, y)) return false;
                trace = !trace;
                return true;
            }));
            parts.add(line(this::age, DIM));
        } else {
            parts.add(drawn(() -> LINE * 2, (g, r) -> dev.concord.client.ui.Page.wrapped(g, font,
                    Component.translatable("concord.screen.mine.unsurveyed"), r.x(), r.y(), r.w(), AMBER)));
        }
        return List.of(new Tab("minerals", Component.translatable("concord.screen.mine.minerals"), parts));
    }

    @Override
    protected Tab workers() {
        workers.setRows(view.body().staff().workers());
        tools.setRows(view.body().staff().tools());
        return new Tab("workers", Component.translatable("concord.screen.farm.workers", view.body().staff().workers().size(), view.body().staff().wanted()),
                table(workers), table(tools));
    }

    @Override
    protected dev.concord.network.FarmViewPayload.Sharing sharing() {
        return view.sharing();
    }

    @Override
    protected String selfKey() {
        return "concord.screen.mine.share.self";
    }

    private String traceLabel() {
        return (trace ? "▾ " : "▸ ") + Component.translatable("concord.screen.mine.trace_more", traceCount()).getString();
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

    private boolean surveyed() {
        return view.plan().surveyAge() >= 0;
    }

    /** The rows shown: every mineral above trace, and the trace ones when unfolded. */
    private List<Row> rows() {
        List<Row> out = new ArrayList<>();
        for (Row r : view.body().rows()) if (!r.reading().equals("trace") || trace) out.add(r);
        return out;
    }

    private int traceCount() {
        int n = 0;
        for (Row r : view.body().rows()) if (r.reading().equals("trace")) n++;
        return n;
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

    /** The target line: "Dig [72] units a day · crew 3", the number a field to type in. */
    private void target(GuiGraphics g, Rect r) {
        int left = r.x(), y = r.y() + 2;
        MineViewPayload.Target t = view.plan().target();
        String[] words = targetWords();
        Rect number = targetNumber(y);
        boolean over = number.contains(mouseX(), mouseY());
        g.drawString(font, words[0], left, y, WHITE);
        if (!targetEdit.editing()) {
            // A field, so it reads as something to type in: dark inside, outlined, brighter under the mouse.
            g.fill(number.x(), number.y(), number.right(), number.bottom(), 0xFF000000);
            g.renderOutline(number.x(), number.y(), number.w(), number.h(), over ? WHITE : 0xFF8A8A8A);
            g.drawString(font, units(t.units()), number.x() + 4, y, t.set() ? WHITE : GREY);
        }
        int after = number.right() + 2;
        g.drawString(font, words[1], after, y, WHITE);
        Component crew = Component.literal(" · ").append(Component.translatable("concord.screen.mine.crew", t.crew()));
        g.drawString(font, crew, after + font.width(words[1]), y, GREY);
        if (new Rect(left, y - 2, after + font.width(words[1]) + font.width(crew) - left, 12).contains(mouseX(), mouseY())) tooltip(targetTip());
    }

    private boolean targetClick(Rect r, double x, double y, int button) {
        Rect number = targetNumber(r.y() + 2);
        if (!number.contains(x, y)) return false;
        if (button == 1) {
            PacketDistributor.sendToServer(new MinePayload(view.pos(), "reset", "", 0, ""));
        } else if (button == 0) {
            targetEdit.open(font, number, units(view.plan().target().units()), 7,
                    text -> PacketDistributor.sendToServer(new MinePayload(view.pos(), "target", "", 0, text)));
        }
        return true;
    }

    @Override
    protected void over(GuiGraphics g) {
        targetEdit.renderOpen(g, mouseX(), mouseY());
    }

    /** A click while the target's being typed is the box's. */
    @Override
    protected boolean first(double x, double y, int button) {
        return targetEdit.editing() && targetEdit.click(font, x, y, "", Component.empty(), 0, v -> {
        });
    }
}
