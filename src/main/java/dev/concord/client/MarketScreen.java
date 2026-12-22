package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Chart;
import dev.concord.client.ui.Picker;
import dev.concord.client.ui.Table;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.ShopPayload;
import dev.concord.network.ShopViewPayload;
import dev.concord.network.ShopViewPayload.Row;
import dev.concord.network.StaffView;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A market (WorkedScreen; the owner's yes, 2026-12-22): what it sells, how many of each to keep out, what
 * each costs (hover: how that was worked out; nobody sets one) and what's sold today; and its trade: the
 * coins taken a day, today's customers, and what they wanted and couldn't get.
 */
public class MarketScreen extends WorkedScreen {
    public static final String COIN = "concord:copper_coin";
    /** Options from which their list has a search box. */
    private static final int LONG_LIST = 8;
    private ShopViewPayload view;

    /** A good, or (null) the row that adds one. */
    private record Line(Row row) {
        String item() {
            return row == null ? "" : row.item();
        }
    }

    private final Table<StaffView.Worker> workers = staffTable();

    private final Table<Line> goods = new Table<Line>(Line::item)
            .unselectable()
            .column(Table.Column.<Line>cells(Component.translatable("concord.screen.market_shop.col.good"), 0,
                    l -> l.row() == null ? Cell.link(Component.translatable("concord.screen.market_shop.add").getString(), LINK, this::add)
                            : Cell.named(ClientState.goodIcon(l.item()), ClientState.goodName(l.item()), WHITE, 0)))
            .column(new Table.Column<Line>(Component.translatable("concord.screen.market_shop.col.shelf"), 48, l -> l.row() == null ? "" : String.valueOf(l.row().shelf().on()))
                    .colour(l -> soldOut(l) ? RED : WHITE)
                    .tip(l -> l.row() == null ? List.of() : List.of(Component.translatable("concord.screen.market_shop.tip.stock", l.row().shelf().stock()))).right())
            .column(Table.Column.<Line>cells(Component.translatable("concord.screen.market_shop.col.keep"), 58, l -> l.row() == null ? Cell.text("", GREY)
                    : Cell.stepper(String.valueOf(l.row().shelf().keep()), WHITE, (dir, big) -> send("keep", l.item(), big ? dir * 8 : dir)))
                    .headerTip(List.of(Component.translatable("concord.screen.market_shop.tip.keep"))).centre())
            .column(Table.Column.<Line>cells(Component.translatable("concord.screen.market_shop.col.price"), 74, l -> l.row() == null ? Cell.text("", GREY) : price(l.row()))
                    .tip(this::worked).right())
            .column(new Table.Column<Line>(Component.translatable("concord.screen.market_shop.col.sold"), 74, MarketScreen::sold)
                    .colour(l -> soldOut(l) ? RED : WHITE).right())
            .column(Table.Column.<Line>cells(Component.empty(), 14, l -> l.row() == null ? Cell.text("", GREY)
                    : Cell.link("×", RED, () -> send("remove", l.item(), 0))).centre());

    private final Table<Row> missed = new Table<Row>(Row::item)
            .unselectable()
            .empty(Component.translatable("concord.screen.market_shop.none_missed"))
            .column(Table.Column.<Row>cells(Component.translatable("concord.screen.market_shop.col.good"), 0,
                    r -> Cell.named(ClientState.goodIcon(r.item()), ClientState.goodName(r.item()), WHITE, 0)))
            .column(new Table.Column<Row>(Component.translatable("concord.screen.market_shop.col.missed"), 80, r -> String.valueOf(r.missed())).right());

    private final Chart chart = new Chart(72, 24 * 14);

    private static final Chart.Clock DAYS = new Chart.Clock() {
        @Override
        public String label(double t, double step) {
            return step < 24 && Math.abs(t / 24 - Math.rint(t / 24)) > 1e-6 ? "" : "d" + Math.round(t / 24);
        }

        @Override
        public String full(double t) {
            return "d" + Math.round(t / 24);
        }
    };

    public MarketScreen(ShopViewPayload view) {
        super(Component.translatable("block.concord.market"));
        this.view = view;
    }

    private static boolean soldOut(Line l) {
        return l.row() != null && l.row().shelf().on() <= 0 && l.row().shelf().keep() > 0;
    }

    private static String sold(Line l) {
        if (l.row() == null) return "";
        String n = String.valueOf(l.row().sold());
        return soldOut(l) ? Component.translatable("concord.screen.market_shop.sold_out", n).getString() : n;
    }

    private static Cell price(Row r) {
        String n = String.valueOf(r.price().coins());
        return Cell.after(r.price().units() == 1 ? n : Component.translatable("concord.screen.market_shop.bundle", r.price().units(), n).getString(),
                ClientState.goodIcon(COIN), WHITE);
    }

    private static String num(double v) {
        return String.format(Locale.ROOT, v < 0.1 ? "%.3f" : v < 10 ? "%.2f" : "%.0f", v);
    }

    /** How a price was come to: the work in one, by how scarce it is here, over what a coin counts for. */
    private List<Component> worked(Line l) {
        if (l.row() == null) return List.of();
        ShopViewPayload.Price p = l.row().price();
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable("concord.screen.market_shop.tip.hours", num(p.hours())));
        out.add(Component.translatable("concord.screen.market_shop.tip.scarcity", num(p.scarcity()), num(p.wanted())).withStyle(net.minecraft.ChatFormatting.GRAY));
        out.add(Component.translatable("concord.screen.market_shop.tip.worth", num(view.goods().worth())).withStyle(net.minecraft.ChatFormatting.GRAY));
        return out;
    }

    private void send(String action, String item, int step) {
        PacketDistributor.sendToServer(new ShopPayload(pos(), action, item, step));
    }

    private void add() {
        List<String> options = view.goods().options();
        List<Picker.Row> rows = options.stream().map(o -> Picker.Row.of(ClientState.goodIcon(o), ClientState.goodName(o), Component.empty())).toList();
        Picker picker = new Picker(mouseX(), mouseY(), rows, -1, i -> send("add", options.get(i), 0));
        popup(options.size() >= LONG_LIST ? picker : picker.plain());
    }

    private List<Chart.Pane> takings() {
        ShopViewPayload.Sales s = view.sales();
        int n = s.days().size();
        double[] times = new double[n + 1], coins = new double[n + 1];
        for (int i = 0; i < n; i++) {
            times[i] = (s.day() - n + 1 + i) * 24.0;
            coins[i] = s.days().get(i);
        }
        times[n] = (s.day() + 1) * 24.0;
        coins[n] = s.coins();
        return List.of(new Chart.Pane(v -> String.valueOf(Math.round(v)), true, List.of(new Chart.Series(
                Component.translatable("concord.screen.market_shop.coins").getString(), GOLD, times, coins, v -> String.valueOf(Math.round(v)), false))));
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(ShopViewPayload view) {
        this.view = view;
    }

    @Override
    protected String name() {
        return view.place().name();
    }

    @Override
    protected String settlement() {
        return view.place().settlement();
    }

    @Override
    protected String titleKey() {
        return "concord.screen.market_shop.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.market";
    }

    @Override
    protected String refreshKey() {
        return "market";
    }

    @Override
    protected Component problem() {
        return view.goods().problem().isEmpty() ? null : Component.translatable("concord.screen.market_shop.problem." + view.goods().problem());
    }

    @Override
    protected List<Tab> own() {
        List<Line> lines = new ArrayList<>();
        for (Row r : view.goods().rows()) lines.add(new Line(r));
        if (!view.goods().options().isEmpty()) lines.add(new Line(null));
        goods.setRows(lines);
        missed.setRows(view.goods().rows().stream().filter(r -> r.missed() > 0).toList());
        return List.of(new Tab("goods", Component.translatable("concord.screen.market_shop.goods"), table(goods)),
                new Tab("sales", Component.translatable("concord.screen.market_shop.sales"),
                        chart(() -> Component.translatable("concord.screen.market_shop.takings"), 90, chart, this::takings, DAYS),
                        line(() -> Component.translatable("concord.screen.market_shop.customers", view.sales().customers(), view.sales().without()), GREY),
                        table(missed)));
    }

    @Override
    protected Tab workers() {
        workers.setRows(view.staff().workers());
        return new Tab("workers", Component.translatable("concord.screen.market_shop.workers", view.staff().workers().size(), view.staff().wanted()), table(workers));
    }

    @Override
    protected FarmViewPayload.Sharing sharing() {
        return null;
    }
}
