package dev.concord.client.admin;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.LineView;
import dev.concord.network.AdminSnapshotPayload.ProfessionView;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.WageActionPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/**
 * A settlement's wages: per profession, its workers, the going wage, what's offered (being fed plus
 * the basket) and their pay factor, then the basket: an item and count a day per line, and "+ item".
 * All in labour-hours a day.
 */
public final class WagesPage implements Page {
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;

    /** A table row: a profession and one of its basket lines (index == basket size: the "+ item" line). */
    private record Row(ProfessionView p, int line, List<String> options) {
        boolean first() {
            return line == 0;
        }

        LineView basket() {
            return line < p.basket().size() ? p.basket().get(line) : null;
        }
    }

    private final Table<Row> table;

    public WagesPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
        table = new Table<Row>(r -> r.p().profession() + "#" + r.line())
                .unselectable()
                .column(new Table.Column<Row>(Component.translatable("concord.screen.admin.col.profession"), 70,
                        r -> r.first() ? Component.translatable("concord.profession." + r.p().profession()).getString() : ""))
                .column(new Table.Column<Row>(Component.translatable("concord.screen.admin.col.workers"), 50,
                        r -> r.first() ? String.valueOf(r.p().workers()) : "").colour(r -> GREY).right())
                .column(new Table.Column<Row>(Component.translatable("concord.screen.admin.col.going"), 50,
                        r -> r.first() && r.p().workers() > 0 ? hours(r.p().going()) : "")
                        .colour(r -> GREY).right()
                        .headerTip(List.of(Component.translatable("concord.screen.admin.tip.going"))))
                .column(new Table.Column<Row>(Component.translatable("concord.screen.admin.col.offered"), 54,
                        r -> r.first() && r.p().workers() > 0 ? hours(r.p().offered()) : "")
                        .colour(r -> r.p().offered() + 1e-6 < r.p().going() ? AMBER : WHITE).right()
                        .headerTip(List.of(Component.translatable("concord.screen.admin.tip.offered"))))
                .column(new Table.Column<Row>(Component.translatable("concord.screen.admin.col.pay"), 44,
                        r -> r.first() && r.p().pay() >= 0 ? Math.round(r.p().pay() * 100) + "%" : "")
                        .colour(r -> r.p().pay() >= 1 ? GREEN : r.p().pay() > 0.5 ? AMBER : RED).right()
                        .headerTip(List.of(Component.translatable("concord.screen.admin.tip.pay"))))
                .column(Table.Column.<Row>cells(Component.translatable("concord.screen.admin.col.basket"), 0, this::itemCell)
                        .tip(WagesPage::lineTip)
                        .headerTip(List.of(Component.translatable("concord.screen.admin.tip.basket"))))
                .column(Table.Column.<Row>cells(Component.empty(), 56, r -> r.basket() == null ? Cell.text("", GREY)
                        : Cell.stepper(String.valueOf(r.basket().count()), WHITE,
                        (dir, big) -> send(r.p().profession(), dir > 0 ? "more" : "less", "", r.line(), big))).centre())
                .column(Table.Column.<Row>cells(Component.empty(), 16, r -> r.basket() == null ? Cell.text("", GREY)
                        : Cell.link("×", RED, () -> send(r.p().profession(), "remove", "", r.line(), false))).centre());
    }

    private static String hours(double h) {
        return fmt2(h) + " h";
    }

    private static String fmt2(double v) {
        return v < 1 && v > 0 ? String.format(java.util.Locale.ROOT, "%.2f", v) : fmt(v);
    }

    private static String itemName(String item) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(item)).getDescription().getString();
    }

    private Cell itemCell(Row r) {
        List<Component> labels = r.options().stream().map(o -> (Component) Component.literal(itemName(o))).toList();
        LineView l = r.basket();
        if (l == null) {
            if (r.p().basket().size() >= 6 || r.options().isEmpty()) return Cell.text(r.p().basket().isEmpty() ? "—" : "", GREY);
            return Cell.dropdown(Component.translatable("concord.screen.admin.add_item").getString(), LINK, labels, -1,
                    i -> send(r.p().profession(), "add", r.options().get(i), -1, false));
        }
        return Cell.dropdown(itemName(l.item()), l.wanted() ? WHITE : GREY, labels, r.options().indexOf(l.item()),
                i -> send(r.p().profession(), "item", r.options().get(i), r.line(), false));
    }

    private static List<Component> lineTip(Row r) {
        LineView l = r.basket();
        if (l == null) return null;
        return List.of(Component.translatable("concord.screen.admin.tip.line_value", fmt2(l.value()), fmt2(l.value() * l.count())),
                Component.translatable(l.wanted() ? "concord.screen.admin.tip.wanted" : "concord.screen.admin.tip.unwanted").withColor(GREY));
    }

    private void send(String profession, String action, String item, int index, boolean big) {
        PacketDistributor.sendToServer(new WageActionPayload(id, profession, action, item, index, big));
    }

    private List<Row> rows(SettlementView s) {
        List<Row> out = new ArrayList<>();
        List<String> options = s.stats().wages().options();
        for (ProfessionView p : s.stats().wages().professions()) {
            for (int i = 0; i <= p.basket().size(); i++) out.add(new Row(p, i, options));
        }
        return out;
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        g.drawString(ui.font(), name(s), a.x(), a.y(), GOLD);
        table.setRows(rows(s));
        table.render(g, ui, a.below(ROW + 6, 0));
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        return table.click(ui, a.below(ROW + 6, 0), x, y, button);
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        return table.scroll(a.below(ROW + 6, 0), x, y, amount);
    }
}
