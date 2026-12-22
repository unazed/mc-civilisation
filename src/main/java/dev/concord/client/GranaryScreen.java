package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.network.GranaryActionPayload;
import dev.concord.network.GranaryViewPayload;
import dev.concord.network.GranaryViewPayload.Row;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * A Granary: the settlement's food in days and meals a day, whether the Town Hall serves meals, then a row per food: stock, portion
 * (a stepper, half an item a click), what that portion is in standard meals, demand a day,
 * days of cover and value. Scarcest first. Refreshes every second.
 */
public class GranaryScreen extends KitScreen {
    private static final int WIDTH = 420, TOP = 50;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060,
            GREEN = 0xFF80E080, AMBER = 0xFFE0C060;

    private GranaryViewPayload view;
    /** The Town Hall's meals, on or off. */
    private final Table<String> hall = new Table<String>(r -> r).form()
            .column(new Table.Column<String>(Component.empty(), 100, r -> Component.translatable("concord.screen.granary.hall").getString()))
            .column(Table.Column.<String>cells(Component.empty(), 40, r -> Cell.link(Component.translatable(serves() ? "concord.ui.on" : "concord.ui.off").getString(),
                    serves() ? GREEN : RED, () -> PacketDistributor.sendToServer(new GranaryActionPayload(view.pos(), GranaryActionPayload.MEALS, serves() ? -1 : 1))))
                    .tip(r -> List.of(Component.translatable("concord.screen.granary.tip.hall"))))
            .column(new Table.Column<String>(Component.empty(), 0, r -> serves() || view.header().market() ? ""
                    : Component.translatable("concord.screen.granary.no_market").getString()).colour(r -> RED));

    private boolean serves() {
        return view.header().hall();
    }

    private int ticks;

    private final Table<Row> table = new Table<Row>(Row::item)
            .unselectable()
            .empty(Component.translatable("concord.screen.granary.empty"))
            .column(new Table.Column<Row>(Component.translatable("concord.screen.granary.col.food"), 0, r -> name(r.item()))
                    .colour(r -> r.stock() > 0 && r.hall() == 0 ? GREY : WHITE).tip(GranaryScreen::reachTip)
                    .sort(Comparator.comparing((Row r) -> name(r.item()))))
            .column(new Table.Column<Row>(Component.translatable("concord.screen.granary.col.stock"), 44, r -> String.valueOf(r.stock()))
                    .colour(r -> r.stock() > 0 ? WHITE : GREY).sort(Comparator.comparingLong(Row::stock)).right())
            .column(Table.Column.<Row>cells(Component.translatable("concord.screen.granary.col.portion"), 60,
                            r -> Cell.stepper(fmt(r.portion().items()), r.portion().set() ? WHITE : GREY,
                                    (dir, big) -> step(r.item(), dir * (big ? 2 : 1))))
                    .tip(r -> List.of(Component.translatable("concord.screen.granary.tip.standard", fmt(r.portion().standard()))))
                    .headerTip(List.of(Component.translatable("concord.screen.granary.tip.col_portion")))
                    .centre())
            .column(new Table.Column<Row>(Component.translatable("concord.screen.granary.col.meals"), 44, r -> fmt(r.portion().meals()))
                    .colour(r -> r.portion().meals() < 0.999 ? AMBER : r.portion().meals() > 1.001 ? GREEN : WHITE)
                    .headerTip(List.of(Component.translatable("concord.screen.granary.tip.col_meals"))).right())
            .column(new Table.Column<Row>(Component.translatable("concord.screen.granary.col.demand"), 66,
                    r -> r.market().perDay() > 0 ? fmt(r.market().perDay()) : "—")
                    .colour(r -> GREY).tip(GranaryScreen::demandTip)
                    .sort(Comparator.comparingDouble((Row r) -> r.market().perDay())).right())
            .column(new Table.Column<Row>(Component.translatable("concord.screen.granary.col.cover"), 44,
                    r -> r.market().cover() < 0 ? "—" : fmt(r.market().cover()))
                    .colour(GranaryScreen::coverColour)
                    .headerTip(List.of(Component.translatable("concord.screen.granary.tip.col_cover")))
                    .sort(Comparator.comparingDouble(GranaryScreen::coverKey)).right())
            .column(new Table.Column<Row>(Component.translatable("concord.screen.granary.col.value"), 44, r -> fmt(r.market().value()))
                    .colour(r -> WHITE).tip(GranaryScreen::valueTip)
                    .headerTip(List.of(Component.translatable("concord.screen.granary.tip.col_value")))
                    .sort(Comparator.comparingDouble((Row r) -> r.market().value())).right());

    public GranaryScreen(GranaryViewPayload view) {
        super(Component.translatable("block.concord.granary"));
        this.view = view;
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(GranaryViewPayload view) {
        this.view = view;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("granary", view.pos());
    }

    @Override
    public void removed() {
        ClientState.closed("granary", view.pos());
    }

    private void step(String item, int steps) {
        PacketDistributor.sendToServer(new GranaryActionPayload(view.pos(), item, steps));
    }

    private static String name(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)).getDescription().getString();
    }

    static String fmt(double v) {
        if (Double.isInfinite(v)) return "∞";
        if (v >= 10 || Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf(Math.round(v));
        return String.format(Locale.ROOT, v < 1 ? "%.2f" : "%.1f", v);
    }

    /** Food the Town Hall can't (all) reach: in stockpiles it doesn't take meals from. */
    private static List<Component> reachTip(Row r) {
        if (r.stock() <= 0 || r.hall() >= r.stock()) return List.of();
        if (r.hall() == 0) return List.of(Component.translatable("concord.screen.granary.tip.unreachable"));
        return List.of(Component.translatable("concord.screen.granary.tip.part_reachable", r.hall(), r.stock()));
    }

    private static double coverKey(Row r) {
        return r.market().cover() < 0 ? Double.MAX_VALUE : r.market().cover();
    }

    private static int coverColour(Row r) {
        double c = r.market().cover();
        if (c < 0) return GREY;
        return c < 1 ? RED : c < 3 ? AMBER : GREY;
    }

    private static List<Component> demandTip(Row r) {
        List<Double> d = r.market().demand();
        if (r.market().perDay() <= 0) return null;
        List<Component> out = new ArrayList<>();
        String[] kinds = {"meals", "wages", "other"};
        for (int i = 0; i < kinds.length && i < d.size(); i++) {
            if (d.get(i) > 0) out.add(Component.translatable("concord.screen.granary.tip.demand." + kinds[i], fmt(d.get(i))));
        }
        return out;
    }

    private static List<Component> valueTip(Row r) {
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable("concord.screen.granary.tip.value", fmt(r.market().labour()), fmt(r.market().scarcity())));
        if (!r.market().worked()) out.add(Component.translatable("concord.screen.granary.tip.unworked").withColor(GREY));
        return out;
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private Rect hallRect() {
        return new Rect(left(), 32, WIDTH, 14);
    }

    private Rect tableRect() {
        return new Rect(left(), TOP, WIDTH, height - 40 - TOP);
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
        g.fill(left - 10, 28, left + WIDTH + 10, 29, 0xFF3A3A3A);
        g.fill(left - 10, height - 34, left + WIDTH + 10, height - 33, 0xFF3A3A3A);
    }

    @Override
    protected void draw(GuiGraphics g) {
        int left = left();
        var h = view.header();
        g.drawString(font, Component.translatable("concord.screen.granary.title", h.settlement()), left, 13, GOLD);
        String days = Double.isInfinite(h.days()) ? "—" : fmt(h.days());
        String right = Component.translatable("concord.screen.granary.header", days, fmt(h.perDay())).getString();
        int rx = left + WIDTH - font.width(right);
        g.drawString(font, right, rx, 13, h.days() < 1 ? RED : h.days() < 3 ? AMBER : GREY);
        tooltipIf(new Rect(rx, 12, font.width(right), 10),
                List.of(Component.translatable("concord.screen.granary.tip.header", fmt(h.servings()))));
        List<Row> rows = new ArrayList<>(view.rows());
        rows.sort(Comparator.comparingDouble(GranaryScreen::coverKey).thenComparing(r -> name(r.item())));
        hall.setRows(List.of("hall"));
        hall.render(g, this, hallRect());
        table.setRows(rows);
        table.render(g, this, tableRect());
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        return table.scroll(tableRect(), x, y, amount);
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        return hall.click(this, hallRect(), x, y, button) || table.click(this, tableRect(), x, y, button);
    }
}
