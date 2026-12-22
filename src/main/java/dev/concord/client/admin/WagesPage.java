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
 * A settlement's wages (a tab of {@link EconomyPage}): per profession, its workers, the going wage, what's offered (being fed plus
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

    private static final String COIN = dev.concord.client.MarketScreen.COIN;
    /** Without the way it's paid, and with it (once there's a market to spend coin at). */
    private final Table<Row> baskets, table;
    private Table<Row> shown;
    /** A number of coins being typed over a wage. */
    private final dev.concord.client.ui.TitleEdit coins = new dev.concord.client.ui.TitleEdit(40);

    public WagesPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
        baskets = table(false);
        table = table(true);
        shown = baskets;
    }

    private Table<Row> table(boolean coin) {
        Table<Row> t = new Table<Row>(r -> r.p().profession() + "#" + r.line())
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
                        .headerTip(List.of(Component.translatable("concord.screen.admin.tip.pay"))));
        if (coin) t.column(Table.Column.<Row>cells(Component.translatable("concord.screen.admin.col.paid_in"), 60, this::paidIn));
        return t.empty(Component.translatable("concord.screen.admin.no_workers"))
                .column(Table.Column.<Row>cells(Component.translatable(coin ? "concord.screen.admin.col.wage" : "concord.screen.admin.col.basket"), 0, this::itemCell)
                        .tip(WagesPage::lineTip)
                        .headerTip(coin ? null : List.of(Component.translatable("concord.screen.admin.tip.basket"))))
                .column(Table.Column.<Row>cells(Component.empty(), 56, r -> r.basket() == null || r.basket().item().equals(COIN) ? Cell.text("", GREY)
                        : Cell.stepper(String.valueOf(r.basket().count()), WHITE,
                        (dir, big) -> send(r.p().profession(), dir > 0 ? "more" : "less", "", r.line(), big))).centre())
                .column(Table.Column.<Row>cells(Component.empty(), 16, r -> r.basket() == null ? Cell.text("", GREY)
                        : r.basket().item().equals(COIN) ? Cell.text("", GREY) : Cell.link("×", RED, () -> send(r.p().profession(), "remove", "", r.line(), false))).centre());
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

    /** Basket or coin, on the profession's first line. */
    private Cell paidIn(Row r) {
        if (!r.first()) return Cell.text("", GREY);
        List<Component> ways = List.of(Component.translatable("concord.screen.admin.paid.basket"), Component.translatable("concord.screen.admin.paid.coin"));
        int now = coin(r.p()) ? 1 : 0;
        return Cell.dropdown(ways.get(now).getString(), WHITE, ways, now, i -> send(r.p().profession(), i == 1 ? "coin" : "basket", "", -1, false));
    }

    private static boolean coin(ProfessionView p) {
        return p.basket().size() == 1 && p.basket().get(0).item().equals(COIN);
    }

    private Cell itemCell(Row r) {
        List<Component> labels = r.options().stream().map(o -> (Component) Component.literal(itemName(o))).toList();
        LineView l = r.basket();
        if (l != null && l.item().equals(COIN)) return coinCell(r.p().profession(), l);
        if (l == null) {
            if (r.p().basket().size() >= 6 || r.options().isEmpty()) return Cell.text(r.p().basket().isEmpty() ? "—" : "", GREY);
            return Cell.dropdown(Component.translatable("concord.screen.admin.add_item").getString(), LINK, labels, -1,
                    i -> send(r.p().profession(), "add", r.options().get(i), -1, false));
        }
        return Cell.before(dev.concord.client.ClientState.goodIcon(l.item()), Cell.dropdown(itemName(l.item()), l.wanted() ? WHITE : GREY, labels, r.options().indexOf(l.item()),
                i -> send(r.p().profession(), "item", r.options().get(i), r.line(), false)));
    }

    /** A wage in coin, "Auto · 35 ◉ ▾" or "187 ◉ ▾": clicked, a menu of the two, a number typed over the cell. */
    private Cell coinCell(String profession, LineView l) {
        String auto = Component.translatable("concord.screen.admin.wage.auto", l.autoCount()).getString();
        Cell value = Cell.after(l.auto() ? auto : String.valueOf(l.count()), dev.concord.client.ClientState.goodIcon(COIN), WHITE);
        return new Cell() {
            @Override
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                int w = value.width(ui.font());
                value.render(g, ui, new Rect(r.x(), r.y(), w, r.h()), align);
                g.drawString(ui.font(), "▾", r.x() + w, r.y() + (r.h() - 8) / 2, WHITE);
            }

            @Override
            public int width(net.minecraft.client.gui.Font font) {
                return value.width(font) + font.width("▾") + 6;
            }

            @Override
            public boolean interactive() {
                return true;
            }

            @Override
            public void click(UiContext ui, Rect r, double mx, int button) {
                ui.popup(new dev.concord.client.ui.Popup(r.x(), r.bottom(), List.of(Component.literal(auto), Component.translatable("concord.screen.admin.wage.set")),
                        l.auto() ? 0 : 1, i -> {
                    if (i == 0) send(profession, "auto", "", -1, false);
                    else coins.open(ui.font(), new Rect(r.x(), r.y(), 40, r.h()), String.valueOf(Math.max(1, l.count())), 4, n -> set(profession, n));
                }));
            }
        };
    }

    private void set(String profession, String typed) {
        try {
            send(profession, "set", "", Integer.parseInt(typed), false);
        } catch (NumberFormatException e) {
            // Not a number: the wage stays as it was.
        }
    }

    private static List<Component> lineTip(Row r) {
        LineView l = r.basket();
        if (l == null) return null;
        if (l.auto()) return List.of(Component.translatable("concord.screen.admin.tip.line_value", fmt2(l.value()), fmt2(l.value() * l.count())),
                Component.translatable("concord.screen.admin.tip.coin_auto").withColor(GREY),
                Component.translatable("concord.screen.admin.tip.coin_pay").withColor(GREY));
        return List.of(Component.translatable("concord.screen.admin.tip.line_value", fmt2(l.value()), fmt2(l.value() * l.count())),
                Component.translatable(l.item().equals(COIN) ? "concord.screen.admin.tip.coin_pay" : l.wanted() ? "concord.screen.admin.tip.wanted" : "concord.screen.admin.tip.unwanted").withColor(GREY));
    }

    private void send(String profession, String action, String item, int index, boolean big) {
        PacketDistributor.sendToServer(new WageActionPayload(id, profession, action, item, index, big));
    }

    private List<Row> rows(SettlementView s) {
        List<Row> out = new ArrayList<>();
        List<String> options = s.stats().wages().options();
        for (ProfessionView p : s.stats().wages().professions()) {
            if (p.workers() == 0) continue; // its wage is kept for when someone has the job
            for (int i = 0; i < p.basket().size() + (coin(p) ? 0 : 1); i++) out.add(new Row(p, i, options));
        }
        return out;
    }

    /** What's left for the table under the lowest wage's line, if there is one. */
    private Rect under(Rect a) {
        boolean line = settlement(data, id).map(s -> !s.stats().wages().lowest().name().isEmpty()).orElse(false);
        return line ? new Rect(a.x(), a.y() + 14, a.w(), a.h() - 14) : a;
    }

    /** "Lowest wage  6 coins a day  (a day's food: 9)", red when it won't buy the food; who it is on hover. */
    private static void lowest(GuiGraphics g, UiContext ui, Rect a, AdminSnapshotPayload.LowestView l) {
        if (l.name().isEmpty()) return;
        Component label = Component.translatable("concord.screen.admin.wages.lowest"),
                coins = Component.translatable("concord.screen.admin.wages.lowest.coins" + (l.coins() == 1 ? ".one" : ""), l.coins()),
                food = l.food() < 0 ? Component.translatable("concord.screen.admin.wages.lowest.none") : l.food() == 0
                        ? Component.translatable("concord.screen.admin.wages.lowest.free") : Component.translatable("concord.screen.admin.wages.lowest.food", l.food());
        int x = a.x() + 2, y = a.y() + 2, w1 = ui.font().width(label) + 8, w2 = ui.font().width(coins) + 8;
        ui.text(g, label, x, y, a.w() - 4, GREY);
        ui.text(g, coins, x + w1, y, a.w() - 4 - w1, l.food() < 0 || l.coins() < l.food() ? RED : WHITE);
        ui.text(g, food, x + w1 + w2, y, a.w() - 4 - w1 - w2, GREY);
        ui.tooltipIf(new Rect(a.x(), a.y(), a.w(), 12), List.of(Component.literal(l.name()),
                Component.translatable("concord.profession." + l.profession()).withColor(GREY)));
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        shown = s.stats().wages().coin() ? table : baskets;
        shown.setRows(rows(s));
        lowest(g, ui, a, s.stats().wages().lowest());
        shown.render(g, ui, under(a));
        coins.renderOpen(g, ui.mouseX(), ui.mouseY());
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        if (coins.editing() && coins.click(ui.font(), x, y, "", Component.empty(), 4, n -> {
        })) return true;
        return shown.click(ui, under(a), x, y, button);
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        return shown.scroll(under(a), x, y, amount);
    }
}
